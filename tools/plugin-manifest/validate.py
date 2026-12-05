#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""清单 v2 校验器（纯 Python 标准库，零第三方依赖）。

对应设计稿 docs/plans/2026-11-28-plugin-dependency-manager.md 第 2 节
（清单规范 v2）与 3.9 节（失败码）。可校验：

  * 单个插件清单 JSON 文件；
  * registry 索引文件（顶层含 plugins / uiPlugins 数组，逐条校验并汇总）。

用法：
    python3 validate.py <file.json> [更多文件 ...]
    python3 validate.py --json <file.json>

退出码：存在 ERROR 时为 1，否则为 0。

本模块同时提供 SemVer 与 VersionRange 实现，供 resolve.py 复用。
"""

import argparse
import json
import re
import sys
from pathlib import Path

# ---------------------------------------------------------------------------
# 基础正则（规范 2.2 / 2.7）
# ---------------------------------------------------------------------------

ID_RE = re.compile(r"^[a-z][a-z0-9._-]{2,127}$")
CAPABILITY_RE = re.compile(r"^[a-z][a-z0-9]*(\.[a-z0-9][a-z0-9_-]*)+$")
SHA256_RE = re.compile(r"^[0-9a-fA-F]{64}$")

PLUGIN_TYPES = ("dex", "ui", "apk")

# 规范 2.6 首版允许的权限 token（仅展示，不做强制）
KNOWN_PERMISSIONS = {
    "network", "notifications", "background", "clipboard",
    "location", "camera", "storage",
}


# ---------------------------------------------------------------------------
# 问题记录
# ---------------------------------------------------------------------------

class Issue:
    """一条校验问题。level 为 ERROR 或 WARN，code 取自规范 3.9。"""

    def __init__(self, level, code, path, message):
        self.level = level
        self.code = code
        self.path = path
        self.message = message

    def __str__(self):
        return "%s [%s] %s: %s" % (self.level, self.code, self.path, self.message)

    def to_dict(self):
        return {
            "level": self.level,
            "code": self.code,
            "path": self.path,
            "message": self.message,
        }


# ---------------------------------------------------------------------------
# SemVer（规范 2.8）
# ---------------------------------------------------------------------------

_SEMVER_RE = re.compile(
    r"^(\d+)(?:\.(\d+))?(?:\.(\d+))?"
    r"(?:-([0-9A-Za-z.-]+))?(?:\+([0-9A-Za-z.-]+))?$"
)


class SemVer:
    """宽松 SemVer：缺段补 0（兼容旧值 0.1），可选 v 前缀。

    比较规则（规范 2.8）：数字段按数值比较；预发布小于同版本正式版；
    预发布之间按点分段比较，数字段小于字母段；build 元数据不参与比较。
    """

    def __init__(self, major, minor, patch, prerelease=()):
        self.major = major
        self.minor = minor
        self.patch = patch
        self.prerelease = tuple(prerelease)

    @classmethod
    def parse(cls, text):
        """解析版本字符串，失败抛 ValueError。"""
        if not isinstance(text, str):
            raise ValueError("版本必须是字符串：%r" % (text,))
        s = text.strip()
        if s.startswith(("v", "V")):
            s = s[1:]
        m = _SEMVER_RE.match(s)
        if not m:
            raise ValueError("无法解析为 SemVer：%r" % (text,))
        major = int(m.group(1))
        minor = int(m.group(2)) if m.group(2) is not None else 0
        patch = int(m.group(3)) if m.group(3) is not None else 0
        pre = ()
        if m.group(4):
            pre = tuple(m.group(4).split("."))
            for seg in pre:
                if seg == "":
                    raise ValueError("预发布段为空：%r" % (text,))
        return cls(major, minor, patch, pre)

    @classmethod
    def try_parse(cls, text):
        """解析失败返回 None（即 legacy 版本）。"""
        try:
            return cls.parse(text)
        except ValueError:
            return None

    def core(self):
        return (self.major, self.minor, self.patch)

    def _pre_key(self):
        # 每段映射为 (0, 数值, "") 表示数字段、(1, 0, 文本) 表示字母段，
        # 保证数字段 < 字母段、数字段按数值比、字母段按字典序比。
        key = []
        for seg in self.prerelease:
            if seg.isdigit():
                key.append((0, int(seg), ""))
            else:
                key.append((1, 0, seg))
        return key

    def compare(self, other):
        """返回 -1 / 0 / 1。"""
        if self.core() != other.core():
            return -1 if self.core() < other.core() else 1
        if not self.prerelease and not other.prerelease:
            return 0
        if not self.prerelease:
            return 1  # 正式版 > 预发布
        if not other.prerelease:
            return -1
        a, b = self._pre_key(), other._pre_key()
        for x, y in zip(a, b):
            if x != y:
                return -1 if x < y else 1
        if len(a) == len(b):
            return 0
        return -1 if len(a) < len(b) else 1

    def __eq__(self, other):
        return isinstance(other, SemVer) and self.compare(other) == 0

    def __lt__(self, other):
        return self.compare(other) < 0

    def __le__(self, other):
        return self.compare(other) <= 0

    def __hash__(self):
        return hash((self.core(), self.prerelease))

    def __str__(self):
        s = "%d.%d.%d" % self.core()
        if self.prerelease:
            s += "-" + ".".join(self.prerelease)
        return s

    def __repr__(self):
        return "SemVer(%s)" % self


# ---------------------------------------------------------------------------
# VersionRange（规范 2.8 首版语法）
# ---------------------------------------------------------------------------

class RangeError(ValueError):
    """版本范围语法非法。"""


# 单个比较符：操作符 + 版本
_COMPARATOR_RE = re.compile(r"^(>=|<=|>|<|=|\^|~)?(.+)$")


class _Comparator:
    def __init__(self, op, version):
        self.op = op
        self.version = version  # SemVer

    def test(self, v):
        c = v.compare(self.version)
        if self.op == "=":
            return c == 0
        if self.op == ">=":
            return c >= 0
        if self.op == ">":
            return c > 0
        if self.op == "<=":
            return c <= 0
        if self.op == "<":
            return c < 0
        raise AssertionError(self.op)

    def __repr__(self):
        return "%s%s" % (self.op, self.version)


def _expand_caret(base):
    """^ 规则：^1.2.3 → >=1.2.3 <2.0.0；^0.2.3 → <0.3.0；^0.0.3 → <0.0.4。"""
    if base.major > 0:
        upper = SemVer(base.major + 1, 0, 0)
    elif base.minor > 0:
        upper = SemVer(0, base.minor + 1, 0)
    else:
        upper = SemVer(0, 0, base.patch + 1)
    return [_Comparator(">=", base), _Comparator("<", upper)]


def _expand_tilde(base):
    """~1.2.3 → >=1.2.3 <1.3.0。"""
    upper = SemVer(base.major, base.minor + 1, 0)
    return [_Comparator(">=", base), _Comparator("<", upper)]


def _parse_comparator(token, whole):
    m = _COMPARATOR_RE.match(token)
    if not m:
        raise RangeError("范围 %r 中无法解析的比较符：%r" % (whole, token))
    op = m.group(1) or "="
    raw = m.group(2)
    try:
        version = SemVer.parse(raw)
    except ValueError:
        # 1.x 之类的通配符会在这里失败——规范明确不支持
        raise RangeError(
            "范围 %r 中版本 %r 不合法（不支持 1.x 通配或 latest 标签）" % (whole, raw)
        )
    if op == "^":
        return _expand_caret(version)
    if op == "~":
        return _expand_tilde(version)
    return [_Comparator(op, version)]


class VersionRange:
    """范围 = 若干交集分支的并集（|| 分隔，分支内空格分隔为交集）。"""

    def __init__(self, branches, text, is_any=False):
        self.branches = branches  # list[list[_Comparator]]
        self.text = text
        self.is_any = is_any

    @classmethod
    def parse(cls, text):
        if not isinstance(text, str) or not text.strip():
            raise RangeError("版本范围不能为空")
        s = text.strip()
        if s == "*":
            return cls([], s, is_any=True)
        branches = []
        for part in s.split("||"):
            part = part.strip()
            if not part:
                raise RangeError("范围 %r 中存在空的 || 分支" % (text,))
            if part == "*":
                return cls([], text, is_any=True)
            comparators = []
            for token in part.split():
                comparators.extend(_parse_comparator(token, text))
            branches.append(comparators)
        return cls(branches, text)

    @classmethod
    def any(cls):
        return cls([], "*", is_any=True)

    def contains(self, version):
        """纯比较语义：version 为 SemVer；legacy（None）只满足 *。"""
        if self.is_any:
            return True
        if version is None:
            return False
        return any(
            all(comp.test(version) for comp in branch) for branch in self.branches
        )

    def matches(self, version_text):
        """供解析器选版使用：在 contains 之外落实 2.8 的预发布选择规则。

        预发布候选默认不选，除非范围里显式出现同一 MAJOR.MINOR.PATCH
        的预发布比较符。
        """
        version = SemVer.try_parse(version_text)
        if version is None:
            return self.is_any
        if not self.contains(version):
            return False
        if version.prerelease:
            for branch in self.branches:
                for comp in branch:
                    if comp.version.prerelease and comp.version.core() == version.core():
                        return True
            return False
        return True

    def __repr__(self):
        return "VersionRange(%r)" % (self.text,)


# ---------------------------------------------------------------------------
# 清单字段读取助手（旧字段别名，规范 2.2 / 2.9）
# ---------------------------------------------------------------------------

def effective_requires_api(manifest):
    """最低宿主 API = max(requiresApi, apiVersion, minHostApi)，缺省 1。"""
    values = []
    for field in ("requiresApi", "apiVersion", "minHostApi"):
        v = manifest.get(field)
        if isinstance(v, int) and not isinstance(v, bool):
            values.append(v)
    return max(values) if values else 1


def effective_provides(manifest):
    """provides ∪ capabilities（UI 旧字段读作 provides 的路由子集）。"""
    out = []
    for field in ("provides", "capabilities"):
        v = manifest.get(field)
        if isinstance(v, list):
            for item in v:
                if isinstance(item, str) and item not in out:
                    out.append(item)
    return out


def effective_type(manifest, section=None):
    """显式 type 优先；否则按索引分区推断（规范 2.2 推断规则的离线近似）。"""
    t = manifest.get("type")
    if t in PLUGIN_TYPES:
        return t
    if section == "uiPlugins":
        return "ui"
    if section == "plugins":
        return "dex"
    if manifest.get("composeVersion"):
        return "ui"
    return None


def _is_int(v):
    return isinstance(v, int) and not isinstance(v, bool)


# ---------------------------------------------------------------------------
# 单个清单校验
# ---------------------------------------------------------------------------

def validate_manifest(manifest, path="$", index_by_id=None, *, desktop_jar=False):
    """校验一个清单 dict，返回 Issue 列表。

    index_by_id：可选的 {id: 条目} 索引，用于 dependencies 指向 apk
    目标的 UNSUPPORTED_TYPE 检查；单文件校验时为 None，跳过该项。
    """
    issues = []

    def err(code, p, msg):
        issues.append(Issue("ERROR", code, p, msg))

    def warn(code, p, msg):
        issues.append(Issue("WARN", code, p, msg))

    if not isinstance(manifest, dict):
        err("INVALID_MANIFEST", path, "清单必须是 JSON 对象")
        return issues

    is_v2 = manifest.get("schema") == 2

    # schema 字段本身
    if "schema" in manifest and not _is_int(manifest["schema"]):
        err("INVALID_MANIFEST", path + ".schema", "schema 必须是整数")

    # id
    pid = manifest.get("id")
    if pid is None:
        err("INVALID_MANIFEST", path + ".id", "缺少必填字段 id")
    elif not isinstance(pid, str) or not ID_RE.match(pid) or ".." in pid or "/" in pid:
        err(
            "INVALID_MANIFEST",
            path + ".id",
            "id %r 不符合 ^[a-z][a-z0-9._-]{2,127}$ 或包含 '..'/'/'" % (pid,),
        )

    # type
    mtype = manifest.get("type")
    if desktop_jar:
        if mtype != "jar":
            err("INVALID_MANIFEST", path + ".type", "桌面内嵌清单的 type 必须是 jar")
        if not is_v2:
            err("INVALID_MANIFEST", path + ".schema", "桌面内嵌清单必须使用 schema 2")
        entry_class = manifest.get("entryClass")
        if not isinstance(entry_class, str) or not re.fullmatch(r"[A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)+", entry_class):
            err("INVALID_MANIFEST", path + ".entryClass", "桌面内嵌清单必须提供入口类全限定名")
        required_api = manifest.get("requiresApi")
        if not _is_int(required_api) or required_api < 1:
            err("INVALID_MANIFEST", path + ".requiresApi", "桌面内嵌清单必须指定正整数 requiresApi")
    elif mtype is not None and mtype not in PLUGIN_TYPES:
        err("INVALID_MANIFEST", path + ".type", "type 必须是 dex/ui/apk 之一：%r" % (mtype,))

    # version
    version = manifest.get("version")
    if version is None:
        err("INVALID_MANIFEST", path + ".version", "缺少必填字段 version")
    elif not isinstance(version, str):
        err("INVALID_MANIFEST", path + ".version", "version 必须是字符串")
    elif SemVer.try_parse(version) is None:
        if is_v2:
            err(
                "INVALID_MANIFEST",
                path + ".version",
                "version %r 无法解析为 SemVer（schema=2 必须使用 SemVer）" % (version,),
            )
        else:
            warn(
                "LEGACY_VERSION",
                path + ".version",
                "version %r 无法解析为 SemVer，按 legacy 处理（只能满足 * 约束）" % (version,),
            )

    # 宿主 API 字段：非负整数 + 下限 <= 上限
    for field in ("requiresApi", "apiVersion", "minHostApi", "maxHostApi"):
        v = manifest.get(field)
        if v is not None and (not _is_int(v) or v < 0):
            err("INVALID_MANIFEST", path + "." + field, "%s 必须是非负整数：%r" % (field, v))
    max_host = manifest.get("maxHostApi")
    if _is_int(max_host):
        lower = effective_requires_api(manifest)
        if lower > max_host:
            err(
                "INVALID_MANIFEST",
                path + ".maxHostApi",
                "宿主 API 下限 %d 大于 maxHostApi %d" % (lower, max_host),
            )

    # platform
    platform = manifest.get("platform")
    if platform is not None:
        if not isinstance(platform, dict):
            err("INVALID_MANIFEST", path + ".platform", "platform 必须是对象")
        else:
            min_sdk = platform.get("minSdk")
            if min_sdk is not None and (not _is_int(min_sdk) or min_sdk < 0):
                err("INVALID_MANIFEST", path + ".platform.minSdk", "minSdk 必须是非负整数")
            abis = platform.get("abis")
            if abis is not None:
                if not isinstance(abis, list) or not all(isinstance(a, str) for a in abis):
                    err("INVALID_MANIFEST", path + ".platform.abis", "abis 必须是字符串数组")
                elif abis and mtype in ("dex", "ui"):
                    err(
                        "INVALID_MANIFEST",
                        path + ".platform.abis",
                        "platform.abis 仅 apk 有意义，dex/ui 必须为空或省略",
                    )

    # sha256：顶层或 artifact 内；可下载清单必填；格式 64 位十六进制
    artifact = manifest.get("artifact")
    if artifact is not None and not isinstance(artifact, dict):
        err("INVALID_MANIFEST", path + ".artifact", "artifact 必须是对象")
        artifact = None
    sha_values = []
    if manifest.get("sha256") is not None:
        sha_values.append(("sha256", manifest["sha256"]))
    if artifact and artifact.get("sha256") is not None:
        sha_values.append(("artifact.sha256", artifact["sha256"]))
    for field, value in sha_values:
        if not isinstance(value, str) or not SHA256_RE.match(value):
            err(
                "INVALID_MANIFEST",
                path + "." + field,
                "sha256 必须是 64 位十六进制：%r" % (value,),
            )
    downloadable = bool(manifest.get("url")) or bool(artifact and artifact.get("url"))
    if downloadable and not sha_values:
        err("INVALID_MANIFEST", path + ".sha256", "可下载清单必须提供 sha256")
    for holder, field in ((manifest, "size"), (artifact or {}, "size")):
        v = holder.get(field)
        if v is not None and (not _is_int(v) or v < 0):
            err("INVALID_MANIFEST", path + "." + field, "size 必须是非负整数")

    # provides / capabilities：capability 命名与宿主保留前缀
    for field in ("provides", "capabilities"):
        values = manifest.get(field)
        if values is None:
            continue
        if not isinstance(values, list) or not all(isinstance(x, str) for x in values):
            err("INVALID_MANIFEST", path + "." + field, "%s 必须是字符串数组" % field)
            continue
        for i, cap in enumerate(values):
            p = "%s.%s[%d]" % (path, field, i)
            if not CAPABILITY_RE.match(cap):
                issues.append(Issue(
                    "ERROR" if field == "provides" else "WARN",
                    "INVALID_MANIFEST", p,
                    "capability %r 不符合命名格式 ^[a-z][a-z0-9]*(\\.[a-z0-9][a-z0-9_-]*)+$" % (cap,),
                ))
            elif cap.startswith("hita.host."):
                err("INVALID_MANIFEST", p, "插件不得声明宿主保留能力 hita.host.*：%s" % cap)

    # permissions：未知 token 只警告（首版仅展示，规范 2.6）
    perms = manifest.get("permissions")
    if perms is not None:
        if not isinstance(perms, list) or not all(isinstance(x, str) for x in perms):
            err("INVALID_MANIFEST", path + ".permissions", "permissions 必须是字符串数组")
        else:
            for i, tok in enumerate(perms):
                if tok not in KNOWN_PERMISSIONS:
                    warn("INVALID_MANIFEST", "%s.permissions[%d]" % (path, i),
                         "未知权限 token：%s（首版仅做披露，不强制）" % tok)

    # entryClass：规范 2.2 对 dex/ui 必填；现存索引的 ui 条目普遍缺失，
    # 这里只对 schema=2 清单发 WARN，避免把存量索引整体判死。
    if is_v2 and mtype in ("dex", "ui") and not manifest.get("entryClass"):
        warn("INVALID_MANIFEST", path + ".entryClass",
             "type=%s 的清单应提供 entryClass" % mtype)

    own_provides = set(effective_provides(manifest))

    def check_selector(item, p, kind):
        """dependencies / conflicts 共用：id 与 capability 必须二选一。

        返回 (selector_key, selector_value) 或 None（已记录错误）。
        """
        has_id = item.get("id") is not None
        has_cap = item.get("capability") is not None
        if has_id == has_cap:
            err("INVALID_MANIFEST", p,
                "%s 必须在 id 与 capability 中二选一" % kind)
            return None
        if has_id:
            if not isinstance(item["id"], str) or not ID_RE.match(item["id"]):
                err("INVALID_MANIFEST", p + ".id", "%s 的 id 不合法：%r" % (kind, item["id"]))
                return None
            return ("id", item["id"])
        cap = item["capability"]
        if not isinstance(cap, str) or not CAPABILITY_RE.match(cap):
            err("INVALID_MANIFEST", p + ".capability",
                "%s 的 capability 不合法：%r" % (kind, cap))
            return None
        return ("capability", cap)

    # dependencies
    deps = manifest.get("dependencies")
    if deps is not None:
        if not isinstance(deps, list):
            err("INVALID_MANIFEST", path + ".dependencies", "dependencies 必须是数组")
        else:
            seen = {}
            for i, item in enumerate(deps):
                p = "%s.dependencies[%d]" % (path, i)
                if not isinstance(item, dict):
                    err("INVALID_MANIFEST", p, "依赖项必须是对象")
                    continue
                sel = check_selector(item, p, "dependencies")
                range_text = item.get("version", "*")
                try:
                    VersionRange.parse(range_text)
                except RangeError as exc:
                    err("INVALID_MANIFEST", p + ".version", str(exc))
                if sel is None:
                    continue
                kind, value = sel
                # 自依赖 → CYCLE（规范 2.3 规则 7）
                if kind == "id" and value == pid:
                    err("CYCLE", p, "依赖不能指向自己：%s" % value)
                if kind == "capability" and value in own_provides:
                    err("CYCLE", p, "依赖的 capability %s 由自身提供，构成自依赖" % value)
                # 重复 selector：约束不同报错，相同只警告
                prev = seen.get(sel)
                if prev is not None and prev != range_text:
                    err("INVALID_MANIFEST", p,
                        "同一 selector %s 出现冲突的版本约束：%r 与 %r" % (value, prev, range_text))
                elif prev is not None:
                    warn("INVALID_MANIFEST", p, "重复的依赖声明：%s" % value)
                seen[sel] = range_text
                # apk 不能作为依赖（规范 2.3 规则 8）；需要索引才能判断
                if kind == "id" and index_by_id is not None:
                    target = index_by_id.get(value)
                    if target is not None and effective_type(target) == "apk":
                        err("UNSUPPORTED_TYPE", p,
                            "apk 插件不能作为依赖：%s" % value)

    # conflicts
    conflicts = manifest.get("conflicts")
    if conflicts is not None:
        if not isinstance(conflicts, list):
            err("INVALID_MANIFEST", path + ".conflicts", "conflicts 必须是数组")
        else:
            for i, item in enumerate(conflicts):
                p = "%s.conflicts[%d]" % (path, i)
                if not isinstance(item, dict):
                    err("INVALID_MANIFEST", p, "冲突项必须是对象")
                    continue
                sel = check_selector(item, p, "conflicts")
                if sel and sel[0] == "capability" and sel[1].startswith("hita.host."):
                    err("INVALID_MANIFEST", p,
                        "conflicts 不允许指向宿主能力：%s" % sel[1])

    # replaces
    replaces = manifest.get("replaces")
    if replaces is not None:
        if not isinstance(replaces, list) or not all(isinstance(x, str) for x in replaces):
            err("INVALID_MANIFEST", path + ".replaces", "replaces 必须是字符串数组")
        else:
            for i, rid in enumerate(replaces):
                if not ID_RE.match(rid):
                    err("INVALID_MANIFEST", "%s.replaces[%d]" % (path, i),
                        "replaces 的 id 不合法：%r" % (rid,))
                elif rid == pid:
                    err("INVALID_MANIFEST", "%s.replaces[%d]" % (path, i),
                        "replaces 不能包含自身 id")

    return issues


# ---------------------------------------------------------------------------
# 索引校验（plugins / uiPlugins 逐条 + id 唯一）
# ---------------------------------------------------------------------------

def is_index(data):
    return isinstance(data, dict) and (
        isinstance(data.get("plugins"), list) or isinstance(data.get("uiPlugins"), list)
    )


def build_index_by_id(data):
    """把索引条目按 id 汇总（含 versions[] 展开后的类型判断不需要）。"""
    by_id = {}
    if not is_index(data):
        return by_id
    for section in ("plugins", "uiPlugins"):
        for entry in data.get(section) or []:
            if isinstance(entry, dict) and entry.get("id"):
                merged = dict(entry)
                merged.setdefault("__section", section)
                by_id[entry["id"]] = merged
    return by_id


def validate_index(data):
    issues = []
    by_id = {}
    # 先建 id → 条目映射（带分区信息），供 apk 依赖检查
    raw_by_id = {}
    for section in ("plugins", "uiPlugins"):
        for entry in data.get(section) or []:
            if isinstance(entry, dict) and entry.get("id"):
                merged = dict(entry)
                merged["type"] = effective_type(entry, section)
                raw_by_id[entry["id"]] = merged
    for section in ("plugins", "uiPlugins"):
        entries = data.get(section) or []
        for idx, entry in enumerate(entries):
            label = entry.get("id") if isinstance(entry, dict) else None
            p = "%s[%d]%s" % (section, idx, " (%s)" % label if label else "")
            issues.extend(validate_manifest(entry, p, index_by_id=raw_by_id))
            if isinstance(entry, dict) and entry.get("id"):
                if entry["id"] in by_id:
                    issues.append(Issue(
                        "ERROR", "INVALID_MANIFEST", p,
                        "id 在索引中重复：%s（首次出现在 %s）" % (entry["id"], by_id[entry["id"]]),
                    ))
                else:
                    by_id[entry["id"]] = p
    return issues


def validate_data(data):
    """顶层分发：索引走 validate_index，单个清单走 validate_manifest。"""
    if is_index(data):
        return validate_index(data)
    if isinstance(data, dict):
        return validate_manifest(data, "$")
    return [Issue("ERROR", "INVALID_MANIFEST", "$", "文件顶层必须是 JSON 对象")]


# ---------------------------------------------------------------------------
# CLI
# ---------------------------------------------------------------------------

def main(argv=None):
    parser = argparse.ArgumentParser(
        description="清单 v2 校验器：校验单个插件清单或 registry 索引 JSON")
    parser.add_argument("files", nargs="+", help="要校验的 JSON 文件")
    parser.add_argument("--json", action="store_true", help="输出机器可读 JSON")
    parser.add_argument("--desktop-jar", action="store_true", help="校验桌面 JAR 内嵌清单（不改变 Android registry 校验）")
    args = parser.parse_args(argv)

    results = []
    has_error = False
    for name in args.files:
        try:
            data = json.loads(Path(name).read_text(encoding="utf-8"))
        except (OSError, json.JSONDecodeError) as exc:
            file_issues = [Issue("ERROR", "INVALID_MANIFEST", name, "无法读取/解析 JSON：%s" % exc)]
        else:
            file_issues = validate_manifest(data, desktop_jar=True) if args.desktop_jar else validate_data(data)
        if any(i.level == "ERROR" for i in file_issues):
            has_error = True
        results.append({"file": name, "issues": [i.to_dict() for i in file_issues]})
        if not args.json:
            for issue in file_issues:
                print(issue)
            if not file_issues:
                print("OK %s" % name)
    if args.json:
        print(json.dumps({"files": results}, ensure_ascii=False, indent=2))
    return 1 if has_error else 0


if __name__ == "__main__":
    sys.exit(main())
