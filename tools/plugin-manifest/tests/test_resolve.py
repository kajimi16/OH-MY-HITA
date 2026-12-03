# -*- coding: utf-8 -*-
"""resolve.py 的单元测试：内存构造小索引，覆盖拓扑序与各错误码分支。"""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))

from resolve import resolve_index  # noqa: E402


def entry(pid, version="1.0.0", deps=None, provides=None, **kw):
    e = {
        "id": pid,
        "version": version,
        "url": "https://example.com/%s.bin" % pid,
        "sha256": "a" * 64,
    }
    if deps is not None:
        e["dependencies"] = deps
    if provides is not None:
        e["provides"] = provides
    e.update(kw)
    return e


def index(*entries):
    return {"plugins": list(entries), "uiPlugins": []}


def order_ids(result):
    return [n["id"] for n in result["order"]]


def error_codes(result):
    return {e["code"] for e in result["errors"]}


class TestResolve(unittest.TestCase):
    def test_chain_topological_order(self):
        c = entry("com.example.c")
        b = entry("com.example.b", deps=[{"id": "com.example.c"}])
        a = entry("com.example.a", deps=[{"id": "com.example.b"}])
        result = resolve_index(index(a, b, c), "com.example.a")
        self.assertTrue(result["ok"], result["errors"])
        self.assertEqual(order_ids(result),
                         ["com.example.c", "com.example.b", "com.example.a"])
        reasons = {n["id"]: n["reason"] for n in result["order"]}
        self.assertEqual(reasons["com.example.a"], "root")
        self.assertEqual(reasons["com.example.b"], "required")

    def test_capability_dependency_finds_provider(self):
        core = entry("com.example.eas", version="0.3.1",
                     provides=["hita.core.eas"])
        ui = entry("com.example.score",
                   deps=[{"capability": "hita.core.eas", "version": "^0.3.0"}])
        result = resolve_index(index(ui, core), "com.example.score")
        self.assertTrue(result["ok"], result["errors"])
        self.assertEqual(order_ids(result), ["com.example.eas", "com.example.score"])

    def test_capability_version_mismatch(self):
        core = entry("com.example.eas", version="0.2.0",
                     provides=["hita.core.eas"])
        ui = entry("com.example.score",
                   deps=[{"capability": "hita.core.eas", "version": "^0.3.0"}])
        result = resolve_index(index(ui, core), "com.example.score")
        self.assertFalse(result["ok"])
        self.assertIn("NO_SATISFYING_VERSION", error_codes(result))

    def test_missing_id_dependency(self):
        a = entry("com.example.a", deps=[{"id": "com.example.ghost"}])
        result = resolve_index(index(a), "com.example.a")
        self.assertFalse(result["ok"])
        self.assertIn("UNKNOWN_PLUGIN", error_codes(result))

    def test_missing_capability(self):
        a = entry("com.example.a", deps=[{"capability": "hita.core.nope"}])
        result = resolve_index(index(a), "com.example.a")
        self.assertFalse(result["ok"])
        self.assertIn("MISSING_CAPABILITY", error_codes(result))

    def test_unknown_target(self):
        result = resolve_index(index(entry("com.example.a")), "com.example.ghost")
        self.assertFalse(result["ok"])
        self.assertIn("UNKNOWN_PLUGIN", error_codes(result))

    def test_cycle(self):
        a = entry("com.example.a", deps=[{"id": "com.example.b"}])
        b = entry("com.example.b", deps=[{"id": "com.example.a"}])
        result = resolve_index(index(a, b), "com.example.a")
        self.assertFalse(result["ok"])
        self.assertIn("CYCLE", error_codes(result))
        msg = result["errors"][0]["message"]
        self.assertIn("com.example.a", msg)
        self.assertIn("com.example.b", msg)

    def test_conflict_in_final_selection(self):
        b = entry("com.example.b")
        a = entry("com.example.a",
                  deps=[{"id": "com.example.b"}],
                  conflicts=[{"id": "com.example.b"}])
        result = resolve_index(index(a, b), "com.example.a")
        self.assertFalse(result["ok"])
        self.assertIn("CONFLICT", error_codes(result))

    def test_host_api_too_low(self):
        core = entry("com.example.core", requiresApi=16)
        ui = entry("com.example.ui", deps=[{"id": "com.example.core"}])
        result = resolve_index(index(ui, core), "com.example.ui", host_api=15)
        self.assertFalse(result["ok"])
        self.assertIn("HOST_API_TOO_LOW", error_codes(result))
        # 宿主升到 16 后可解析
        ok = resolve_index(index(ui, core), "com.example.ui", host_api=16)
        self.assertTrue(ok["ok"], ok["errors"])

    def test_host_api_too_high(self):
        core = entry("com.example.core", maxHostApi=14)
        ui = entry("com.example.ui", deps=[{"id": "com.example.core"}])
        result = resolve_index(index(ui, core), "com.example.ui", host_api=15)
        self.assertIn("HOST_API_TOO_HIGH", error_codes(result))

    def test_optional_missing_only_warns(self):
        a = entry("com.example.a",
                  deps=[{"id": "com.example.ghost", "optional": True}])
        # 默认不纳入：只警告
        result = resolve_index(index(a), "com.example.a")
        self.assertTrue(result["ok"], result["errors"])
        self.assertTrue(any(w["code"] == "OPTIONAL_SKIPPED"
                            for w in result["warnings"]))
        # 尝试纳入：失败仍只警告，且不产生节点
        result2 = resolve_index(index(a), "com.example.a", install_optional=True)
        self.assertTrue(result2["ok"], result2["errors"])
        self.assertEqual(order_ids(result2), ["com.example.a"])
        self.assertTrue(any(w["code"] == "UNKNOWN_PLUGIN"
                            for w in result2["warnings"]))

    def test_optional_present_is_included_when_requested(self):
        b = entry("com.example.b")
        a = entry("com.example.a",
                  deps=[{"id": "com.example.b", "optional": True}])
        result = resolve_index(index(a, b), "com.example.a", install_optional=True)
        self.assertTrue(result["ok"], result["errors"])
        self.assertEqual(order_ids(result), ["com.example.b", "com.example.a"])
        self.assertEqual(result["order"][0]["reason"], "optional")

    def test_host_capability_satisfied_by_host(self):
        a = entry("com.example.a", deps=[{"capability": "hita.host.theme"}])
        result = resolve_index(index(a), "com.example.a")
        self.assertTrue(result["ok"], result["errors"])
        self.assertEqual(order_ids(result), ["com.example.a"])

    def test_highest_satisfying_version_chosen(self):
        old = entry("com.example.core", version="0.2.0")
        new = entry("com.example.core", version="0.3.5")
        ui = entry("com.example.ui",
                   deps=[{"id": "com.example.core", "version": "^0.3.0"}])
        result = resolve_index(index(ui, old, new), "com.example.ui")
        self.assertTrue(result["ok"], result["errors"])
        core_node = [n for n in result["order"] if n["id"] == "com.example.core"][0]
        self.assertEqual(core_node["version"], "0.3.5")

    def test_versions_array_expanded(self):
        e = entry("com.example.core", version="1.0.0",
                  versions=[{"version": "1.5.0"}, {"version": "2.0.0"}])
        result = resolve_index(index(e), "com.example.core",
                               range_text=">=1.2 <2")
        self.assertTrue(result["ok"], result["errors"])
        self.assertEqual(result["order"][0]["version"], "1.5.0")

    def test_legacy_capabilities_read_as_provides(self):
        # 旧格式条目：只有 capabilities，没有 provides/dependencies
        core = {"id": "com.example.legacy", "version": "0.1",
                "capabilities": ["hita.core.legacy"]}
        ui = entry("com.example.ui",
                   deps=[{"capability": "hita.core.legacy"}])
        idx = {"plugins": [core], "uiPlugins": [ui]}
        result = resolve_index(idx, "com.example.ui")
        self.assertTrue(result["ok"], result["errors"])
        self.assertEqual(order_ids(result),
                         ["com.example.legacy", "com.example.ui"])

    def test_apk_dependency_unsupported(self):
        app = entry("com.example.app", type="apk")
        a = entry("com.example.a", deps=[{"id": "com.example.app"}])
        result = resolve_index(index(a, app), "com.example.a")
        self.assertFalse(result["ok"])
        self.assertIn("UNSUPPORTED_TYPE", error_codes(result))


if __name__ == "__main__":
    unittest.main()
