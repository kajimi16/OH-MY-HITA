"""Regression coverage for the portal catalog and contributor achievements."""

import tempfile
import unittest
from pathlib import Path
from scripts.generate_community_data import (
    DEFAULT_DESKTOP_API_VERSION,
    REPO,
    build_market_catalog,
    detect_desktop_api_version,
    merge_contributors,
    normalize_registry_snapshot,
    resolve_trust_tier,
)


class PortalCatalogTest(unittest.TestCase):
    def test_market_keeps_android_and_presets_and_names_desktop_sample(self):
        catalog = build_market_catalog()
        self.assertGreater(catalog["summary"]["t1Count"], 0)
        self.assertGreater(catalog["summary"]["t2Count"], 0)
        self.assertGreater(catalog["summary"]["presetCount"], 0)
        self.assertEqual(catalog["summary"]["desktopApiVersion"], 3)
        self.assertIn("sample", [item["source"] for item in catalog["extraPlugins"]])
        self.assertTrue(all(item["platform"] == "android" for item in catalog["t2Plugins"]))
        self.assertTrue(all(item["trustTier"] == "official" for item in catalog["t1Plugins"]))
        self.assertEqual(
            sum(catalog["summary"]["trustCounts"].values()),
            catalog["summary"]["total"],
        )

    def test_detect_desktop_api_version_reads_kotlin_source_and_falls_back(self):
        self.assertEqual(detect_desktop_api_version(), 3)
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self.assertEqual(detect_desktop_api_version(root), DEFAULT_DESKTOP_API_VERSION)
            kt = root / "desktop-api/src/main/kotlin/com/stupidtree/hita/desktop/api/DesktopPlugin.kt"
            kt.parent.mkdir(parents=True, exist_ok=True)
            kt.write_text("const val DESKTOP_API_VERSION = 7\n", encoding="utf-8")
            self.assertEqual(detect_desktop_api_version(root), 7)

    def test_desktop_plugins_and_trust_tiers_and_presets_normalization(self):
        index = {
            "plugins": [
                {
                    "id": "com.stupidtree.hitax.eas",
                    "name": "教务核心",
                    "version": "0.3.6",
                    "type": "dex",
                    "trustTier": "official",
                    "repo": "https://github.com/oh-my-hita/official-plugins",
                    "sha256": "SHA256:ABCDEF0123456789",
                    "url": "https://github.com/oh-my-hita/official-plugins/releases/download/v0.3.6/eas.dex",
                },
                {
                    "id": "edu.hitwh.hita.eas",
                    "name": "威海教务核心",
                    "version": "0.2.0",
                    "type": "dex",
                    "trust": "Verified",
                    "repo": "https://github.com/hitwh-community/hita-eas-wh",
                },
            ],
            "desktopPlugins": [
                {
                    "id": "com.stupidtree.hita.desktop.eas.hitsz",
                    "name": "深圳教务",
                    "version": "0.1.0",
                    "type": "jar",
                    "apiVersion": 2,
                    "requiresApi": 2,
                    "minHostVersion": "0.13.0",
                    "trustTier": "official",
                    "size": 171494,
                    "sha256": "38f65f9a243bcce6d32d6ab147e5f279deffaf712b4daf8c813a151cd0ee9be7",
                    "url": "https://github.com/kajimi16/OH-MY-HITA/releases/download/desktop-plugins-v0.1.0/desktop-eas-hitsz.jar",
                    "provides": ["hita.desktop.eas.hitsz"],
                    "repo": "https://github.com/kajimi16/OH-MY-HITA",
                },
                {
                    "id": "org.community.desktop.pomodoro",
                    "name": "番茄钟",
                    "version": "1.0.0",
                    "requiresApi": 2,
                    "capabilities": ["org.community.pomodoro"],
                    "repo": "https://github.com/someone/pomodoro-plugin",
                    "url": "http://insecure.example.com/pomodoro.jar",
                },
                {
                    "id": "com.stupidtree.hita.desktop.sample",
                    "name": "Sample Desktop Plugin",
                    "version": "2.0.0",
                    "requiresApi": 2,
                    "catalogSample": True,
                    "repo": "https://github.com/kajimi16/OH-MY-HITA/tree/master/sample-desktop-plugin",
                },
            ],
            "presets": [
                {"id": "oh-my-hita-next", "name": "OH-MY-HITA Next", "version": "0.1.0"},
            ],
        }
        catalog = normalize_registry_snapshot(index)
        summary = catalog["summary"]
        self.assertEqual(summary["total"], 5)
        self.assertEqual(summary["androidCount"], 2)
        self.assertEqual(summary["desktopCount"], 3)
        self.assertEqual(summary["desktopRegistryCount"], 2)
        self.assertEqual(summary["desktopSampleCount"], 1)
        self.assertEqual(summary["desktopApiVersion"], 3)
        self.assertEqual(
            normalize_registry_snapshot(index, desktop_api_version=2)["summary"]["desktopApiVersion"],
            2,
        )
        self.assertEqual(summary["presetCount"], 1)
        self.assertIn("oh-my-hita-next", summary["presetNames"])
        self.assertEqual(summary["trustCounts"], {"official": 3, "verified": 1, "community": 1})

        desktop_by_id = {p["id"]: p for p in catalog["desktopPlugins"]}
        hitsz = desktop_by_id["com.stupidtree.hita.desktop.eas.hitsz"]
        self.assertEqual(hitsz["platform"], "desktop")
        self.assertEqual(hitsz["channel"], "jar")
        self.assertEqual(hitsz["trustTier"], "official")
        self.assertEqual(hitsz["source"], "registry")
        self.assertEqual(hitsz["requiresApi"], 2)
        self.assertEqual(hitsz["minHostVersion"], "0.13.0")
        self.assertEqual(hitsz["capabilities"], ["hita.desktop.eas.hitsz"])
        self.assertEqual(
            hitsz["sha256"],
            "38f65f9a243bcce6d32d6ab147e5f279deffaf712b4daf8c813a151cd0ee9be7",
        )
        self.assertTrue(hitsz["downloadUrl"].startswith("https://"))

        pomodoro = desktop_by_id["org.community.desktop.pomodoro"]
        self.assertEqual(pomodoro["trustTier"], "community")
        self.assertEqual(pomodoro["channel"], "jar")
        self.assertEqual(pomodoro["downloadUrl"], "")
        self.assertEqual(pomodoro["provides"], ["org.community.pomodoro"])

        sample = desktop_by_id["com.stupidtree.hita.desktop.sample"]
        self.assertEqual(sample["source"], "sample")
        self.assertEqual(sample["trustTier"], "official")

        t1_by_id = {p["id"]: p for p in catalog["t1Plugins"]}
        self.assertEqual(t1_by_id["com.stupidtree.hitax.eas"]["sha256"], "abcdef0123456789")
        self.assertEqual(t1_by_id["edu.hitwh.hita.eas"]["trustTier"], "verified")

    def test_trust_tier_legacy_fallback_rules(self):
        self.assertEqual(resolve_trust_tier({"trustTier": "verified"}, ""), "verified")
        self.assertEqual(resolve_trust_tier({"trust": "COMMUNITY"}, "https://github.com/oh-my-hita/ui-ai"), "community")
        self.assertEqual(resolve_trust_tier({}, "https://github.com/oh-my-hita/official-plugins"), "official")
        self.assertEqual(resolve_trust_tier({}, "https://github.com/kajimi16/OH-MY-HITA"), "official")
        self.assertEqual(resolve_trust_tier({}, "https://github.com/third-party/my-plugin"), "community")
        self.assertEqual(resolve_trust_tier({"trustTier": "unknown"}, ""), "community")
        self.assertEqual(resolve_trust_tier({"catalogSample": True}, ""), "official")

    def test_v2_versions_artifact_and_standalone_platform_types(self):
        index = {
            "plugins": [
                {"id": "org.example.app", "type": "apk", "versions": [
                    {"version": "2", "yanked": True},
                    {"version": "1", "artifact": {"size": 9216}, "capabilities": ["demo.service"]},
                ]},
                {"id": "org.example.portable", "type": "jar"},
            ],
            "desktopPlugins": [
                {"id": "org.example.portable", "type": "jar", "catalogSample": True, "repo": "javascript:void(0)"},
            ],
        }
        catalog = normalize_registry_snapshot(index)
        self.assertEqual(catalog["summary"]["total"], 2)
        self.assertEqual(catalog["summary"]["t3Count"], 1)
        apk, jar = catalog["extraPlugins"]
        self.assertEqual((apk["version"], apk["size"], apk["provides"]), ("1", 9216, ["demo.service"]))
        self.assertEqual((jar["tier"], jar["platform"], jar["source"], jar["repo"]),
                         (None, "desktop", "registry", ""))
        self.assertEqual((jar["channel"], jar["trustTier"]), ("jar", "community"))

    def test_tracks_require_merged_pr_and_explicit_cross_repo_links(self):
        profile = {"login": "example", "type": "User"}
        prs = [
            {"user": profile, "merged_at": "now", "body": "Closes #7"},
            {"user": profile, "merged_at": "now", "body": "Fixes Other/Repo#7"},
            {"user": profile, "merged_at": None, "body": "Closes #8"},
            {"user": {"login": "bot", "type": "Bot"}, "merged_at": "now", "body": "Closes #7"},
        ]
        tasks = [
            {"repo": REPO, "number": 7, "track": "android"},
            {"repo": "other/repo", "number": 7, "track": "desktop"},
            {"repo": REPO, "number": 8, "track": "tooling"},
        ]
        person, = merge_contributors([], prs, tasks)
        self.assertEqual(person["mergedPrs"], 2)
        self.assertEqual(person["tracks"], ["android", "desktop"])
        self.assertEqual(person["badges"], ["first-merge", "cross-platform"])

    def test_core_badge_depends_on_merged_count_not_commits(self):
        profile = {"login": "example", "type": "User", "contributions": 900}
        self.assertEqual(merge_contributors([profile], [])[0]["badges"], [])
        prs = [{"user": profile, "merged_at": "now"} for _ in range(5)]
        self.assertEqual(merge_contributors([profile], prs)[0]["badges"], ["first-merge", "core-builder"])


if __name__ == "__main__":
    unittest.main()
