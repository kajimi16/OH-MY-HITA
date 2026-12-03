import sys
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import generate_community_data as portal


class RoadmapTest(unittest.TestCase):
    def test_priorities_and_history(self):
        for number, labels, title, expected in [
            (4, ["类型: 插件"], "新增插件依赖图", "android"),
            (7, ["模块: 文档", "模块: 桌面端"], "桌面 JAR 教程", "desktop"),
            (14, ["模块: 工程CI"], "official-plugins 脚手架", "ecosystem"),
            (15, ["模块: 插件"], "清理 runtimeOnly", "tooling"),
            (16, ["类型: 插件"], "本部教务适配", "ecosystem"),
            (39, ["模块: 工程CI", "模块: 桌面端"], "桌面端 macOS", "desktop"),
            (44, ["模块: 桌面端"], "桌面端在线插件市场", "ecosystem"),
            (45, ["模块: 工程CI"], "清单校验", "ecosystem"),
            (50, ["模块: 插件"], "Android AI 助手增强", "android"),
            (52, ["模块: 工程CI"], "Room KSP 迁移", "tooling"),
            (53, ["模块: 工程CI", "模块: 文档"], "社区门户：桌面端下载", "portal"),
            (59, ["模块: 文档"], "社区协作说明", "portal"),
        ]:
            with self.subTest(number=number):
                self.assertEqual(portal.classify_track(labels, "", title, number=number)["key"], expected)
        self.assertEqual(portal.classify_track([], "", "新入口", repo="oh-my-hita/official-plugins")["key"], "ecosystem")

    def test_empty_stages_have_real_zero_denominators(self):
        stages = portal.compute_stages([])
        self.assertEqual([(s["done"], s["total"], s["status"]) for s in stages], [(0, 0, "暂无任务")] * 3)
        self.assertEqual(len(stages[-1]["tracks"]), 5)

    def test_additions_and_bugs_cannot_distort_historical_stages(self):
        def task(number, status, **kw):
            return {"number": number, "track": "android", "status": status, **kw}

        old = [task(2, "done"), task(5, "claimed"), task(16, "available", track="ecosystem")]
        old_stages = portal.compute_stages(old)
        added = [
            task(53, "done", track="portal"), task(61, "available", track="tooling"),
            task(62, "done", kind="bug"), task(3, "done", repo="oh-my-hita/official-plugins"),
        ]
        stages = portal.compute_stages(old + added)
        self.assertEqual(stages[:2], old_stages[:2])
        self.assertEqual([(s["done"], s["total"]) for s in stages], [(1, 3), (1, 2), (2, 3)])
        self.assertEqual(sum(t["total"] for t in stages[-1]["tracks"]), 3)

    def test_explicit_milestone_updates_release_cohort(self):
        stages = portal.compute_stages([
            {"number": 73, "track": "tooling", "status": "done", "milestone": "v0.12.0 收官"},
            {"number": 4, "track": "android", "status": "available", "milestone": "0.13.0+"},
        ])
        self.assertEqual([(s["done"], s["total"]) for s in stages], [(0, 1), (1, 1), (0, 1)])
        self.assertEqual(stages[1]["status"], "已完成")


class DesktopDownloadTest(unittest.TestCase):
    def test_latest_verified_first_party_preview_and_release(self):
        repo = portal.REPO
        base = f"https://github.com/{repo}"
        rel = {"assets": [
            {"name": "app.apk", "browser_download_url": f"{base}/releases/download/v1/app.apk"},
            {"name": "desktop.deb", "browser_download_url": f"{base}/releases/download/v1/desktop.deb"},
            {"name": "source.zip", "browser_download_url": f"{base}/releases/download/v1/source.zip"},
        ]}
        runs = {"workflow_runs": [
            {"id": 1, "head_branch": "master", "event": "pull_request"},
            {"id": 2, "head_branch": "other", "event": "push"},
            {"id": 3, "head_branch": "master", "event": "push"},
            {"id": 4, "head_branch": "master", "event": "workflow_dispatch"},
        ]}
        def request(path, _):
            if "/runs?" in path:
                return runs
            if "/3/" in path:
                return {"artifacts": [{"id": 10, "name": "desktop-windows-msi", "expired": True}]}
            self.assertIn("/4/", path)
            return {"artifacts": [
                {"id": 11, "name": "desktop-linux-deb", "expired": False},
                {"id": 12, "name": "desktop-windows-msi", "expired": False},
                {"id": 13, "name": "desktop-macos-arm64-dmg", "expired": False},
                {"id": 14, "name": "desktop-smoke-screenshots", "expired": False},
            ]}
        with patch.object(portal, "api_get", side_effect=request):
            result = portal.desktop_downloads(None, rel)
        self.assertEqual([(a["platform"], a["source"]) for a in result["assets"]],
                         [("linux", "release"), ("windows", "ci"), ("macos", "ci")])
        self.assertEqual(result["assets"][1]["url"], f"{base}/actions/runs/4/artifacts/12")

    def test_api_unavailable_preserves_workflow_fallback(self):
        with patch.object(portal, "api_get", side_effect=RuntimeError("unavailable")):
            result = portal.desktop_downloads(None, {})
        self.assertEqual(result["assets"], [])
        self.assertTrue(result["workflowUrl"].endswith("/actions/workflows/desktop-build.yml"))


if __name__ == "__main__":
    unittest.main()
