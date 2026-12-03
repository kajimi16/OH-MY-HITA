#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""依赖解析 dry-run（纯 Python 标准库，零第三方依赖，不联网）。

对应设计稿 docs/plans/2026-11-28-plugin-dependency-manager.md 第 3 节
（解析算法的离线简化版）与 3.9 节（失败码）。

用法：
    python3 resolve.py <index.json> <目标插件 id> [--host-api 15]
                       [--version '^1.0.0'] [--install-optional] [--json]

输出拓扑安装顺序（提供者在前）；失败时输出带错误码的诊断，退出码 1。

简化边界（与设计稿完整解析器的差异）：
  * 不做回溯搜索：已选版本与后续约束冲突时直接报 NO_SATISFYING_VERSION；
  * 不处理已安装记录（installed），候选全部来自给定索引；
  * yanked 条目不进入候选集。
"""

import argparse
import json
import sys
from functools import cmp_to_key
from pathlib import Path

from validate import (
    Issue,
    SemVer,
    VersionRange,
    RangeError,
    effective_provides,
    effective_requires_api,
    effective_type,
    is_index,
)


# ---------------------------------------------------------------------------
# 候选集构建（旧格式条目：capabilities → provides，无 dependencies 视为 []）
# ---------------------------------------------------------------------------

def _candidate(entry, section=None):
    artifact = entry.get("artifact") if isinstance(entry.get("artifact"), dict) else {}
    max_host = entry.get("maxHostApi")
    return {
        "id": entry.get("id"),
        "version": str(entry.get("version", "")),
        "type": effective_type(entry, section),
        "provides": effective_provides(entry),
        "dependencies": entry.get("dependencies") or [],
        "conflicts": entry.get("conflicts") or [],
        "replaces": entry.get("replaces") or [],
        "requires_api": effective_requires_api(entry),
        "max_host_api": max_host if isinstance(max_host, int) else None,
        "yanked": bool(entry.get("yanked", False)),
        "sha256": entry.get("sha256") or artifact.get("sha256") or "",
    }


def expand_candidates(data):
    """把索引（或单个清单）展开为候选列表；versions[] 展开为多候选。"""
    candidates = []
    if is_index(data):
        for section in ("plugins", "uiPlugins"):
            for entry in data.get(section) or []:
                if not isinstance(entry, dict) or not entry.get("id"):
                    continue
                candidates.append(_candidate(entry, section))
                for ver in entry.get("versions") or []:
                    if isinstance(ver, dict):
                        merged = {k: v for k, v in entry.items() if k != "versions"}
                        merged.update(ver)
                        candidates.append(_candidate(merged, section))
    elif isinstance(data, dict) and data.get("id"):
        candidates.append(_candidate(data))
    return candidates


def _version_cmp(a, b):
    """候选版本比较：legacy（不可解析）最低；同版本按 sha256 字典序定序。"""
    va, vb = SemVer.try_parse(a["version"]), SemVer.try_parse(b["version"])
    if va is None and vb is None:
        c = 0
    elif va is None:
        c = -1
    elif vb is None:
        c = 1
    else:
        c = va.compare(vb)
    if c:
        return c
    sa, sb = a["sha256"], b["sha256"]
    return (sa > sb) - (sa < sb)


def _best(candidates):
    return max(candidates, key=cmp_to_key(_version_cmp))


def _best_provider(candidates):
    """capability 提供者选择：版本最高优先，同版本按 id 字典序（规范 3.2）。"""
    def cmp(a, b):
        c = _version_cmp(a, b)
        if c:
            return -c  # 版本降序
        return (a["id"] > b["id"]) - (a["id"] < b["id"])
    return sorted(candidates, key=cmp_to_key(cmp))[0]


# ---------------------------------------------------------------------------
# 解析器
# ---------------------------------------------------------------------------

class Resolver:
    def __init__(self, candidates, host_api=15, install_optional=False):
        self.host_api = host_api
        self.install_optional = install_optional
        self.by_id = {}
        self.providers = {}
        self.apk_ids = set()
        for cand in candidates:
            if cand["yanked"]:
                continue
            if cand["type"] == "apk":
                # 规范 2.3 规则 9：apk 完全不进入解析候选，也不提供 capability
                self.apk_ids.add(cand["id"])
                continue
            self.by_id.setdefault(cand["id"], []).append(cand)
            for cap in cand["provides"]:
                self.providers.setdefault(cap, []).append(cand)
        self.selected = {}   # id -> candidate
        self.reasons = {}    # id -> root/required/optional
        self.order = []      # 拓扑序（提供者在前）
        self.stack = []      # 正在展开的 id 路径（环检测）
        self.errors = []
        self.warnings = []

    # -- 工具 ---------------------------------------------------------------

    def _err(self, code, message):
        self.errors.append(Issue("ERROR", code, "$", message))

    def _warn(self, code, message):
        self.warnings.append(Issue("WARN", code, "$", message))

    def _host_filter(self, candidates):
        """返回 (可用候选, 首个宿主不兼容原因码或 None)。"""
        ok, too_low, too_high = [], False, False
        for cand in candidates:
            if cand["requires_api"] > self.host_api:
                too_low = True
            elif cand["max_host_api"] is not None and cand["max_host_api"] < self.host_api:
                too_high = True
            else:
                ok.append(cand)
        if ok:
            return ok, None
        return ok, ("HOST_API_TOO_LOW" if too_low else "HOST_API_TOO_HIGH")

    def _host_error(self, code, plugin_id, candidates):
        if code == "HOST_API_TOO_LOW":
            need = max(c["requires_api"] for c in candidates)
            self._err(code, "%s 需要宿主 API %d，当前 %d" % (plugin_id, need, self.host_api))
        else:
            limit = min(c["max_host_api"] for c in candidates if c["max_host_api"] is not None)
            self._err(code, "%s 最高支持宿主 API %d，当前 %d" % (plugin_id, limit, self.host_api))

    # -- 选择 ---------------------------------------------------------------

    def _select_id(self, plugin_id, rng, reason):
        """按 id + 版本范围选择候选并递归展开。成功返回 True。"""
        if plugin_id in self.stack:
            cycle = self.stack[self.stack.index(plugin_id):] + [plugin_id]
            self._err("CYCLE", "循环依赖：%s" % " → ".join(cycle))
            return False
        if plugin_id in self.selected:
            chosen = self.selected[plugin_id]
            if rng.matches(chosen["version"]):
                return True
            self._err(
                "NO_SATISFYING_VERSION",
                "已选 %s@%s 不满足后续约束 %s（dry-run 不做回溯换版）"
                % (plugin_id, chosen["version"], rng.text),
            )
            return False
        if plugin_id in self.apk_ids:
            self._err("UNSUPPORTED_TYPE", "APK 插件不能被自动安装/作为依赖：%s" % plugin_id)
            return False
        cands = self.by_id.get(plugin_id)
        if not cands:
            self._err("UNKNOWN_PLUGIN", "缺少插件 %s，当前索引没有该条目" % plugin_id)
            return False
        matching = [c for c in cands if rng.matches(c["version"])]
        if not matching:
            available = "、".join(sorted({c["version"] for c in cands}))
            self._err(
                "NO_SATISFYING_VERSION",
                "%s 需要 %s，可用版本 %s" % (plugin_id, rng.text, available),
            )
            return False
        usable, host_code = self._host_filter(matching)
        if not usable:
            self._host_error(host_code, plugin_id, matching)
            return False
        return self._install(_best(usable), reason)

    def _select_capability(self, capability, rng, reason, owner_id):
        """按 capability 找提供者并选择。成功返回 True。"""
        if capability.startswith("hita.host."):
            return True  # 宿主能力由宿主满足，不产生节点（规范 2.3 规则 6）
        # 已选提供者且版本满足 → 直接复用
        for cand in self.selected.values():
            if capability in cand["provides"] and rng.matches(cand["version"]):
                if cand["id"] in self.stack:
                    cycle = self.stack[self.stack.index(cand["id"]):] + [owner_id, cand["id"]]
                    self._err("CYCLE", "循环依赖：%s" % " → ".join(cycle))
                    return False
                return True
        providers = self.providers.get(capability)
        if not providers:
            self._err("MISSING_CAPABILITY", "没有插件提供 %s" % capability)
            return False
        matching = [c for c in providers if rng.matches(c["version"])]
        if not matching:
            available = "、".join(sorted({"%s@%s" % (c["id"], c["version"]) for c in providers}))
            self._err(
                "NO_SATISFYING_VERSION",
                "capability %s 需要 %s，可用提供者 %s" % (capability, rng.text, available),
            )
            return False
        usable, host_code = self._host_filter(matching)
        if not usable:
            self._host_error(host_code, capability, matching)
            return False
        return self._install(_best_provider(usable), reason)

    def _install(self, cand, reason):
        """登记选择并递归展开其依赖；展开完成后追加到拓扑序。"""
        self.selected[cand["id"]] = cand
        self.reasons[cand["id"]] = reason
        self.stack.append(cand["id"])
        ok = True
        for dep in cand["dependencies"]:
            if not isinstance(dep, dict):
                continue
            if not self._resolve_dep(cand, dep):
                if not dep.get("optional", False):
                    ok = False
        self.stack.pop()
        self.order.append(cand)
        return ok

    # -- 依赖展开 -------------------------------------------------------------

    def _resolve_dep(self, owner, dep):
        optional = bool(dep.get("optional", False))
        if optional and not self.install_optional:
            if not self._dep_satisfied(dep):
                sel = dep.get("id") or dep.get("capability")
                self._warn("OPTIONAL_SKIPPED",
                           "%s 的可选依赖 %s 未纳入（加 --install-optional 可尝试纳入）"
                           % (owner["id"], sel))
            return True
        if optional:
            # 尝试纳入；失败则回滚本次尝试产生的选择，并把错误降级为警告
            snapshot = (dict(self.selected), dict(self.reasons), list(self.order))
            err_count = len(self.errors)
            if self._resolve_dep_required(owner, dep, "optional"):
                return True
            new_errors = self.errors[err_count:]
            del self.errors[err_count:]
            self.selected, self.reasons, self.order = snapshot
            for issue in new_errors:
                self._warn(issue.code, "可选依赖未纳入：%s" % issue.message)
            return True
        return self._resolve_dep_required(owner, dep, "required")

    def _dep_satisfied(self, dep):
        if dep.get("id"):
            return dep["id"] in self.selected
        cap = dep.get("capability")
        if cap and cap.startswith("hita.host."):
            return True
        return any(cap in c["provides"] for c in self.selected.values())

    def _resolve_dep_required(self, owner, dep, reason):
        try:
            rng = VersionRange.parse(dep.get("version", "*"))
        except RangeError as exc:
            self._err("INVALID_MANIFEST", "%s 的依赖范围非法：%s" % (owner["id"], exc))
            return False
        if dep.get("id") is not None:
            if dep["id"] == owner["id"]:
                self._err("CYCLE", "循环依赖：%s → %s" % (owner["id"], owner["id"]))
                return False
            return self._select_id(dep["id"], rng, reason)
        if dep.get("capability") is not None:
            return self._select_capability(dep["capability"], rng, reason, owner["id"])
        self._err("INVALID_MANIFEST", "%s 存在未指定 id/capability 的依赖" % owner["id"])
        return False

    # -- 冲突检查（最终选择集，规范 3.5） -------------------------------------

    def _check_conflicts(self):
        seen_pairs = set()
        for cand in self.order:
            checks = []
            for item in cand.get("conflicts") or []:
                if isinstance(item, dict):
                    checks.append(item)
            for rid in cand.get("replaces") or []:
                checks.append({"id": rid})
            for item in checks:
                other = None
                if item.get("id") and item["id"] in self.selected and item["id"] != cand["id"]:
                    other = self.selected[item["id"]]
                elif item.get("capability"):
                    for cand2 in self.selected.values():
                        if cand2["id"] != cand["id"] and item["capability"] in cand2["provides"]:
                            other = cand2
                            break
                if other is not None:
                    pair = frozenset((cand["id"], other["id"]))
                    if pair not in seen_pairs:
                        seen_pairs.add(pair)
                        self._err("CONFLICT", "%s 与 %s 冲突，不能同时选中"
                                  % (cand["id"], other["id"]))

    # -- 入口 -----------------------------------------------------------------

    def resolve(self, target_id, range_text="*"):
        try:
            rng = VersionRange.parse(range_text)
        except RangeError as exc:
            self._err("INVALID_MANIFEST", str(exc))
            return self._result()
        self._select_id(target_id, rng, "root")
        if not self.errors:
            self._check_conflicts()
        return self._result()

    def _result(self):
        return {
            "ok": not self.errors,
            "order": [
                {"id": c["id"], "version": c["version"], "reason": self.reasons[c["id"]]}
                for c in self.order
            ],
            "warnings": [i.to_dict() for i in self.warnings],
            "errors": [i.to_dict() for i in self.errors],
        }


def resolve_index(data, target_id, host_api=15, range_text="*", install_optional=False):
    """对索引数据做一次 dry-run 解析，返回结果 dict。"""
    resolver = Resolver(expand_candidates(data), host_api, install_optional)
    return resolver.resolve(target_id, range_text)


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------

def main(argv=None):
    parser = argparse.ArgumentParser(
        description="依赖解析 dry-run：给定索引与目标插件，输出拓扑安装顺序")
    parser.add_argument("index", help="索引 JSON 文件（market/index.json 格式）")
    parser.add_argument("target", help="目标插件 id")
    parser.add_argument("--host-api", type=int, default=15, help="模拟宿主 API（默认 15）")
    parser.add_argument("--version", default="*", help="目标插件的版本范围（默认 *）")
    parser.add_argument("--install-optional", action="store_true",
                        help="尝试纳入 optional 依赖（失败只警告）")
    parser.add_argument("--json", action="store_true", help="输出机器可读 JSON")
    args = parser.parse_args(argv)

    try:
        data = json.loads(Path(args.index).read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        print("ERROR [INVALID_MANIFEST] %s: 无法读取/解析 JSON：%s" % (args.index, exc))
        return 1

    result = resolve_index(
        data, args.target,
        host_api=args.host_api, range_text=args.version,
        install_optional=args.install_optional,
    )
    if args.json:
        print(json.dumps(result, ensure_ascii=False, indent=2))
    else:
        if result["ok"]:
            for i, node in enumerate(result["order"], 1):
                print("%d. %s@%s (%s)" % (i, node["id"], node["version"], node["reason"]))
        for w in result["warnings"]:
            print("WARN [%s] %s" % (w["code"], w["message"]))
        for e in result["errors"]:
            print("ERROR [%s] %s" % (e["code"], e["message"]))
    return 0 if result["ok"] else 1


if __name__ == "__main__":
    sys.exit(main())
