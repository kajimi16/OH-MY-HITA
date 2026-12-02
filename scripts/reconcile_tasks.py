#!/usr/bin/env python3
"""
OH-MY-HITA 社区任务触发自愈与状态对账器（Reconciler）。

职责：
1. Bug 自动转任务兜底：补齐漏初筛的 Bug Issue，并在待补充/需脱敏 Bug 编辑正文后自动复筛。
2. Issue 状态漂移自愈：清理已关闭 Issue 的残留状态标签、同步认领人标签、释放孤儿“开发中”认领、补关已合入 PR 关联的开放 Issue。
3. PR CI 异常自愈：对故障取消/超时的 Run 自动触发重跑；对超 15 分钟未放行的首次贡献者 Run 发出维护者提醒；
   对彻底 0-Run 丢事件 PR，若配置了可选 HEALER_TOKEN 则 Close/Reopen 无侵入重触发，否则优雅降级贴出诊断卡片。
4. 门户陈旧度对账：仓库存在新活动但最新门户部署落后/被跳过时，通知流水线补同步门户。
5. 防死循环与降噪：24 小时内同指纹（head SHA / updated_at）最多自动修复 2 次（冷却 15 分钟），超限打 `状态: 阻塞` 转人工；
   同对象只维护一条带隐藏 JSON 状态锚点的诊断评论，原地编辑更新不刷屏。
"""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional, Tuple

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPT_DIR not in sys.path:
    sys.path.insert(0, SCRIPT_DIR)

from generate_community_data import REPO  # noqa: E402
from triage_bug_issue import (  # noqa: E402
    NEEDS_INFO_MARKER,
    PII_BLOCKED_MARKER,
    PROMOTED_MARKER,
    evaluate_bug_issue,
)


RECONCILER_MARKER_PREFIX = "<!-- hita-reconciler-state:"
RECONCILER_MARKER_SUFFIX = " -->"

MAX_ATTEMPTS_24H = 2
WINDOW_24H_SECONDS = 24 * 60 * 60
COOLDOWN_SECONDS = 15 * 60
STALE_EVENT_GRACE_SECONDS = 15 * 60
BUG_GRACE_SECONDS = 5 * 60
PORTAL_LAG_SECONDS = 5 * 60

ACTIVE_STATUS_LABELS = {"状态: 可认领", "状态: 开发中"}
ALL_TRIAGE_STATUS_LABELS = {"状态: 可认领", "状态: 开发中", "状态: 待讨论", "状态: 阻塞"}
FAILED_RUN_CONCLUSIONS = {"cancelled", "timed_out", "failure"}


def parse_iso_ts(value: Optional[str]) -> float:
    if not value:
        return 0.0
    text = value.strip()
    if text.endswith("Z"):
        text = text[:-1] + "+00:00"
    try:
        return datetime.fromisoformat(text).astimezone(timezone.utc).timestamp()
    except ValueError:
        return 0.0


def parse_reconciler_state(comments: List[Dict[str, Any]]) -> Optional[Tuple[int, Dict[str, Any]]]:
    for comment in reversed(comments or []):
        body = comment.get("body") or ""
        start = body.find(RECONCILER_MARKER_PREFIX)
        if start < 0:
            continue
        json_start = start + len(RECONCILER_MARKER_PREFIX)
        end = body.find(RECONCILER_MARKER_SUFFIX, json_start)
        if end < 0:
            continue
        raw_json = body[json_start:end].strip()
        try:
            parsed = json.loads(raw_json)
            if isinstance(parsed, dict):
                return int(comment.get("id", 0) or 0), parsed
        except (json.JSONDecodeError, ValueError):
            continue
    return None


