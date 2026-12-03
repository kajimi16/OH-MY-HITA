"""Regression coverage for the portal catalog and contributor achievements."""

import unittest
from scripts.generate_community_data import (
    REPO,
    build_market_catalog,
    merge_contributors,
    normalize_registry_snapshot,
)


class PortalCatalogTest(unittest.TestCase):
    def test_market_keeps_android_and_presets_and_names_desktop_sample(self):
        catalog = build_market_catalog()
        self.assertGreater(catalog["summary"]["t1Count"], 0)
        self.assertGreater(catalog["summary"]["t2Count"], 0)
        self.assertGreater(catalog["summary"]["presetCount"], 0)
        self.assertIn("sample", [item["source"] for item in catalog["extraPlugins"]])
        self.assertTrue(all(item["platform"] == "android" for item in catalog["t2Plugins"]))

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
