#!/usr/bin/env python3
"""
单元测试：Bug 自动分拣引擎（triage_bug_issue.py）与任务快照生成逻辑（generate_community_data.py）。
"""

from __future__ import annotations

import os
import sys
import unittest

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
if SCRIPT_DIR not in sys.path:
    sys.path.insert(0, SCRIPT_DIR)

from generate_community_data import compute_stages, issue_to_task, merge_contributors  # noqa: E402
from triage_bug_issue import (  # noqa: E402
    NEEDS_INFO_MARKER,
    PII_BLOCKED_MARKER,
    PROMOTED_MARKER,
    evaluate_bug_issue,
)


def make_bug_body(
    platform: str = "Android 端",
    area: str = "Android 课表 / 日程 / 提醒 / 主界面",
    steps: str = "1. 打开应用进入更多页\n2. 点击上课提醒设置\n3. 查看默认提前分钟数显示异常",
    expected: str = "预期：显示 10 分钟；实际：写死显示 15 分钟导致误解",
    logs: str = "_No response_",
) -> str:
    return (
        f"### 运行平台\n\n{platform}\n\n"
        f"### 涉及功能 / 模块\n\n{area}\n\n"
        f"### 应用版本与来源\n\n0.11.0\n\n"
        f"### 当前整合包 / 插件组合\n\nhita-android-3.3.1\n\n"
        f"### 复现步骤\n\n{steps}\n\n"
        f"### 预期行为 vs 实际行为\n\n{expected}\n\n"
        f"### 脱敏日志 / 截图 / 诊断信息（可选）\n\n{logs}\n"
    )


