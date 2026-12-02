#!/usr/bin/env python3
"""
单元测试：验证 official-plugins Monorepo 脚手架的清单目录、增量检测、迁移脚本、
v2 清单校验（含 9.4 节 dependencies->requiresApi>=15 门禁）、sha256 计算与 registry 合并。
"""

from __future__ import annotations

import json
import os
import pathlib
import sys
import tempfile
import unittest
import yaml

SCAFFOLD_ROOT = pathlib.Path(__file__).resolve().parents[1]
SCRIPTS_DIR = SCAFFOLD_ROOT / "scripts"
if str(SCRIPTS_DIR) not in sys.path:
    sys.path.insert(0, str(SCRIPTS_DIR))

from detect_changed_plugins import detect_changed_plugins, load_plugins, to_github_matrix  # noqa: E402
from migrate_repos import archive_command, build_v2_manifest_from_catalog, select_plugins, subtree_commands  # noqa: E402
from prepare_release_entry import (  # noqa: E402
    build_registry_entry,
    merge_into_registry_index,
    validate_v2_manifest,
)


class ScaffoldTests(unittest.TestCase):
    def setUp(self) -> None:
        self.manifest_path = SCAFFOLD_ROOT / "catalog" / "plugins-manifest.json"
        self.plugins = load_plugins(str(self.manifest_path))

    def test_catalog_contains_all_28_official_plugins_with_valid_v2_gate(self) -> None:
        dex_plugins = [p for p in self.plugins if p["type"] == "dex"]
        ui_plugins = [p for p in self.plugins if p["type"] == "ui"]
        self.assertEqual(5, len(dex_plugins))
        self.assertEqual(23, len(ui_plugins))
        self.assertEqual(28, len({p["slug"] for p in self.plugins}))
        self.assertEqual(28, len({p["id"] for p in self.plugins}))

        for p in self.plugins:
            v2_doc = build_v2_manifest_from_catalog(p)
            self.assertEqual([], validate_v2_manifest(v2_doc), msg=f"Failed v2 validation for {p['slug']}")

    def test_detect_changed_plugins_incremental_and_shared_rules(self) -> None:
        # 仅改一个 UI 插件
        only_score = detect_changed_plugins(
            ["ui/ui-score/src/main/kotlin/ScoreScreen.kt"],
            self.plugins,
        )
        self.assertEqual(["ui-score"], [p["slug"] for p in only_score])

        # 仅改一个 core dex 插件
        only_eas = detect_changed_plugins(
            ["core/eas-core/src/main/kotlin/EasCorePlugin.kt"],
            self.plugins,
        )
        self.assertEqual(["eas-core"], [p["slug"] for p in only_eas])

        # 改共享 dex gradle -> 只触发 5 个 dex 插件
        shared_dex = detect_changed_plugins(["gradle/official-dex-plugin.gradle"], self.plugins)
        self.assertEqual(5, len(shared_dex))
        self.assertTrue(all(p["type"] == "dex" for p in shared_dex))

        # 改共享 ui gradle -> 只触发 23 个 ui 插件
        shared_ui = detect_changed_plugins(["gradle/official-ui-plugin.gradle"], self.plugins)
        self.assertEqual(23, len(shared_ui))
        self.assertTrue(all(p["type"] == "ui" for p in shared_ui))

        # 改文档 -> 返回空 matrix
        docs_only = detect_changed_plugins(["README.md", "docs/guide.md"], self.plugins)
        self.assertEqual({"include": []}, to_github_matrix(docs_only))

    def test_migrate_commands_and_only_filter(self) -> None:
        catalog = {"plugins": self.plugins}
        selected = select_plugins(catalog, "timetable-core,ui-mudpig")
        self.assertEqual(2, len(selected))
        self.assertEqual(
            [["git", "subtree", "add", "--prefix=core/timetable-core", "https://github.com/oh-my-hita/timetable-core.git", "main"]],
            subtree_commands(selected[0]),
        )
        self.assertEqual(
            ["gh", "repo", "archive", "oh-my-hita/ui-mudpig", "--yes"],
            archive_command(selected[1]),
        )

    def test_validate_v2_manifest_enforces_section_9_4_gate(self) -> None:
        bad_consumer = {
            "schema": 2,
            "id": "com.stupidtree.hita.ui.score",
            "type": "ui",
            "name": "成绩分析",
            "version": "0.1.3",
            "requiresApi": 14,
            "composeVersion": "1.9.4",
            "entryClass": "com.stupidtree.hita.ui.score.ScoreUiPlugin",
            "provides": ["hita.ui.score"],
            "dependencies": [{"capability": "hita.core.eas", "version": "^0.3.0"}],
        }
        errors = validate_v2_manifest(bad_consumer)
        self.assertTrue(any("requiresApi >= 15" in e for e in errors))

        missing_compose = dict(bad_consumer, requiresApi=15)
        del missing_compose["composeVersion"]
        self.assertTrue(any("composeVersion" in e for e in validate_v2_manifest(missing_compose)))

    def test_prepare_release_entry_computes_sha256_and_merges_preserving_history(self) -> None:
        with tempfile.TemporaryDirectory() as td:
            tmp = pathlib.Path(td)
            dex_file = tmp / "eas-core.dex"
            dex_file.write_bytes(b"dex\n035\x00dummy-bytecode")
            apk_file = tmp / "ui-score.apk"
            apk_file.write_bytes(b"PK\x03\x04dummy-apk")

            dex_manifest = build_v2_manifest_from_catalog(next(p for p in self.plugins if p["slug"] == "eas-core"))
            dex_manifest["version"] = "0.4.0"
            dex_entry = build_registry_entry(
                dex_manifest,
                dex_file,
                "https://github.com/oh-my-hita/official-plugins/releases/download/eas-core-v0.4.0/eas-core.dex",
            )
            self.assertEqual(len(dex_entry["sha256"]), 64)
            self.assertEqual(dex_entry["size"], len(b"dex\n035\x00dummy-bytecode"))
            self.assertEqual(15, dex_entry["apiVersion"])
            self.assertEqual(["hita.core.eas"], dex_entry["provides"])

            ui_manifest = build_v2_manifest_from_catalog(next(p for p in self.plugins if p["slug"] == "ui-score"))
            ui_manifest["version"] = "0.2.0"
            ui_entry = build_registry_entry(
                ui_manifest,
                apk_file,
                "https://github.com/oh-my-hita/official-plugins/releases/download/ui-score-v0.2.0/ui-score.apk",
            )
            self.assertEqual("1.9.4", ui_entry["composeVersion"])

            index_data = {
                "plugins": [
                    {
                        "id": "com.stupidtree.hitax.eas",
                        "version": "0.3.5",
                        "versions": [{"version": "0.3.5", "sha256": "oldhash"}],
                    }
                ],
                "uiPlugins": [],
            }
            merged = merge_into_registry_index(index_data, dex_entry)
            merged = merge_into_registry_index(merged, ui_entry)
            eas_after = merged["plugins"][0]
            self.assertEqual("0.4.0", eas_after["version"])
            self.assertEqual(["0.4.0", "0.3.5"], [v["version"] for v in eas_after["versions"]])
            self.assertEqual(["com.stupidtree.hita.ui.score"], [p["id"] for p in merged["uiPlugins"]])

    def test_workflow_templates_are_valid_yaml(self) -> None:
        for rel in ("templates/workflows/ci.yml", "templates/workflows/release-plugins.yml"):
            doc = yaml.safe_load((SCAFFOLD_ROOT / rel).read_text(encoding="utf-8"))
            self.assertIsInstance(doc, dict)
            self.assertIn("jobs", doc)


if __name__ == "__main__":
    unittest.main()
