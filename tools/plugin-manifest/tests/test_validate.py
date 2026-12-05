# -*- coding: utf-8 -*-
"""validate.py 的单元测试：SemVer / VersionRange / 清单校验分支。"""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from validate import (  # noqa: E402
    RangeError,
    SemVer,
    VersionRange,
    validate_manifest,
)


def errors_of(issues):
    return [i for i in issues if i.level == "ERROR"]


def codes(issues):
    return {i.code for i in issues}


class TestDesktopJarManifest(unittest.TestCase):
    def setUp(self):
        self.manifest = dict(schema=2, id="com.example.hita", type="jar", version="0.1.0",
                             requiresApi=2, entryClass="com.example.hita.HelloPlugin")

    def test_desktop_opt_in_does_not_allow_jar_in_android(self):
        self.assertFalse(errors_of(validate_manifest(self.manifest, desktop_jar=True)))
        self.assertTrue(errors_of(validate_manifest(self.manifest)))

    def test_requires_v2_entry_and_api(self):
        self.manifest.update(schema=1, entryClass="../Wrong", requiresApi=0)
        results = errors_of(validate_manifest(self.manifest, desktop_jar=True))
        self.assertEqual({issue.path for issue in results}, {"$.schema", "$.entryClass", "$.requiresApi"})


class TestSemVer(unittest.TestCase):
    def test_missing_segments_pad_zero(self):
        self.assertEqual(SemVer.parse("0.1"), SemVer.parse("0.1.0"))
        self.assertEqual(SemVer.parse("1"), SemVer.parse("1.0.0"))

    def test_prerelease_less_than_release(self):
        self.assertLess(SemVer.parse("1.0.0-beta.2"), SemVer.parse("1.0.0"))

    def test_prerelease_segment_ordering(self):
        # SemVer 2.0 示例顺序：数字段 < 字母段，数字段按数值比较
        chain = ["1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta",
                 "1.0.0-beta", "1.0.0-beta.2", "1.0.0-beta.11",
                 "1.0.0-rc.1", "1.0.0"]
        versions = [SemVer.parse(v) for v in chain]
        for a, b in zip(versions, versions[1:]):
            self.assertLess(a, b, "%s < %s" % (a, b))

    def test_numeric_segment_less_than_alpha(self):
        self.assertLess(SemVer.parse("1.0.0-1"), SemVer.parse("1.0.0-alpha"))

    def test_build_metadata_ignored(self):
        self.assertEqual(SemVer.parse("1.0.0+build.5"), SemVer.parse("1.0.0"))
        self.assertEqual(SemVer.parse("1.0.0-rc.1+b1"), SemVer.parse("1.0.0-rc.1"))

    def test_numeric_compare_not_lexical(self):
        self.assertLess(SemVer.parse("1.9.0"), SemVer.parse("1.10.0"))

    def test_unparseable(self):
        self.assertIsNone(SemVer.try_parse("not-a-version"))
        self.assertIsNone(SemVer.try_parse("1.x"))
        with self.assertRaises(ValueError):
            SemVer.parse("")


class TestVersionRange(unittest.TestCase):
    def contains(self, range_text, version):
        return VersionRange.parse(range_text).contains(SemVer.parse(version))

    def test_any(self):
        rng = VersionRange.parse("*")
        self.assertTrue(rng.contains(SemVer.parse("9.9.9")))
        self.assertTrue(rng.contains(None))  # legacy 只满足 *

    def test_exact(self):
        self.assertTrue(self.contains("1.2.3", "1.2.3"))
        self.assertTrue(self.contains("=1.2.3", "1.2.3"))
        self.assertFalse(self.contains("1.2.3", "1.2.4"))

    def test_comparators(self):
        self.assertTrue(self.contains(">=1.2.3", "1.2.3"))
        self.assertFalse(self.contains(">1.2.3", "1.2.3"))
        self.assertTrue(self.contains("<=1.2.3", "1.2.3"))
        self.assertFalse(self.contains("<1.2.3", "1.2.3"))

    def test_caret_major(self):
        self.assertTrue(self.contains("^1.2.3", "1.9.9"))
        self.assertFalse(self.contains("^1.2.3", "2.0.0"))
        self.assertFalse(self.contains("^1.2.3", "1.2.2"))

    def test_caret_zero_major(self):
        self.assertTrue(self.contains("^0.2.3", "0.2.9"))
        self.assertFalse(self.contains("^0.2.3", "0.3.0"))

    def test_caret_zero_zero(self):
        self.assertTrue(self.contains("^0.0.3", "0.0.3"))
        self.assertFalse(self.contains("^0.0.3", "0.0.4"))

    def test_tilde(self):
        self.assertTrue(self.contains("~1.2.3", "1.2.9"))
        self.assertFalse(self.contains("~1.2.3", "1.3.0"))

    def test_intersection(self):
        self.assertTrue(self.contains(">=1.2 <1.4", "1.3.5"))
        self.assertFalse(self.contains(">=1.2 <1.4", "1.4.0"))
        self.assertFalse(self.contains(">=1.2 <1.4", "1.1.0"))

    def test_union(self):
        self.assertTrue(self.contains(">=1 <2 || >=3", "1.5.0"))
        self.assertFalse(self.contains(">=1 <2 || >=3", "2.5.0"))
        self.assertTrue(self.contains(">=1 <2 || >=3", "3.1.0"))

    def test_invalid_ranges(self):
        for bad in ("1.x", "latest", ">= ", "1.2.3 ||", ""):
            with self.assertRaises(RangeError, msg=bad):
                VersionRange.parse(bad)

    def test_prerelease_selection_rule(self):
        # 默认不选预发布；范围显式带同版本预发布时才可选
        self.assertFalse(VersionRange.parse("*").matches("1.0.0-beta.1"))
        self.assertFalse(VersionRange.parse(">=0.9").matches("1.0.0-beta.1"))
        self.assertTrue(
            VersionRange.parse(">=1.0.0-beta.1 <1.0.0").matches("1.0.0-beta.2"))
        self.assertTrue(VersionRange.parse("*").matches("1.0.0"))


