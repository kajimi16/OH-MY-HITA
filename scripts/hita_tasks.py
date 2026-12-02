#!/usr/bin/env python3
"""
OH-MY-HITA 社区任务终端助手（类似 goldbach.py 工作流）。

常用命令：
  python scripts/hita_tasks.py list [--track android|desktop|tooling|campus] [--good-first] [--status available|claimed|done|all]
  python scripts/hita_tasks.py show <issue编号>
  python scripts/hita_tasks.py prompt <issue编号> [--copy]
  python scripts/hita_tasks.py claim <issue编号>
  python scripts/hita_tasks.py unclaim <issue编号>
"""

from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import urllib.request
from typing import Any, Dict, List, Optional


REPO = "kajimi16/OH-MY-HITA"
LOCAL_SNAPSHOT = os.path.join("portal", "public", "data", "community-data.json")
PAGES_SNAPSHOT_URL = "https://kajimi16.github.io/OH-MY-HITA/data/community-data.json"


def load_snapshot(refresh: bool = False) -> Dict[str, Any]:
    if not refresh and os.path.isfile(LOCAL_SNAPSHOT):
        with open(LOCAL_SNAPSHOT, "r", encoding="utf-8") as fp:
            return json.load(fp)
    try:
        req = urllib.request.Request(
            PAGES_SNAPSHOT_URL,
            headers={"User-Agent": "oh-my-hita-tasks-cli/1.0"},
        )
        with urllib.request.urlopen(req, timeout=15) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except Exception:
        # 回退调用本地生成器直接拉 GitHub API
        from generate_community_data import build_snapshot
        token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
        return build_snapshot(token)


def find_task(snapshot: Dict[str, Any], number: int) -> Dict[str, Any]:
    for t in snapshot.get("tasks", []):
        if t.get("number") == number:
            return t
    raise SystemExit(f"未找到编号为 #{number} 的社区任务（可先运行 list 查看全部任务）。")


def build_agent_prompt(task: Dict[str, Any]) -> str:
    entries = "\n".join(f"   - {e}" for e in task.get("entries", [])) or "   - 请先检索相关模块目录"
    checks = "\n".join(f"   - [ ] {c}" for c in task.get("checklist", [])) or "   - [ ] 完成任务目标并补充测试"
    verify = task.get("verifyCmd") or "./gradlew :verifyMarketIndex :verifyPluginBoundary :verifyApiAbi"
    verify_block = verify if "verify_no_pii.py" in verify else f"{verify}\n   python scripts/verify_no_pii.py --staged"
    is_bug = task.get("kind") == "bug" or "bug" in task.get("labels", [])
    kind_header = "的 Bug 修复任务" if is_bug else "的社区任务"
    body_heading = "问题复现与背景：" if is_bug else "任务背景："
    return (
        f"请帮我完成 {REPO} {kind_header} #{task['number']}：{task['title']}\n\n"
        f"{body_heading}\n{task.get('goal', task.get('summary', ''))}\n\n"
        f"操作要求：\n"
        f"1. 先阅读仓库根目录 AGENTS.md 与 CONTRIBUTING.md，严格遵守插件依赖边界与隐私脱敏红线。\n"
        f"2. 参考入口文件：\n{entries}\n"
        f"3. 验收标准：\n{checks}\n"
        f"4. 本地验证命令：\n   {verify_block}\n"
        f"5. 提交 PR 时按 .github/pull_request_template.md 填写中文说明、实测证据，并附上 Closes #{task['number']}。"
    )


def copy_to_clipboard(text: str) -> bool:
    candidates: List[List[str]] = []
    if sys.platform.startswith("win"):
        candidates.append(["clip"])
    elif sys.platform == "darwin":
        candidates.append(["pbcopy"])
    else:
        candidates.extend([["wl-copy"], ["xclip", "-selection", "clipboard"], ["xsel", "--clipboard", "--input"]])
    for cmd in candidates:
        exe = shutil.which(cmd[0])
        if not exe:
            continue
        proc = subprocess.run([exe] + cmd[1:], input=text, text=True, encoding="utf-8", errors="replace")
        if proc.returncode == 0:
            return True
    return False


def resolve_gh() -> Optional[str]:
    return shutil.which("gh") or (r"C:\Program Files\GitHub CLI\gh.exe" if os.path.isfile(r"C:\Program Files\GitHub CLI\gh.exe") else None)


def cmd_list(args: argparse.Namespace) -> int:
    snap = load_snapshot(refresh=args.refresh)
    tasks = snap.get("tasks", [])
    filtered = []
    for t in tasks:
        if args.track and t.get("track") != args.track:
            continue
        if args.good_first and t.get("difficulty") != "good-first":
            continue
        if args.status != "all" and t.get("status") != args.status:
            continue
        filtered.append(t)

    if not filtered:
        print("当前筛选条件下没有匹配的任务。")
        return 0

    print(f"OH-MY-HITA 社区任务列表（共 {len(filtered)} 项）：\n")
    for t in filtered:
        diff_badge = "新手友好" if t["difficulty"] == "good-first" else ("进阶" if t["difficulty"] == "advanced" else "标准")
        bug_tag = " [Bug 修复]" if t.get("kind") == "bug" or "bug" in t.get("labels", []) else ""
        assignees = f" @{','.join(a['login'] for a in t['assignees'])}" if t.get("assignees") else ""
        print(f"  #{t['number']:<3} [{t['statusLabel']}{assignees}]{bug_tag} [{t['trackLabel']} | {diff_badge}] {t['title']}")
    print("\n提示：使用 `python scripts/hita_tasks.py show <编号>` 查看详情，或 `prompt <编号> --copy` 复制给 AI 代理。")
    return 0