def evaluate_backoff(
    state: Optional[Dict[str, Any]],
    now_ts: float,
    fingerprint: str,
    max_attempts: int = MAX_ATTEMPTS_24H,
    force: bool = False,
) -> Tuple[str, Dict[str, Any]]:
    prev = dict(state or {})
    if prev.get("fingerprint") != fingerprint:
        recent_attempts: List[int] = []
    else:
        raw_attempts = prev.get("attempts") or []
        recent_attempts = [
            int(ts)
            for ts in raw_attempts
            if isinstance(ts, (int, float)) and (now_ts - float(ts)) < WINDOW_24H_SECONDS
        ]
        recent_attempts.sort()

    if force:
        updated = dict(prev)
        updated["fingerprint"] = fingerprint
        updated["attempts"] = recent_attempts + [int(now_ts)]
        updated["escalated"] = False
        return "allow", updated

    if recent_attempts and (now_ts - recent_attempts[-1]) < COOLDOWN_SECONDS:
        kept = dict(prev)
        kept["fingerprint"] = fingerprint
        kept["attempts"] = recent_attempts
        return "cooldown", kept

    if len(recent_attempts) >= max_attempts:
        escalated = dict(prev)
        escalated["fingerprint"] = fingerprint
        escalated["attempts"] = recent_attempts
        escalated["escalated"] = True
        return "escalate", escalated

    next_state = dict(prev)
    next_state["fingerprint"] = fingerprint
    next_state["attempts"] = recent_attempts + [int(now_ts)]
    next_state["escalated"] = False
    return "allow", next_state


def render_diagnostic_comment(
    state: Dict[str, Any],
    title: str,
    lines: List[str],
    escalated: bool = False,
) -> str:
    compact = json.dumps(state, ensure_ascii=False, separators=(",", ":"), sort_keys=True)
    header = f"{RECONCILER_MARKER_PREFIX}{compact}{RECONCILER_MARKER_SUFFIX}\n### {title}"
    body_lines = [header, ""] + [f"- {line}" for line in lines]
    if escalated:
        body_lines.append("")
        body_lines.append("已达 24 小时内自动自愈上限（2 次），已熔断转人工处理，避免循环刷屏。")
    return "\n".join(body_lines)


def _issue_labels(issue: Dict[str, Any]) -> set[str]:
    return {
        lbl.get("name", "") if isinstance(lbl, dict) else str(lbl)
        for lbl in (issue.get("labels") or [])
    }


def _find_comment_with_marker(comments: List[Dict[str, Any]], marker: str) -> Optional[Dict[str, Any]]:
    for c in reversed(comments or []):
        if marker and marker in (c.get("body") or ""):
            return c
    return None


def _is_bug_issue(issue: Dict[str, Any]) -> bool:
    if issue.get("pull_request") is not None:
        return False
    labels = _issue_labels(issue)
    title = (issue.get("title") or "").strip()
    return "bug" in labels or title.startswith("[Bug]")


def plan_bug_retriage(
    issue: Dict[str, Any],
    comments: List[Dict[str, Any]],
    now_ts: float,
    force_check: bool = False,
) -> Optional[Dict[str, Any]]:
    if (issue.get("state") or "").lower() != "open" or not _is_bug_issue(issue):
        return None

    labels = _issue_labels(issue)
    comment_bodies = [c.get("body") or "" for c in (comments or [])]
    comments_text = "\n".join(comment_bodies)

    created_ts = parse_iso_ts(issue.get("created_at"))
    updated_ts = parse_iso_ts(issue.get("updated_at")) or created_ts

    has_any_status = bool(labels & (ALL_TRIAGE_STATUS_LABELS | {"duplicate", "invalid", "wontfix"}))
    if PROMOTED_MARKER in comments_text or "状态: 可认领" in labels:
        return None

    held_comment = _find_comment_with_marker(comments, PII_BLOCKED_MARKER) or _find_comment_with_marker(
        comments, NEEDS_INFO_MARKER
    )
    should_run = force_check
    if not has_any_status and (now_ts - created_ts) >= BUG_GRACE_SECONDS:
        should_run = True
    elif held_comment is not None:
        bot_ts = parse_iso_ts(held_comment.get("updated_at") or held_comment.get("created_at"))
        if updated_ts > bot_ts:
            should_run = True

    if not should_run:
        return None

    decision = evaluate_bug_issue(
        title=issue.get("title") or "",
        body=issue.get("body") or "",
        labels=sorted(labels),
        existing_comments=comment_bodies,
        issue_number=int(issue.get("number") or 0),
        reporter_login=((issue.get("user") or {}).get("login") or ""),
        recheck_bot_held=True,
    )
    if decision.get("action") == "skip":
        return None

    target_comment_id = None
    marker = decision.get("marker")
    if decision.get("update_existing") and marker:
        existing = _find_comment_with_marker(comments, marker)
        if existing:
            target_comment_id = int(existing.get("id") or 0) or None

    decision["target_comment_id"] = target_comment_id
    return decision


