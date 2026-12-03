"""Regression checks for the CI-only market compatibility allowance."""

import contextlib
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

import check_market_ci  # noqa: E402


class MarketCiTest(unittest.TestCase):
    @staticmethod
    def plugin(plugin_id, capabilities, **extra):
        return dict(id=plugin_id, version="1.0.0", schema=2, provides=capabilities, **extra)

    def run_gate(self, plugins):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "market").mkdir()
            (root / "market/index.json").write_text(
                json.dumps({"plugins": plugins}), encoding="utf-8"
            )
            output = io.StringIO()
            with patch.object(check_market_ci, "ROOT", root), contextlib.redirect_stdout(output):
                code = check_market_ci.main()
            return code, output.getvalue()

    def test_shipped_capability_is_reported_without_failing(self):
        code, output = self.run_gate([
            self.plugin("com.stupidtree.hitax.eas", ["hita.core.courseCatalog"]),
        ])
        self.assertEqual(0, code, output)
        self.assertIn("WARN (existing market capability)", output)

    def test_new_capability_or_second_use_still_fails(self):
        for plugin_id, capabilities in [
            ("com.stupidtree.hitax.eas", ["hita.core.NewCapability"]),
            ("com.example.other", ["hita.core.courseCatalog"]),
            ("com.stupidtree.hitax.eas", ["hita.core.courseCatalog"] * 2),
        ]:
            with self.subTest(plugin_id=plugin_id, capabilities=capabilities):
                code, output = self.run_gate([self.plugin(plugin_id, capabilities)])
                self.assertEqual(1, code, output)
                self.assertIn("ERROR [INVALID_MANIFEST]", output)

    def test_unrelated_error_is_not_suppressed(self):
        code, output = self.run_gate([
            self.plugin("com.stupidtree.hitax.eas", ["hita.core.courseCatalog"], sha256="bad"),
        ])
        self.assertEqual(1, code, output)
        self.assertIn("WARN (existing market capability)", output)
        self.assertIn("ERROR [INVALID_MANIFEST]", output)
