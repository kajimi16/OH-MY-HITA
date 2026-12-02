#!/usr/bin/env python3
"""
单元测试：任务触发自愈器（reconcile_tasks.py）与副产品 Bug 建单工具（spawn_side_bug.py）。
"""

from __future__ import annotations

import os
import sys
import unittest

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPT_DIR not in sys.path:
    sys.path.insert(0, SCRIPT_DIR)

from reconcile_tasks import (  # noqa: E402
    BUG_GRACE_SECONDS,
    COOLDOWN_SECONDS,
    PORTAL_LAG_SECONDS,
    RECONCILER_MARKER_PREFIX,
    STALE_EVENT_GRACE_SECONDS,
    evaluate_backoff,
    parse_reconciler_state,
    plan_bug_retriage,
    plan_issue_state_heal,
    plan_portal_sync,
    plan_pr_ci_heal,
    render_diagnostic_comment,
)
from spawn_side_bug import prepare_side_bug  # noqa: E402
from test_bug_triage import make_bug_body  # noqa: E402
from triage_bug_issue import NEEDS_INFO_MARKER, PII_BLOCKED_MARKER, PROMOTED_MARKER  # noqa: E402


class ReconcilerStateAndBackoffTests(unittest.TestCase):
    def test_anchor_round_trip_and_24h_backoff_escalation(self) -> None:
        now = 1_800_000_000.0
        kind1, st1 = evaluate_backoff(None, now, fingerprint="sha-a")
        self.assertEqual("allow", kind1)
        self.assertEqual([int(now)], st1["attempts"])

        body = render_diagnostic_comment(st1, "诊断标题", ["动作 1"])
        self.assertIn(RECONCILER_MARKER_PREFIX, body)
        parsed = parse_reconciler_state([{"id": 999, "body": body}])
        self.assertIsNotNone(parsed)
        cid, loaded_state = parsed  # type: ignore[misc]
        self.assertEqual(999, cid)
        self.assertEqual(st1, loaded_state)

        # 冷却期内拒绝重跑
        kind_cd, _ = evaluate_backoff(loaded_state, now + COOLDOWN_SECONDS - 10, fingerprint="sha-a")
        self.assertEqual("cooldown", kind_cd)

        # 冷却过后第 2 次允许
        kind2, st2 = evaluate_backoff(loaded_state, now + COOLDOWN_SECONDS + 10, fingerprint="sha-a")
        self.assertEqual("allow", kind2)
        self.assertEqual(2, len(st2["attempts"]))

        # 第 3 次超出 24h 上限触发熔断
        kind3, st3 = evaluate_backoff(st2, now + COOLDOWN_SECONDS * 2 + 20, fingerprint="sha-a")
        self.assertEqual("escalate", kind3)
        self.assertTrue(st3["escalated"])

        # 一旦提交发生变化（fingerprint 更新），自动重置计数
        kind_new, st_new = evaluate_backoff(st3, now + COOLDOWN_SECONDS * 2 + 30, fingerprint="sha-b")
        self.assertEqual("allow", kind_new)
        self.assertEqual(1, len(st_new["attempts"]))