def plan_issue_state_heal(
    issue: Dict[str, Any],
    merged_prs: List[Dict[str, Any]],
    open_prs: List[Dict[str, Any]],
) -> Optional[Dict[str, Any]]:
    if issue.get("pull_request") is not None:
        return None
    number = int(issue.get("number") or 0)
    state = (issue.get("state") or "").lower()
    labels = _issue_labels(issue)
    assignees = [a.get("login", "") for a in (issue.get("assignees") or []) if a.get("login")]

    if state == "closed":
        stale = sorted(labels & ACTIVE_STATUS_LABELS)
        if stale:
            return {
                "action": "strip_stale_labels",
                "issue_number": number,
                "remove_labels": stale,
                "add_labels": [],
                "reason": "closed issue retained active status label",
            }
        return None

    close_pattern = re.compile(rf"(?:Closes|Fixes|Resolves)\s+#{number}\b", re.IGNORECASE)
    for pr in merged_prs or []:
        if pr.get("merged_at") and close_pattern.search(pr.get("body") or ""):
            stale = sorted(labels & ACTIVE_STATUS_LABELS)
            return {
                "action": "close_from_merged_pr",
                "issue_number": number,
                "pr_number": int(pr.get("number") or 0),
                "remove_labels": stale,
                "add_labels": [],
                "reason": f"PR #{pr.get('number')} merged with Closes #{number}",
            }

    if assignees and "状态: 可认领" in labels:
        return {
            "action": "sync_claimed",
            "issue_number": number,
            "remove_labels": ["状态: 可认领"],
            "add_labels": [] if "状态: 开发中" in labels else ["状态: 开发中"],
            "reason": "issue has assignees but still labeled 状态: 可认领",
        }

    if "状态: 开发中" in labels and not assignees:
        ref_pattern = re.compile(rf"(?:#|issue/|issues/){number}\b", re.IGNORECASE)
        linked_open_pr = any(
            ref_pattern.search((pr.get("title") or "") + "\n" + (pr.get("body") or ""))
            for pr in (open_prs or [])
        )
        if not linked_open_pr:
            return {
                "action": "release_orphan_claim",
                "issue_number": number,
                "remove_labels": ["状态: 开发中"],
                "add_labels": [] if "状态: 可认领" in labels else ["状态: 可认领"],
                "reason": "labeled 状态: 开发中 with no assignees or open PR",
            }

    return None