class BugTriageTests(unittest.TestCase):
    def test_valid_android_bug_promotes_with_expected_labels_and_comment(self) -> None:
        res = evaluate_bug_issue(
            title="[Bug]: 更多页上课提醒显示与默认分钟数不一致",
            body=make_bug_body(area="Android 课表 / 日程 / 提醒 / 主界面"),
            labels=["bug"],
            existing_comments=[],
            issue_number=31,
            reporter_login="student_a",
        )
        self.assertEqual("promote", res["action"])
        self.assertIn("状态: 可认领", res["add_labels"])
        self.assertIn("help wanted", res["add_labels"])
        self.assertIn("类型: 修复", res["add_labels"])
        self.assertIn("模块: 界面", res["add_labels"])
        self.assertIn(PROMOTED_MARKER, res["comment"])
        self.assertIn("你**不需要自己写代码**", res["comment"])
        self.assertIn("Closes #31", res["comment"])

    def test_valid_desktop_bug_assigns_desktop_module(self) -> None:
        res = evaluate_bug_issue(
            title="[Bug]: 桌面端 Windows 导入 ICS 后窗口显示异常",
            body=make_bug_body(
                platform="桌面端（Linux / Windows / macOS）",
                area="桌面端（Compose Desktop 课表 / 插件）",
            ),
            labels=["bug"],
            existing_comments=[],
            issue_number=32,
            reporter_login="win_user",
        )
        self.assertEqual("promote", res["action"])
        self.assertIn("模块: 桌面端", res["add_labels"])

    def test_plugin_bug_assigns_plugin_module(self) -> None:
        res = evaluate_bug_issue(
            title="[Bug]: 整合包安装中途失败后依赖状态未恢复",
            body=make_bug_body(area="Android 插件市场 / 整合包 / 第三方插件"),
            labels=["bug"],
            existing_comments=[],
            issue_number=33,
        )
        self.assertEqual("promote", res["action"])
        self.assertIn("模块: 插件", res["add_labels"])

    def test_pii_in_logs_blocks_promotion_and_never_echoes_secret(self) -> None:
        secret_cookie = "CASTGC" + "=TGT-9876543210abcdef"
        secret_mobile = "139" + "12345678"
        res = evaluate_bug_issue(
            title="[Bug]: 登录失败",
            body=make_bug_body(
                logs=f"Cookie: {secret_cookie}\n手机号：{secret_mobile}\n学号：202312345"
            ),
            labels=["bug"],
            existing_comments=[],
            issue_number=34,
            reporter_login="careless_user",
        )
        self.assertEqual("pii_blocked", res["action"])
        self.assertEqual(["状态: 阻塞"], res["add_labels"])
        self.assertIn("状态: 可认领", res["remove_labels"])
        self.assertIn(PII_BLOCKED_MARKER, res["comment"])
        self.assertNotIn("TGT-9876543210", res["comment"])
        self.assertNotIn(secret_mobile, res["comment"])
        self.assertNotIn("202312345", res["comment"])

    def test_dummy_test_credentials_do_not_false_positive(self) -> None:
        res = evaluate_bug_issue(
            title="[Bug]: 测试脱敏 Cookie 校验",
            body=make_bug_body(logs="使用脱敏样例 Cookie: CASTGC=test-tgt 与手机 13800138000"),
            labels=["bug"],
            existing_comments=[],
            issue_number=35,
        )
        self.assertEqual("promote", res["action"])

    def test_too_short_bug_routes_to_pending_discussion(self) -> None:
        res = evaluate_bug_issue(
            title="[Bug]: 闪退",
            body=make_bug_body(steps="闪退了", expected="能打开"),
            labels=["bug"],
            existing_comments=[],
            issue_number=36,
            reporter_login="brief_user",
        )
        self.assertEqual("needs_info", res["action"])
        self.assertEqual(["状态: 待讨论"], res["add_labels"])
        self.assertIn(NEEDS_INFO_MARKER, res["comment"])

    def test_idempotency_and_maintainer_force_promote(self) -> None:
        # 已有保护性标签或已转化标记时默认跳过
        skipped = evaluate_bug_issue(
            title="[Bug]: 已处理",
            body=make_bug_body(),
            labels=["bug", "状态: 待讨论"],
            existing_comments=[],
            issue_number=37,
        )
        self.assertEqual("skip", skipped["action"])

        already = evaluate_bug_issue(
            title="[Bug]: 重复触发",
            body=make_bug_body(),
            labels=["bug"],
            existing_comments=[f"{PROMOTED_MARKER}\n已同步"],
            issue_number=38,
        )
        self.assertEqual("skip", already["action"])

        # 维护者 /转任务 绕过字数门禁，但仍会拦截真实隐私
        forced = evaluate_bug_issue(
            title="[Bug]: 简短但已口头确认",
            body=make_bug_body(steps="点课表崩", expected="不应崩"),
            labels=["bug", "状态: 待讨论"],
            existing_comments=[],
            issue_number=39,
            force_promote=True,
        )
        self.assertEqual("promote", forced["action"])
        self.assertIn("状态: 待讨论", forced["remove_labels"])

    def test_recheck_bot_held_promotes_edited_needs_info_and_redacted_pii(self) -> None:
        promoted_from_needs_info = evaluate_bug_issue(
            title="[Bug]: 补充完毕",
            body=make_bug_body(),
            labels=["bug", "状态: 待讨论"],
            existing_comments=[f"{NEEDS_INFO_MARKER}\n请补充复现步骤"],
            issue_number=43,
            reporter_login="student_b",
            recheck_bot_held=True,
        )
        self.assertEqual("promote", promoted_from_needs_info["action"])
        self.assertIn("状态: 待讨论", promoted_from_needs_info["remove_labels"])
        self.assertIn("状态: 可认领", promoted_from_needs_info["add_labels"])

        promoted_from_pii = evaluate_bug_issue(
            title="[Bug]: 脱敏完毕",
            body=make_bug_body(logs="使用脱敏样例 Cookie: CASTGC=test-tgt"),
            labels=["bug", "状态: 阻塞"],
            existing_comments=[f"{PII_BLOCKED_MARKER}\n包含敏感信息"],
            issue_number=44,
            reporter_login="student_b",
            recheck_bot_held=True,
        )
        self.assertEqual("promote", promoted_from_pii["action"])
        self.assertIn("状态: 阻塞", promoted_from_pii["remove_labels"])
        self.assertIn("状态: 可认领", promoted_from_pii["add_labels"])

        still_pii = evaluate_bug_issue(
            title="[Bug]: 仍有敏感词",
            body=make_bug_body(logs="手机号：" + "139" + "87654321"),
            labels=["bug", "状态: 阻塞"],
            existing_comments=[f"{PII_BLOCKED_MARKER}\n包含敏感信息"],
            issue_number=45,
            recheck_bot_held=True,
        )
        self.assertEqual("pii_blocked", still_pii["action"])
        self.assertTrue(still_pii["update_existing"])
        self.assertEqual(PII_BLOCKED_MARKER, still_pii["marker"])

        manual_blocked_skipped = evaluate_bug_issue(
            title="[Bug]: 人工阻塞",
            body=make_bug_body(),
            labels=["bug", "状态: 阻塞"],
            existing_comments=["维护者人工说明：依赖上游设计未定"],
            issue_number=46,
            recheck_bot_held=True,
        )
        self.assertEqual("skip", manual_blocked_skipped["action"])

        wontfix_skipped = evaluate_bug_issue(
            title="[Bug]: 不修复",
            body=make_bug_body(),
            labels=["bug", "wontfix"],
            existing_comments=[],
            issue_number=47,
            recheck_bot_held=True,
        )
        self.assertEqual("skip", wontfix_skipped["action"])