class BugRetriagePlannerTests(unittest.TestCase):
    def test_missed_initial_bug_after_grace_promotes(self) -> None:
        now = 1_800_001_000.0
        fresh_issue = {
            "number": 50,
            "state": "open",
            "title": "[Bug]: 课表点击切周无效",
            "body": make_bug_body(area="桌面端"),
            "labels": [{"name": "bug"}],
            "user": {"login": "alice"},
            "created_at": "2027-01-15T08:00:00Z",
            "updated_at": "2027-01-15T08:00:00Z",
        }
        too_early = plan_bug_retriage(fresh_issue, [], now_ts=1_800_001_600.0 + 30)
        # 确保时间戳按 created_at 计算对比：超过 5 分钟才兜底
        created_ts = 1799999000.0
        fresh_ts_iso = "2027-01-15T08:00:00Z"
        from reconcile_tasks import parse_iso_ts
        created_epoch = parse_iso_ts(fresh_ts_iso)

        self.assertIsNone(plan_bug_retriage(fresh_issue, [], now_ts=created_epoch + BUG_GRACE_SECONDS - 5))
        healed = plan_bug_retriage(fresh_issue, [], now_ts=created_epoch + BUG_GRACE_SECONDS + 10)
        self.assertIsNotNone(healed)
        assert healed is not None
        self.assertEqual("promote", healed["action"])
        self.assertNotEqual(created_ts, 0)

    def test_edited_after_needs_info_promotes_and_ignores_already_promoted(self) -> None:
        issue = {
            "number": 51,
            "state": "open",
            "title": "[Bug]: 导入卡住",
            "body": make_bug_body(),
            "labels": [{"name": "bug"}, {"name": "状态: 待讨论"}],
            "user": {"login": "bob"},
            "created_at": "2027-01-15T08:00:00Z",
            "updated_at": "2027-01-15T08:20:00Z",
        }
        old_comment = {
            "id": 101,
            "body": f"{NEEDS_INFO_MARKER}\n请补充复现步骤",
            "created_at": "2027-01-15T08:01:00Z",
            "updated_at": "2027-01-15T08:01:00Z",
        }
        plan = plan_bug_retriage(issue, [old_comment], now_ts=2_000_000_000.0)
        self.assertIsNotNone(plan)
        assert plan is not None
        self.assertEqual("promote", plan["action"])

        already_promoted = {
            "number": 52,
            "state": "open",
            "title": "[Bug]: 已转化",
            "body": make_bug_body(),
            "labels": [{"name": "bug"}, {"name": "状态: 可认领"}],
            "user": {"login": "bob"},
            "created_at": "2027-01-15T08:00:00Z",
            "updated_at": "2027-01-15T08:20:00Z",
        }
        self.assertIsNone(
            plan_bug_retriage(
                already_promoted,
                [{"id": 102, "body": PROMOTED_MARKER, "created_at": "2027-01-15T08:02:00Z"}],
                now_ts=2_000_000_000.0,
            )
        )