def plan_pr_ci_heal(
    pr: Dict[str, Any],
    runs: List[Dict[str, Any]],
    comments: List[Dict[str, Any]],
    now_ts: float,
    has_healer_token: bool,
    owner_mention: str = "",
    force: bool = False,
) -> Optional[Dict[str, Any]]:
    pr_number = int(pr.get("number") or 0)
    head_sha = ((pr.get("head") or {}).get("sha") or "").strip()
    if not head_sha:
        return None

    anchor = parse_reconciler_state(comments)
    existing_comment_id = anchor[0] if anchor and anchor[0] > 0 else None
    prev_state = anchor[1] if anchor else None

    sha_runs = [r for r in (runs or []) if r.get("head_sha") == head_sha]
    if not sha_runs:
        updated_ts = parse_iso_ts(pr.get("updated_at") or pr.get("created_at"))
        if not force and (now_ts - updated_ts) < STALE_EVENT_GRACE_SECONDS:
            return None
        if has_healer_token:
            decision, next_state = evaluate_backoff(
                prev_state,
                now_ts,
                fingerprint=f"zero-run:{head_sha}",
                force=force,
            )
            if decision == "cooldown":
                return None
            if decision == "escalate":
                mention = f"@{owner_mention} " if owner_mention else ""
                return {
                    "action": "escalate",
                    "pr_number": pr_number,
                    "existing_comment_id": existing_comment_id,
                    "comment": render_diagnostic_comment(
                        next_state,
                        "CI 漏触发自动重触发已熔断",
                        [
                            f"{mention}已尝试对提交 `{head_sha[:7]}` 重新打开触发 CI 达 2 次，仍未产生 Workflow Run，请人工检查 GitHub Actions 状态页。",
                        ],
                        escalated=True,
                    ),
                }
            return {
                "action": "reopen_pr",
                "pr_number": pr_number,
                "existing_comment_id": existing_comment_id,
                "comment": render_diagnostic_comment(
                    next_state,
                    "检测到 PR 漏触发 CI（0 Run），已自动关闭重开补触发",
                    [
                        f"提交 `{head_sha[:7]}` 已超过 15 分钟没有任何 Actions 运行记录，已通过维护令牌自动重触发 Webhook。",
                    ],
                ),
            }

        if not force and prev_state and prev_state.get("notified_zero_sha") == head_sha:
            return None
        next_state = dict(prev_state or {})
        next_state["notified_zero_sha"] = head_sha
        mention = f"@{owner_mention} " if owner_mention else ""
        return {
            "action": "notify_zero_run",
            "pr_number": pr_number,
            "existing_comment_id": existing_comment_id,
            "comment": render_diagnostic_comment(
                next_state,
                "检测到 PR 漏触发 CI（0 Run）· 平台受限待人工一键补触发",
                [
                    f"{mention}当前 PR（`{head_sha[:7]}`）未生成任何 Actions Run（可能提交时 GitHub Webhook 发生抖动）。",
                    "默认 `GITHUB_TOKEN` 在规则保护下无法通过关闭重开唤醒 CI；如需全自动处理可在仓库 Secrets 配置可选 `HEALER_TOKEN`（classic/fine-grained PAT）。",
                    f"立即可用的补救命令：`gh pr close {pr_number} && gh pr reopen {pr_number}`（或请作者推送空提交 `git commit --allow-empty -m \"ci: retrigger\" && git push`）。",
                ],
            ),
        }

    latest_by_workflow: Dict[str, Dict[str, Any]] = {}
    for r in sha_runs:
        wf_name = r.get("name") or str(r.get("workflow_id") or "workflow")
        prev = latest_by_workflow.get(wf_name)
        if prev is None or int(r.get("id") or 0) > int(prev.get("id") or 0):
            latest_by_workflow[wf_name] = r

    rerunnable: List[Dict[str, Any]] = []
    action_required_runs: List[Dict[str, Any]] = []
    for r in latest_by_workflow.values():
        status = (r.get("status") or "").lower()
        conclusion = (r.get("conclusion") or "").lower()
        if status != "completed":
            continue
        if conclusion in FAILED_RUN_CONCLUSIONS:
            rerunnable.append(r)
        elif conclusion == "action_required":
            updated_ts = parse_iso_ts(r.get("updated_at") or r.get("created_at"))
            if force or (now_ts - updated_ts) >= STALE_EVENT_GRACE_SECONDS:
                action_required_runs.append(r)

    if rerunnable:
        decision, next_state = evaluate_backoff(
            prev_state,
            now_ts,
            fingerprint=f"rerun:{head_sha}",
            force=force,
        )
        run_summary = "、".join(f"`{r.get('name')}` (#{r.get('id')}, {r.get('conclusion')})" for r in rerunnable)
        if decision == "cooldown":
            return None
        if decision == "escalate":
            mention = f"@{owner_mention} " if owner_mention else ""
            return {
                "action": "escalate",
                "pr_number": pr_number,
                "existing_comment_id": existing_comment_id,
                "comment": render_diagnostic_comment(
                    next_state,
                    "CI 自动重跑已达上限",
                    [
                        f"{mention}提交 `{head_sha[:7]}` 的以下检查在 24 小时内已自动重跑 2 次仍未通过：{run_summary}。",
                        "请人工查看失败日志确认是否为真实代码报错。",
                    ],
                    escalated=True,
                ),
            }
        return {
            "action": "rerun_runs",
            "pr_number": pr_number,
            "run_ids": [int(r["id"]) for r in rerunnable],
            "existing_comment_id": existing_comment_id,
            "comment": render_diagnostic_comment(
                next_state,
                "已自动重跑异常中断的 CI 检查",
                [
                    f"检测到提交 `{head_sha[:7]}` 存在异常中断/失败的检查：{run_summary}，已自动触发重跑（24 小时内第 {len(next_state['attempts'])}/{MAX_ATTEMPTS_24H} 次）。",
                ],
            ),
        }

    if action_required_runs:
        if not force and prev_state and prev_state.get("notified_action_sha") == head_sha:
            return None
        next_state = dict(prev_state or {})
        next_state["notified_action_sha"] = head_sha
        mention = f"@{owner_mention} " if owner_mention else ""
        links = "、".join(f"[{r.get('name')}]({r.get('html_url') or ''})" for r in action_required_runs)
        return {
            "action": "notify_action_required",
            "pr_number": pr_number,
            "existing_comment_id": existing_comment_id,
            "comment": render_diagnostic_comment(
                next_state,
                "首次贡献者 Fork PR 待维护者放行 CI",
                [
                    f"{mention}以下工作流已处于 `action_required` 等待超过 15 分钟：{links}。",
                    "出于安全边界，自愈器不会自动放行未审查的外部 Fork 代码，请在 PR 页或下方链接点击 **Approve and run**。",
                ],
            ),
        }

    return None