class CommunityDataBugParsingTests(unittest.TestCase):
    def test_promoted_bug_renders_clean_task_and_isolates_roadmap_stages(self) -> None:
        planned_issue = {
            "number": 2,
            "title": "[任务]: 常规计划任务",
            "html_url": "https://github.com/kajimi16/OH-MY-HITA/issues/2",
            "state": "closed",
            "labels": [{"name": "状态: 可认领"}],
            "assignees": [],
            "body": "### 目标模块\nAndroid\n\n### 任务背景与目标\n目标说明",
            "comments": 0,
            "created_at": "2026-12-01T00:00:00Z",
            "updated_at": "2026-12-01T00:00:00Z",
        }
        bug_issue = {
            "number": 40,
            "title": "[Bug]: 桌面端课表导出异常",
            "html_url": "https://github.com/kajimi16/OH-MY-HITA/issues/40",
            "state": "open",
            "labels": [{"name": "bug"}, {"name": "状态: 可认领"}, {"name": "模块: 桌面端"}, {"name": "类型: 修复"}],
            "assignees": [],
            "body": make_bug_body(
                platform="桌面端（Linux / Windows / macOS）",
                area="桌面端（Compose Desktop 课表 / 插件）",
            ),
            "comments": 1,
            "created_at": "2026-12-02T00:00:00Z",
            "updated_at": "2026-12-02T00:00:00Z",
        }
        pii_blocked_bug = {
            "number": 41,
            "title": "[Bug]: 含敏感日志的 Bug",
            "html_url": "https://github.com/kajimi16/OH-MY-HITA/issues/41",
            "state": "open",
            "labels": [{"name": "bug"}, {"name": "状态: 阻塞"}],
            "assignees": [],
            "body": make_bug_body(logs="不应该出现在 community-data.json"),
            "comments": 1,
            "created_at": "2026-12-02T00:00:00Z",
            "updated_at": "2026-12-02T00:00:00Z",
        }
        not_planned_closed = {
            "number": 42,
            "title": "[Bug]: 重复提交关闭",
            "html_url": "https://github.com/kajimi16/OH-MY-HITA/issues/42",
            "state": "closed",
            "state_reason": "not_planned",
            "labels": [{"name": "bug"}, {"name": "duplicate"}],
            "assignees": [],
            "body": make_bug_body(),
            "comments": 0,
            "created_at": "2026-12-02T00:00:00Z",
            "updated_at": "2026-12-02T00:00:00Z",
        }

        t_planned = issue_to_task(planned_issue)
        t_bug = issue_to_task(bug_issue)
        self.assertIsNotNone(t_planned)
        self.assertIsNotNone(t_bug)
        self.assertIsNone(issue_to_task(pii_blocked_bug))
        self.assertIsNone(issue_to_task(not_planned_closed))

        assert t_bug is not None
        self.assertEqual("bug", t_bug["kind"])
        self.assertEqual("桌面端课表导出异常", t_bug["title"])
        self.assertIn("【复现步骤】", t_bug["goal"])
        self.assertIn(":desktop-app:test", t_bug["verifyCmd"])
        self.assertGreaterEqual(len(t_bug["checklist"]), 3)

        stages = compute_stages([t_planned, t_bug])
        stage_1 = next(s for s in stages if s["id"] == "stage-1")
        self.assertEqual(1, stage_1["total"])
        self.assertEqual(1, stage_1["done"])

    def test_merge_contributors_adds_recent_pr_authors_and_excludes_bots(self) -> None:
        raw_contribs = [
            {
                "login": "kajimi16",
                "type": "User",
                "avatar_url": "https://avatars.githubusercontent.com/u/1",
                "html_url": "https://github.com/kajimi16",
                "contributions": 42,
            },
            {
                "login": "github-actions[bot]",
                "type": "Bot",
                "contributions": 5,
            },
        ]
        closed_prs = [
            {"merged_at": "2026-12-03T03:27:00Z", "user": {"login": "xr233", "type": "User", "avatar_url": "https://a/2", "html_url": "https://github.com/xr233"}},
            {"merged_at": "2026-12-03T02:00:00Z", "user": {"login": "kajimi16", "type": "User", "avatar_url": "https://a/1", "html_url": "https://github.com/kajimi16"}},
            {"merged_at": None, "user": {"login": "abandoned", "type": "User"}},
            {"merged_at": "2026-12-03T01:00:00Z", "user": {"login": "dependabot[bot]", "type": "Bot"}},
        ]
        merged = merge_contributors(raw_contribs, closed_prs)
        logins = [c["login"] for c in merged]
        self.assertEqual(["kajimi16", "xr233"], logins)
        self.assertEqual(1, merged[0]["mergedPrs"])
        self.assertEqual(1, merged[1]["mergedPrs"])
        self.assertEqual("https://a/2", merged[1]["avatarUrl"])


if __name__ == "__main__":
    unittest.main()