def cmd_show(args: argparse.Namespace) -> int:
    snap = load_snapshot(refresh=args.refresh)
    t = find_task(snap, args.number)
    kind_label = "Bug 修复" if t.get("kind") == "bug" or "bug" in t.get("labels", []) else "开发任务"
    print(f"#{t['number']} {t['title']}")
    print(f"链接：{t['url']}")
    print(f"类型：{kind_label} | 状态：{t['statusLabel']} | 赛道：{t['trackLabel']} | 难度：{t['difficultyLabel']}\n")
    print("【任务背景】")
    print(t.get("goal") or t.get("summary"))
    print("\n【参考入口文件】")
    for e in t.get("entries", []):
        print(f"  - {e}")
    print("\n【验收标准】")
    for c in t.get("checklist", []):
        print(f"  - [ ] {c}")
    if t.get("verifyCmd"):
        print("\n【本地验证命令】")
        print(t["verifyCmd"])
    return 0


def cmd_prompt(args: argparse.Namespace) -> int:
    snap = load_snapshot(refresh=args.refresh)
    t = find_task(snap, args.number)
    prompt = build_agent_prompt(t)
    print(prompt)
    if args.copy:
        if copy_to_clipboard(prompt):
            print("\n[已复制到系统剪贴板]", file=sys.stderr)
        else:
            print("\n[当前环境未检测到剪贴板工具，请直接复制上方文本]", file=sys.stderr)
    return 0


def cmd_claim_action(args: argparse.Namespace, command_text: str) -> int:
    gh = resolve_gh()
    url = f"https://github.com/{REPO}/issues/{args.number}#new_comment_field"
    if not gh:
        print(f"未检测到 gh CLI。请打开下方链接并在评论区发送 `{command_text}`：")
        print(f"  {url}")
        return 0
    auth = subprocess.run([gh, "auth", "status"], capture_output=True, text=True)
    if auth.returncode != 0:
        print(f"检测到 gh 尚未登录。请先运行 `gh auth login`，或直接打开页面发送 `{command_text}`：")
        print(f"  {url}")
        return 0
    res = subprocess.run(
        [gh, "issue", "comment", str(args.number), "--repo", REPO, "--body", command_text],
        text=True,
        encoding="utf-8",
        capture_output=True,
    )
    if res.returncode != 0:
        print(f"发送评论失败：{res.stderr.strip()}", file=sys.stderr)
        return res.returncode
    print(f"已在 #{args.number} 发送 `{command_text}`，机器人将在几秒内自动处理分配与标签。")
    print(f"Issue 链接：https://github.com/{REPO}/issues/{args.number}")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="OH-MY-HITA 社区任务命令行工具")
    parser.add_argument("--refresh", action="store_true", help="忽略本地快照，尝试从线上获取最新任务")
    sub = parser.add_subparsers(dest="subcommand", required=True)

    p_list = sub.add_parser("list", help="列出社区任务")
    p_list.add_argument("--track", choices=["android", "desktop", "tooling", "campus"], help="按赛道筛选")
    p_list.add_argument("--good-first", action="store_true", help="只看新手友好任务")
    p_list.add_argument("--status", choices=["available", "claimed", "done", "all"], default="available", help="按状态筛选")
    p_list.set_defaults(func=cmd_list)

    p_show = sub.add_parser("show", help="查看单个任务详情")
    p_show.add_argument("number", type=int, help="Issue 编号")
    p_show.set_defaults(func=cmd_show)

    p_prompt = sub.add_parser("prompt", help="生成可直接喂给 AI 编码代理的任务提示词")
    p_prompt.add_argument("number", type=int, help="Issue 编号")
    p_prompt.add_argument("--copy", action="store_true", help="同时复制到系统剪贴板")
    p_prompt.set_defaults(func=cmd_prompt)

    p_claim = sub.add_parser("claim", help="认领指定任务（发送 /认领）")
    p_claim.add_argument("number", type=int, help="Issue 编号")
    p_claim.set_defaults(func=lambda a: cmd_claim_action(a, "/认领"))

    p_unclaim = sub.add_parser("unclaim", help="释放指定任务（发送 /取消认领）")
    p_unclaim.add_argument("number", type=int, help="Issue 编号")
    p_unclaim.set_defaults(func=lambda a: cmd_claim_action(a, "/取消认领"))

    args = parser.parse_args()
    return args.func(args)


if __name__ == "__main__":
    sys.exit(main())