def plan_portal_sync(
    latest_activity_ts: float,
    latest_portal_success_ts: float,
    has_running_portal: bool,
) -> bool:
    if has_running_portal:
        return False
    if latest_activity_ts <= 0:
        return False
    return latest_activity_ts > (latest_portal_success_ts + PORTAL_LAG_SECONDS)


class GitHubClient:
    def __init__(self, repo: str, token: str, healer_token: Optional[str] = None) -> None:
        self.repo = repo
        self.token = token
        self.healer_token = (healer_token or "").strip() or None

    def request(
        self,
        method: str,
        path: str,
        data: Optional[Any] = None,
        use_healer_token: bool = False,
    ) -> Any:
        url = path if path.startswith("https://") else f"https://api.github.com{path}"
        tok = self.healer_token if (use_healer_token and self.healer_token) else self.token
        headers = {
            "Accept": "application/vnd.github+json",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "oh-my-hita-task-reconciler",
        }
        if tok:
            headers["Authorization"] = f"Bearer {tok}"
        body = None
        if data is not None:
            body = json.dumps(data, ensure_ascii=False).encode("utf-8")
            headers["Content-Type"] = "application/json; charset=utf-8"
        req = urllib.request.Request(url, data=body, headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=30) as resp:
                raw = resp.read().decode("utf-8")
                return json.loads(raw) if raw.strip() else {}
        except urllib.error.HTTPError as err:
            detail = err.read().decode("utf-8", errors="replace")
            raise RuntimeError(f"GitHub API {method} {path} -> HTTP {err.code}: {detail}") from err

    def list_issues(self, state: str = "open", per_page: int = 50) -> List[Dict[str, Any]]:
        res = self.request(
            "GET",
            f"/repos/{self.repo}/issues?state={urllib.parse.quote(state)}&sort=updated&direction=desc&per_page={per_page}",
        )
        return [item for item in res if item.get("pull_request") is None]

    def list_pulls(self, state: str = "open", per_page: int = 30) -> List[Dict[str, Any]]:
        return self.request(
            "GET",
            f"/repos/{self.repo}/pulls?state={urllib.parse.quote(state)}&sort=updated&direction=desc&per_page={per_page}",
        )

    def list_comments(self, number: int) -> List[Dict[str, Any]]:
        return self.request(
            "GET",
            f"/repos/{self.repo}/issues/{number}/comments?per_page=100",
        )

    def list_runs(self, head_sha: Optional[str] = None, per_page: int = 30) -> List[Dict[str, Any]]:
        qs = f"per_page={per_page}"
        if head_sha:
            qs += f"&head_sha={urllib.parse.quote(head_sha)}"
        data = self.request("GET", f"/repos/{self.repo}/actions/runs?{qs}")
        return data.get("workflow_runs") or []

    def upsert_comment(self, number: int, comment_id: Optional[int], body: str) -> None:
        if comment_id:
            self.request("PATCH", f"/repos/{self.repo}/issues/comments/{comment_id}", {"body": body})
        else:
            self.request("POST", f"/repos/{self.repo}/issues/{number}/comments", {"body": body})

    def remove_label(self, number: int, name: str) -> None:
        encoded = urllib.parse.quote(name, safe="")
        try:
            self.request("DELETE", f"/repos/{self.repo}/issues/{number}/labels/{encoded}")
        except RuntimeError as err:
            if "HTTP 404" not in str(err):
                raise

    def add_labels(self, number: int, labels: List[str]) -> None:
        if labels:
            self.request("POST", f"/repos/{self.repo}/issues/{number}/labels", {"labels": labels})