VALID_MANIFEST = {
    "schema": 2,
    "id": "com.example.score",
    "type": "ui",
    "version": "0.1.3",
    "requiresApi": 15,
    "entryClass": "com.example.score.ScoreUiPlugin",
    "provides": ["hita.ui.score"],
    "artifact": {
        "url": "https://example.com/score.apk",
        "sha256": "a" * 64,
        "size": 12345,
    },
    "dependencies": [
        {"capability": "hita.core.eas", "version": "^0.3.0", "reason": "读取成绩"},
    ],
}


class TestValidateManifest(unittest.TestCase):
    def test_valid_manifest_passes(self):
        self.assertEqual(errors_of(validate_manifest(VALID_MANIFEST)), [])

    def test_bad_id(self):
        m = dict(VALID_MANIFEST, id="Bad ID!")
        errs = errors_of(validate_manifest(m))
        self.assertTrue(any(i.path.endswith(".id") for i in errs))

    def test_id_with_dotdot(self):
        m = dict(VALID_MANIFEST, id="com..example")
        self.assertTrue(errors_of(validate_manifest(m)))

    def test_bad_sha256(self):
        m = dict(VALID_MANIFEST)
        m["artifact"] = {"url": "https://example.com/x.apk", "sha256": "xyz"}
        errs = errors_of(validate_manifest(m))
        self.assertTrue(any("sha256" in i.path for i in errs))

    def test_downloadable_requires_sha256(self):
        m = {"id": "com.example.x", "version": "1.0.0",
             "url": "https://example.com/x.dex"}
        self.assertTrue(errors_of(validate_manifest(m)))

    def test_dependency_both_id_and_capability(self):
        m = dict(VALID_MANIFEST)
        m["dependencies"] = [{"id": "com.example.a", "capability": "hita.core.eas"}]
        errs = errors_of(validate_manifest(m))
        self.assertIn("INVALID_MANIFEST", codes(errs))

    def test_dependency_neither_id_nor_capability(self):
        m = dict(VALID_MANIFEST)
        m["dependencies"] = [{"version": "^1.0.0"}]
        self.assertIn("INVALID_MANIFEST", codes(errors_of(validate_manifest(m))))

    def test_self_dependency_is_cycle(self):
        m = dict(VALID_MANIFEST)
        m["dependencies"] = [{"id": "com.example.score"}]
        self.assertIn("CYCLE", codes(errors_of(validate_manifest(m))))

    def test_provides_host_capability_rejected(self):
        m = dict(VALID_MANIFEST, provides=["hita.host.theme"])
        errs = errors_of(validate_manifest(m))
        self.assertTrue(any("hita.host" in i.message for i in errs))

    def test_bad_capability_format(self):
        m = dict(VALID_MANIFEST, provides=["HITA.Core.Eas"])
        self.assertTrue(errors_of(validate_manifest(m)))

    def test_min_greater_than_max_host_api(self):
        m = dict(VALID_MANIFEST, minHostApi=16, maxHostApi=15)
        self.assertTrue(errors_of(validate_manifest(m)))

    def test_negative_api_field(self):
        m = dict(VALID_MANIFEST, requiresApi=-1)
        self.assertTrue(errors_of(validate_manifest(m)))

    def test_illegal_range(self):
        m = dict(VALID_MANIFEST)
        m["dependencies"] = [{"id": "com.example.a", "version": "1.x"}]
        self.assertIn("INVALID_MANIFEST", codes(errors_of(validate_manifest(m))))

    def test_conflicting_duplicate_selector(self):
        m = dict(VALID_MANIFEST)
        m["dependencies"] = [
            {"id": "com.example.a", "version": "^1.0.0"},
            {"id": "com.example.a", "version": "^2.0.0"},
        ]
        self.assertIn("INVALID_MANIFEST", codes(errors_of(validate_manifest(m))))

    def test_conflicts_cannot_target_host(self):
        m = dict(VALID_MANIFEST, conflicts=[{"capability": "hita.host.theme"}])
        self.assertTrue(errors_of(validate_manifest(m)))

    def test_v2_unparseable_version_is_error_legacy_is_warn(self):
        m2 = dict(VALID_MANIFEST, version="notsemver")
        self.assertTrue(errors_of(validate_manifest(m2)))
        legacy = {"id": "com.example.old", "version": "notsemver"}
        issues = validate_manifest(legacy)
        self.assertEqual(errors_of(issues), [])
        self.assertTrue(any(i.level == "WARN" for i in issues))

    def test_apk_dependency_rejected_with_index(self):
        m = dict(VALID_MANIFEST)
        m["dependencies"] = [{"id": "com.example.app"}]
        index = {"com.example.app": {"id": "com.example.app", "type": "apk"}}
        errs = errors_of(validate_manifest(m, index_by_id=index))
        self.assertIn("UNSUPPORTED_TYPE", codes(errs))
        # 无索引时跳过该检查
        self.assertNotIn("UNSUPPORTED_TYPE", codes(errors_of(validate_manifest(m))))


if __name__ == "__main__":
    unittest.main()
