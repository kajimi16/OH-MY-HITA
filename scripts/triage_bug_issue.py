#!/usr/bin/env python3
"""
OH-MY-HITA 用户 Bug Issue 自动初筛与转化脚本（方案 A）。

职责：
1. 复用 verify_no_pii.py 对 Bug 标题与正文做隐私/密钥扫描；命中风险时拦截上架（标为 `状态: 阻塞`）并提醒脱敏。
2. 对极简描述（复现步骤 + 预期/实际行为有效字数不足 15 字）先标 `状态: 待讨论`，暂不进入任务池。
3. 通过初筛的 Bug 按平台/模块自动贴上 `状态: 可认领`、`help wanted`、`类型: 修复` 与对应 `模块: *` 标签，
   并生成区分“反馈者”与“接手开发者”的友好提示评论。
4. 严格幂等：已有转任务标记、或已由维护者人工贴过 `状态: 开发中` / `状态: 阻塞` / `状态: 待讨论` /
   `duplicate` / `invalid` / `wontfix` 时默认跳过；维护者 `/转任务` 可设置 `force_promote=True` 跳过字数门禁（仍做隐私扫描）。
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
from typing import Any, Dict, List

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPT_DIR not in sys.path:
    sys.path.insert(0, SCRIPT_DIR)

from generate_community_data import REPO, parse_sections  # noqa: E402
from verify_no_pii import scan_line  # noqa: E402


PROMOTED_MARKER = "<!-- bug-to-task-promoted -->"
PII_BLOCKED_MARKER = "<!-- bug-to-task-pii-blocked -->"
NEEDS_INFO_MARKER = "<!-- bug-to-task-needs-info -->"

MIN_BUG_DETAIL_CHARS = 15

PROTECTED_LABELS = {
    "状态: 开发中",
    "状态: 阻塞",
    "状态: 待讨论",
    "duplicate",
    "invalid",
    "wontfix",
}

HARD_PROTECTED_LABELS = {
    "状态: 开发中",
    "duplicate",
    "invalid",
    "wontfix",
}

RULE_HINTS = {
    "private-key": "私钥片段（private-key）",
    "api-token": "API Token / 密钥（api-token）",
    "eas-cookie": "教务 Cookie 凭据（JSESSIONID / CASTGC 等）",
    "bearer-token": "Authorization Bearer 令牌",
    "hardcoded-password": "疑似密码字段",
    "cn-id-card": "疑似身份证号",
    "cn-mobile": "疑似个人手机号",
    "student-id-literal": "疑似真实学号",
}


def clean_field(value: str) -> str:
    text = (value or "").strip()
    if text == "_No response_":
        return ""
    return text


def scan_issue_pii(title: str, body: str) -> List[Dict[str, Any]]:
    combined = f"{title or ''}\n{body or ''}"
    findings: List[Dict[str, Any]] = []
    seen = set()
    for line_no, raw in enumerate(combined.splitlines(), start=1):
        normalized = raw.replace("：", ":")
        for f in scan_line("issue-body.txt", line_no, normalized):
            key = (f.rule, line_no)
            if key in seen:
                continue
            seen.add(key)
            findings.append({
                "rule": f.rule,
                "line": line_no,
                "label": RULE_HINTS.get(f.rule, f.rule),
            })
    return findings


def infer_bug_module_label(platform_text: str, area_text: str, full_text: str) -> str:
    area = area_text.strip()
    platform = platform_text.strip()
    lower = full_text.lower()
    if "桌面端" in area or "桌面端" in platform or "compose desktop" in lower or "desktop-" in lower:
        return "模块: 桌面端"
    if "插件" in area:
        return "模块: 插件"
    if "主界面" in area or "界面" in area:
        return "模块: 界面"
    return "模块: 核心"


def effective_detail_length(sections: Dict[str, str], raw_body: str) -> int:
    steps = clean_field(sections.get("复现步骤", ""))
    expected = clean_field(sections.get("预期行为 vs 实际行为", ""))
    combined = f"{steps}\n{expected}".strip()
    if not combined:
        # 兼容未通过表单提交、纯文本描述的 Bug Issue
        combined = clean_field(raw_body)
    compact = re.sub(r"[\s`*_>#\-.\[\]()（）:：]+", "", combined)
    return len(compact)


def evaluate_bug_issue(
    title: str,
    body: str,
    labels: List[str],
    existing_comments: List[str],
    issue_number: int = 0,
    reporter_login: str = "",
    force_promote: bool = False,
    recheck_bot_held: bool = False,
) -> Dict[str, Any]:
    label_set = set(labels or [])
    comments_text = "\n".join(existing_comments or [])

    if not force_promote:
        if label_set & HARD_PROTECTED_LABELS:
            return {
                "action": "skip",
                "reason": "issue has protected status or triage label",
                "add_labels": [],
                "remove_labels": [],
                "comment": None,
                "marker": None,
                "update_existing": False,
                "findings": [],
            }
        if PROMOTED_MARKER in comments_text or "状态: 可认领" in label_set:
            return {
                "action": "skip",
                "reason": "already promoted",
                "add_labels": [],
                "remove_labels": [],
                "comment": None,
                "marker": None,
                "update_existing": False,
                "findings": [],
            }
        if recheck_bot_held:
            if "状态: 阻塞" in label_set and PII_BLOCKED_MARKER not in comments_text:
                return {
                    "action": "skip",
                    "reason": "manually blocked by maintainer",
                    "add_labels": [],
                    "remove_labels": [],
                    "comment": None,
                    "marker": None,
                    "update_existing": False,
                    "findings": [],
                }
            if "状态: 待讨论" in label_set and NEEDS_INFO_MARKER not in comments_text:
                return {
                    "action": "skip",
                    "reason": "manually held for discussion by maintainer",
                    "add_labels": [],
                    "remove_labels": [],
                    "comment": None,
                    "marker": None,
                    "update_existing": False,
                    "findings": [],
                }
        elif label_set & PROTECTED_LABELS:
            return {
                "action": "skip",
                "reason": "issue has protected status or triage label",
                "add_labels": [],
                "remove_labels": [],
                "comment": None,
                "marker": None,
                "update_existing": False,
                "findings": [],
            }

    findings = scan_issue_pii(title, body)
    if findings:
        mention = f"@{reporter_login} " if reporter_login else ""
        summary_lines = "\n".join(
            f"- 第 {item['line']} 行：{item['label']}" for item in findings[:5]
        )
        has_marker = PII_BLOCKED_MARKER in comments_text
        comment = None
        if force_promote or recheck_bot_held or not has_marker:
            comment = (
                f"{PII_BLOCKED_MARKER}\n"
                f"{mention}⚠️ 感谢反馈问题！系统自动检查发现你提交的内容中可能包含**敏感信息或个人隐私**：\n\n"
                f"{summary_lines}\n\n"
                f"为保护你的账号与隐私安全，本 Issue 暂已被标记为 `状态: 阻塞`，不会公开同步至社区任务大厅。\n"
                f"请先点击右上角 `Edit` 删除或打码上述片段；修改正文后系统会自动复筛（或回复 `/复筛` 立即触发）。"
            )
        remove_labels = [
            lbl for lbl in ("状态: 可认领", "help wanted", "状态: 待讨论")
            if lbl in label_set or lbl in ("状态: 可认领", "help wanted")
        ]
        return {
            "action": "pii_blocked",
            "reason": "pii detected",
            "add_labels": ["状态: 阻塞"],
            "remove_labels": remove_labels,
            "comment": comment,
            "marker": PII_BLOCKED_MARKER,
            "update_existing": has_marker,
            "findings": findings,
        }

    sections = parse_sections(body or "")
    detail_len = effective_detail_length(sections, body or "")
    if not force_promote and detail_len < MIN_BUG_DETAIL_CHARS:
        mention = f"@{reporter_login} " if reporter_login else ""
        has_marker = NEEDS_INFO_MARKER in comments_text
        comment = None
        if recheck_bot_held or not has_marker:
            comment = (
                f"{NEEDS_INFO_MARKER}\n"
                f"{mention}感谢反馈！为了方便社区开发者顺利复现与定位问题，还请再补充一点信息：\n\n"
                f"- 具体触发步骤（点哪里、出现什么现象）\n"
                f"- 所在页面、应用版本或脱敏报错片段\n\n"
                f"当前先标记为 `状态: 待讨论` 暂不上架；直接点击右上角 `Edit` 补齐正文后系统会自动复筛（或维护者评论 `/转任务`）。"
            )
        remove_labels = [
            lbl for lbl in ("状态: 可认领", "help wanted", "状态: 阻塞")
            if lbl in label_set or lbl in ("状态: 可认领", "help wanted")
        ]
        return {
            "action": "needs_info",
            "reason": f"detail length {detail_len} < {MIN_BUG_DETAIL_CHARS}",
            "add_labels": ["状态: 待讨论"],
            "remove_labels": remove_labels,
            "comment": comment,
            "marker": NEEDS_INFO_MARKER,
            "update_existing": has_marker,
            "findings": [],
        }

    platform_text = clean_field(sections.get("运行平台", ""))
    area_text = clean_field(sections.get("涉及功能 / 模块", ""))
    module_label = infer_bug_module_label(platform_text, area_text, f"{title}\n{body}")

    add_labels = ["状态: 可认领", "help wanted", "类型: 修复", module_label]
    if "bug" not in label_set:
        add_labels.append("bug")
    remove_labels = [lbl for lbl in ("状态: 待讨论", "状态: 阻塞") if lbl in label_set]

    mention = f"@{reporter_login} " if reporter_login else ""
    ref_num = f"#{issue_number}" if issue_number else "本任务"
    closes_clause = f"`Closes #{issue_number}`" if issue_number else "`Closes #<Issue编号>`"

    comment = None
    if PROMOTED_MARKER not in comments_text:
        comment = "\n".join([
            PROMOTED_MARKER,
            f"🐛 已收到 {mention}的 Bug 反馈，并完成隐私脱敏初筛！",
            "",
            f"- **给反馈问题的同学**：你**不需要自己写代码**。本问题已自动标记为 `状态: 可认领` 并同步至 [社区任务大厅](https://kajimi16.github.io/OH-MY-HITA/) 等待开发者接手；如果后续有新的复现线索或脱敏日志，直接回复在下方即可。",
            f"- **给接手修复的开发者**：评论 `/认领`（或 `/claim`）即可锁定 {ref_num}。动手前请先看 [CONTRIBUTING.md](https://github.com/{REPO}/blob/master/CONTRIBUTING.md) 与 [AGENTS.md](https://github.com/{REPO}/blob/master/AGENTS.md)；若排查确认问题位于独立插件仓库（而非宿主/桌面端主仓），请在评论区说明以便维护者移交；提交 PR 时请附复现修复说明、回归单测与 {closes_clause}。",
        ])

    return {
        "action": "promote",
        "reason": "ready for community task pool",
        "add_labels": add_labels,
        "remove_labels": remove_labels,
        "comment": comment,
        "marker": PROMOTED_MARKER,
        "update_existing": False,
        "findings": [],
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Evaluate Bug Issue for auto task promotion")
    parser.add_argument("--input", help="Path to JSON payload; defaults to stdin")
    parser.add_argument("--force-promote", action="store_true", help="Bypass min-length check (maintainer /转任务)")
    parser.add_argument(
        "--recheck-bot-held",
        action="store_true",
        help="Re-evaluate issues previously held by bot markers (edited bug or /复筛)",
    )
    args = parser.parse_args()

    if args.input:
        with open(args.input, "r", encoding="utf-8") as fp:
            payload = json.load(fp)
    else:
        payload = json.load(sys.stdin)

    result = evaluate_bug_issue(
        title=payload.get("title", ""),
        body=payload.get("body", ""),
        labels=payload.get("labels", []),
        existing_comments=payload.get("comments", []),
        issue_number=int(payload.get("number", 0) or 0),
        reporter_login=payload.get("user", "") or "",
        force_promote=args.force_promote,
        recheck_bot_held=args.recheck_bot_held,
    )
    print(json.dumps(result, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