def run_reconcile(
    client: GitHubClient,
    apply: bool = False,
    target_number: Optional[int] = None,
    mode: str = "all",
    force: bool = False,
    now_ts: Optional[float] = None,
) -> Dict[str, Any]:
    now = now_ts if now_ts is not None else datetime.now(timezone.utc).timestamp()
    owner_login = client.repo.split("/")[0]
    actions_taken: List[str] = []
    portal_needs_sync = False

    open_issues = client.list_issues(state="open", per_page=60)
    closed_issues = client.list_issues(state="closed", per_page=25)
    open_prs = client.list_pulls(state="open", per_page=30)
    closed_prs = client.list_pulls(state="closed", per_page=25)
    merged_prs = [p for p in closed_prs if p.get("merged_at")]

    if target_number is not None:
        issue_candidates = [i for i in open_issues + closed_issues if int(i.get("number") or 0) == target_number]
        pr_candidates = [p for p in open_prs if int(p.get("number") or 0) == target_number]
    else:
        issue_candidates = open_issues + closed_issues
        pr_candidates = open_prs

    if mode in ("all", "issue"):
        for issue in issue_candidates:
            num = int(issue.get("number") or 0)
            comments = client.list_comments(num) if (_is_bug_issue(issue) and issue.get("state") == "open") else []
            bug_plan = plan_bug_retriage(issue, comments, now, force_check=force)
            if bug_plan:
                desc = f"Issue #{num} Bug 复筛 -> {bug_plan['action']}"
                actions_taken.append(desc)
                if bug_plan["action"] == "promote":
                    portal_needs_sync = True
                if apply:
                    for lbl in bug_plan.get("remove_labels") or []:
                        client.remove_label(num, lbl)
                    client.add_labels(num, bug_plan.get("add_labels") or [])
                    if bug_plan.get("comment"):
                        client.upsert_comment(num, bug_plan.get("target_comment_id"), bug_plan["comment"])

            state_plan = plan_issue_state_heal(issue, merged_prs, open_prs)
            if state_plan:
                desc = f"Issue #{num} 状态修复 -> {state_plan['action']} ({state_plan['reason']})"
                actions_taken.append(desc)
                portal_needs_sync = True
                if apply:
                    for lbl in state_plan.get("remove_labels") or []:
                        client.remove_label(num, lbl)
                    client.add_labels(num, state_plan.get("add_labels") or [])
                    if state_plan["action"] == "close_from_merged_pr":
                        client.request("PATCH", f"/repos/{client.repo}/issues/{num}", {"state": "closed"})
                        client.upsert_comment(
                            num,
                            None,
                            f"🤖 检测到关联 PR #{state_plan['pr_number']} 已合入主干，已由自愈巡检自动补全关单并清理遗留状态标签。",
                        )

    if mode in ("all", "pr"):
        for pr in pr_candidates:
            num = int(pr.get("number") or 0)
            head_sha = ((pr.get("head") or {}).get("sha") or "").strip()
            runs = client.list_runs(head_sha=head_sha, per_page=20)
            comments = client.list_comments(num)
            pr_plan = plan_pr_ci_heal(
                pr=pr,
                runs=runs,
                comments=comments,
                now_ts=now,
                has_healer_token=bool(client.healer_token),
                owner_mention=owner_login,
                force=force,
            )
            if not pr_plan:
                continue
            actions_taken.append(f"PR #{num} CI 处理 -> {pr_plan['action']}")
            if apply:
                act = pr_plan["action"]
                if act == "rerun_runs":
                    for run_id in pr_plan["run_ids"]:
                        try:
                            client.request("POST", f"/repos/{client.repo}/actions/runs/{run_id}/rerun-failed-jobs")
                        except RuntimeError:
                            client.request("POST", f"/repos/{client.repo}/actions/runs/{run_id}/rerun")
                elif act == "reopen_pr":
                    client.request("PATCH", f"/repos/{client.repo}/pulls/{num}", {"state": "closed"}, use_healer_token=True)
                    client.request("PATCH", f"/repos/{client.repo}/pulls/{num}", {"state": "open"}, use_healer_token=True)
                if pr_plan.get("comment"):
                    client.upsert_comment(num, pr_plan.get("existing_comment_id"), pr_plan["comment"])

    if mode in ("all", "portal"):
        recent_runs = client.list_runs(per_page=40)
        portal_runs = [r for r in recent_runs if r.get("name") == "Deploy Community Portal"]
        has_running_portal = any((r.get("status") or "").lower() != "completed" for r in portal_runs)
        latest_portal_success_ts = max(
            [parse_iso_ts(r.get("updated_at") or r.get("created_at")) for r in portal_runs if r.get("conclusion") == "success"]
            or [0.0]
        )
        activity_timestamps = [
            parse_iso_ts(i.get("updated_at")) for i in open_issues + closed_issues[:5]
        ] + [
            parse_iso_ts(p.get("merged_at")) for p in merged_prs[:5]
        ]
        latest_activity_ts = max(activity_timestamps or [0.0])
        if plan_portal_sync(latest_activity_ts, latest_portal_success_ts, has_running_portal):
            portal_needs_sync = True
            actions_taken.append("Portal 状态滞后 -> 触发增量部署同步")

    return {
        "actions": actions_taken,
        "sync_portal": portal_needs_sync,
        "mode": mode,
        "applied": apply,
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="OH-MY-HITA Task Trigger Reconciler")
    parser.add_argument("--repo", default=os.environ.get("GITHUB_REPOSITORY", REPO))
    parser.add_argument("--target", type=int, default=None, help="Optional single issue or PR number")
    parser.add_argument("--mode", choices=["all", "issue", "pr", "portal"], default="all")
    parser.add_argument("--force", action="store_true", help="Bypass cooldown/24h limits (maintainer /heal)")
    parser.add_argument("--dry-run", action="store_true", help="Plan actions without mutating GitHub")
    parser.add_argument("--apply", action="store_true", help="Execute planned healing mutations")
    parser.add_argument("--github-output", default=os.environ.get("GITHUB_OUTPUT", ""))
    args = parser.parse_args()

    apply_mode = bool(args.apply and not args.dry_run)
    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN") or ""
    healer_token = os.environ.get("HEALER_TOKEN") or ""

    client = GitHubClient(repo=args.repo, token=token, healer_token=healer_token)
    summary = run_reconcile(
        client=client,
        apply=apply_mode,
        target_number=args.target,
        mode=args.mode,
        force=args.force,
    )

    if args.github_output:
        with open(args.github_output, "a", encoding="utf-8") as fp:
            fp.write(f"sync_portal={'true' if summary['sync_portal'] else 'false'}\n")
            fp.write(f"actions_count={len(summary['actions'])}\n")

    print(json.dumps(summary, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