class IssueStateAndPrCiPlannerTests(unittest.TestCase):
    def test_issue_state_drift_healing_rules(self) -> None:
        closed_stale = {
            "number": 10,
            "state": "closed",
            "labels": [{"name": "状态: 可认领"}, {"name": "模块: 桌面端"}],
            "assignees": [],
        }
        p1 = plan_issue_state_heal(closed_stale, [], [])
        self.assertIsNotNone(p1)
        assert p1 is not None
        self.assertEqual("strip_stale_labels", p1["action"])
        self.assertEqual(["状态: 可认领"], p1["remove_labels"])

        claimed_stale = {
            "number": 11,
            "state": "open",
            "labels": [{"name": "状态: 可认领"}],
            "assignees": [{"login": "dev1"}],
        }
        p2 = plan_issue_state_heal(claimed_stale, [], [])
        assert p2 is not None
        self.assertEqual("sync_claimed", p2["action"])
        self.assertEqual(["状态: 开发中"], p2["add_labels"])

        orphan_wip = {
            "number": 12,
            "state": "open",
            "labels": [{"name": "状态: 开发中"}],
            "assignees": [],
        }
        p3 = plan_issue_state_heal(orphan_wip, [], [{"number": 99, "title": "unrelated", "body": "no ref"}])
        assert p3 is not None
        self.assertEqual("release_orphan_claim", p3["action"])

        open_with_merged_pr = {
            "number": 14,
            "state": "open",
            "labels": [{"name": "状态: 开发中"}],
            "assignees": [{"login": "dev2"}],
        }
        p4 = plan_issue_state_heal(
            open_with_merged_pr,
            [{"number": 29, "merged_at": "2026-12-02T19:07:29Z", "body": "Closes #14"}],
            [],
        )
        assert p4 is not None
        self.assertEqual("close_from_merged_pr", p4["action"])

    def test_pr_ci_heal_covers_rerun_action_required_and_zero_run_modes(self) -> None:
        from reconcile_tasks import parse_iso_ts

        pr = {
            "number": 26,
            "head": {"sha": "abc123456"},
            "created_at": "2027-01-15T08:00:00Z",
            "updated_at": "2027-01-15T08:00:00Z",
        }
        base_ts = parse_iso_ts("2027-01-15T08:00:00Z")

        # 1) cancelled Run -> rerun_runs
        cancelled_run = [{
            "id": 701,
            "name": "Dev build",
            "head_sha": "abc123456",
            "status": "completed",
            "conclusion": "cancelled",
            "updated_at": "2027-01-15T08:10:00Z",
        }]
        h1 = plan_pr_ci_heal(pr, cancelled_run, [], base_ts + 700, has_healer_token=False, owner_mention="kajimi16")
        assert h1 is not None
        self.assertEqual("rerun_runs", h1["action"])
        self.assertEqual([701], h1["run_ids"])

        # 2) action_required > 15m -> 只提醒，绝不自动放行 Fork PR
        fork_run = [{
            "id": 702,
            "name": "Dev build",
            "head_sha": "abc123456",
            "status": "completed",
            "conclusion": "action_required",
            "updated_at": "2027-01-15T08:00:00Z",
            "html_url": "https://github.com/kajimi16/OH-MY-HITA/actions/runs/702",
        }]
        h2 = plan_pr_ci_heal(pr, fork_run, [], base_ts + STALE_EVENT_GRACE_SECONDS + 30, has_healer_token=True, owner_mention="kajimi16")
        assert h2 is not None
        self.assertEqual("notify_action_required", h2["action"])

        # 3) 0-Run PR > 15m：有 HEALER_TOKEN -> reopen_pr；无 HEALER_TOKEN -> 降级提示卡片
        h3_auto = plan_pr_ci_heal(pr, [], [], base_ts + STALE_EVENT_GRACE_SECONDS + 30, has_healer_token=True, owner_mention="kajimi16")
        assert h3_auto is not None
        self.assertEqual("reopen_pr", h3_auto["action"])

        h3_degraded = plan_pr_ci_heal(pr, [], [], base_ts + STALE_EVENT_GRACE_SECONDS + 30, has_healer_token=False, owner_mention="kajimi16")
        assert h3_degraded is not None
        self.assertEqual("notify_zero_run", h3_degraded["action"])
        self.assertIn("HEALER_TOKEN", h3_degraded["comment"])

    def test_portal_sync_lag_check(self) -> None:
        self.assertTrue(plan_portal_sync(2000.0, 1000.0, has_running_portal=False))
        self.assertFalse(plan_portal_sync(2000.0, 1000.0, has_running_portal=True))
        self.assertFalse(plan_portal_sync(1200.0, 1000.0, has_running_portal=False))
        self.assertFalse(plan_portal_sync(1000.0 + PORTAL_LAG_SECONDS, 1000.0, has_running_portal=False))


class SideBugHelperTests(unittest.TestCase):
    def test_side_bug_blocks_pii_and_duplicates(self) -> None:
        secret_token = "CASTGC" + "=TGT-9988776655"
        pii_res = prepare_side_bug(
            title="导出课表异常",
            discovered_while=12,
            platform="Desktop",
            area="桌面端",
            steps="导出后点击重试按钮无响应",
            expected="弹出成功提示",
            actual="控制台打印错误日志",
            logs=f"Cookie={secret_token}",
        )
        self.assertFalse(pii_res["ok"])
        self.assertEqual("pii_detected", pii_res["reason"])

        dup_res = prepare_side_bug(
            title="[Bug]: 桌面端课表切周快捷键无响应",
            discovered_while=8,
            platform="Desktop",
            area="桌面端",
            steps="在插件页或课表页按下方向键无反馈",
            expected="正常切换周次",
            actual="没有任何反应",
            existing_issues=[{"number": 77, "title": "[Bug]: 桌面端课表切周快捷键无响应异常"}],
        )
        self.assertFalse(dup_res["ok"])
        self.assertEqual("duplicate_found", dup_res["reason"])

        ok_res = prepare_side_bug(
            title="深色主题下周次下拉菜单分割线过暗",
            discovered_while=8,
            platform="Desktop",
            area="桌面端",
            steps="切换深色主题后点击周次下拉菜单",
            expected="边框对比度清晰",
            actual="边框几乎与背景融为一体",
            existing_issues=[{"number": 77, "title": "[Bug]: 完全无关的问题"}],
        )
        self.assertTrue(ok_res["ok"])
        self.assertIn("Discovered-While: #8", ok_res["body"])
        self.assertTrue(ok_res["title"].startswith("[Bug]: "))


if __name__ == "__main__":
    unittest.main()
