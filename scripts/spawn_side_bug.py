#!/usr/bin/env python3
"""
OH-MY-HITA 副产品 Bug 自动脱敏、查重与建单辅助脚本。

适用场景：
- 在完成当前任务 A 时发现非阻塞或跨模块的新 Bug B（B 级 / C 级），
  通过本脚本快速创建一个可自动进入 `Bug 自动转任务` 流水线的规范 Bug Issue，
  避免主 PR 偏离单一职责，同时绝不泄露敏感日志与个人隐私。
"""

from __future__ import annotations

import argparse
import difflib
import json
import os
import re
import sys
import urllib.error
import urllib.request
from typing import Any, Dict, List, Optional

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPT_DIR not in sys.path:
    sys.path.insert(0, SCRIPT_DIR)

from generate_community_data import REPO  # noqa: E402
from triage_bug_issue import scan_issue_pii  # noqa: E402


SIMILARITY_THRESHOLD = 0.72


def normalize_title(title: str) -> str:
    text = (title or "").strip().lower()
    text = re.sub(r"^\[bug\]\s*:?\s*", "", text)
    return re.sub(r"[\s`*_>#\-.\[\]()（）:：，。、]+", "", text)


def find_similar_issues(
    title: str,
    existing_issues: List[Dict[str, Any]],
    threshold: float = SIMILARITY_THRESHOLD,
) -> List[Dict[str, Any]]:
    needle = normalize_title(title)
    if not needle:
        return []
    matches: List[Dict[str, Any]] = []
    for issue in existing_issues or []:
        if issue.get("pull_request") is not None:
            continue
        candidate = normalize_title(issue.get("title") or "")
        if not candidate:
            continue
        if needle == candidate:
            ratio = 1.0
        elif len(needle) >= 6 and len(candidate) >= 6 and (needle in candidate or candidate in needle):
            ratio = 0.9
        else:
            ratio = difflib.SequenceMatcher(None, needle, candidate).ratio()
        if ratio >= threshold:
            matches.append({
                "number": int(issue.get("number") or 0),
                "title": issue.get("title") or "",
                "similarity": round(ratio, 3),
            })
    matches.sort(key=lambda m: m["similarity"], reverse=True)
    return matches


def render_side_bug_body(
    discovered_while: int,
    platform: str,
    area: str,
    steps: str,
    expected: str,
    actual: str,
    logs: str = "_No response_",
) -> str:
    return "\n".join([
        f"Discovered-While: #{discovered_while}",
        "",
        "### 运行平台",
        "",
        platform.strip(),
        "",
        "### 涉及功能 / 模块",
        "",
        area.strip(),
        "",
        "### 应用版本与来源",
        "",
        "master / dev",
        "",
        "### 当前整合包 / 插件组合",
        "",
        "_No response_",
        "",
        "### 复现步骤",
        "",
        steps.strip(),
        "",
        "### 预期行为 vs 实际行为",
        "",
        f"预期：{expected.strip()}\n实际：{actual.strip()}",
        "",
        "### 脱敏日志 / 截图 / 诊断信息（可选）",
        "",
        (logs or "_No response_").strip(),
        "",
    ])


def prepare_side_bug(
    title: str,
    discovered_while: int,
    platform: str,
    area: str,
    steps: str,
    expected: str,
    actual: str,
    logs: str = "_No response_",
    existing_issues: Optional[List[Dict[str, Any]]] = None,
    allow_duplicate: bool = False,
) -> Dict[str, Any]:
    clean_title = title.strip()
    if not clean_title.startswith("[Bug]"):
        clean_title = f"[Bug]: {clean_title}"

    body = render_side_bug_body(
        discovered_while=discovered_while,
        platform=platform,
        area=area,
        steps=steps,
        expected=expected,
        actual=actual,
        logs=logs,
    )
    findings = scan_issue_pii(clean_title, body)
    if findings:
        return {
            "ok": False,
            "reason": "pii_detected",
            "findings": findings,
            "duplicates": [],
            "title": clean_title,
            "body": body,
        }

    duplicates = [] if allow_duplicate else find_similar_issues(clean_title, existing_issues or [])
    if duplicates:
        return {
            "ok": False,
            "reason": "duplicate_found",
            "findings": [],
            "duplicates": duplicates,
            "title": clean_title,
            "body": body,
        }

    return {
        "ok": True,
        "reason": "ready",
        "findings": [],
        "duplicates": [],
        "title": clean_title,
        "body": body,
        "labels": ["bug"],
    }


def _gh_request(method: str, url: str, token: str, payload: Optional[Any] = None) -> Any:
    headers = {
        "Accept": "application/vnd.github+json",
        "X-GitHub-Api-Version": "2022-11-28",
        "User-Agent": "oh-my-hita-spawn-side-bug",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8") if payload is not None else None
    if data is not None:
        headers["Content-Type"] = "application/json; charset=utf-8"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            raw = resp.read().decode("utf-8")
            return json.loads(raw) if raw.strip() else {}
    except urllib.error.HTTPError as err:
        detail = err.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"GitHub API {method} {url} -> HTTP {err.code}: {detail}") from err


def main() -> int:
    parser = argparse.ArgumentParser(description="Create a sanitized, deduplicated incidental Bug Issue")
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", REPO))
    parser.add_argument("--title", required=True)
    parser.add_argument("--discovered-while", type=int, required=True)
    parser.add_argument("--platform", required=True)
    parser.add_argument("--area", required=True)
    parser.add_argument("--steps", required=True)
    parser.add_argument("--expected", required=True)
    parser.add_argument("--actual", required=True)
    parser.add_argument("--logs", default="_No response_")
    parser.add_argument("--blocking", action="store_true", help="Mark parent issue as 状态: 阻塞 with Blocked-By")
    parser.add_argument("--allow-duplicate", action="store_true")
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()

    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN") or ""
    existing: List[Dict[str, Any]] = []
    if token or not args.dry_run:
        try:
            res = _gh_request(
                "GET",
                f"https://api.github.com/repos/{args.repo}/issues?state=open&per_page=50",
                token,
            )
            existing = [i for i in res if i.get("pull_request") is None]
        except Exception:
            if args.apply and not args.dry_run:
                raise

    plan = prepare_side_bug(
        title=args.title,
        discovered_while=args.discovered_while,
        platform=args.platform,
        area=args.area,
        steps=args.steps,
        expected=args.expected,
        actual=args.actual,
        logs=args.logs,
        existing_issues=existing,
        allow_duplicate=args.allow_duplicate,
    )
    if not plan["ok"]:
        print(json.dumps(plan, ensure_ascii=False, indent=2))
        return 2 if plan["reason"] == "pii_detected" else 3

    if args.apply and not args.dry_run:
        created = _gh_request(
            "POST",
            f"https://api.github.com/repos/{args.repo}/issues",
            token,
            {"title": plan["title"], "body": plan["body"], "labels": plan["labels"]},
        )
        new_num = int(created["number"])
        plan["created_number"] = new_num
        plan["created_url"] = created.get("html_url")
        if args.blocking:
            _gh_request(
                "POST",
                f"https://api.github.com/repos/{args.repo}/issues/{args.discovered_while}/labels",
                token,
                {"labels": ["状态: 阻塞"]},
            )
            _gh_request(
                "POST",
                f"https://api.github.com/repos/{args.repo}/issues/{args.discovered_while}/comments",
                token,
                {
                    "body": f"⏸️ 推进本任务时触发了阻塞性副产品 Bug，已拆分追踪：#{new_num}（`Blocked-By: #{new_num}`），暂时标记为 `状态: 阻塞`。",
                },
            )

    print(json.dumps(plan, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
