import runpy
import unittest
from pathlib import Path

policy = runpy.run_path(str(Path(__file__).with_name("hitsz-eas-webkitgtk")))
allowed = policy["allowed_url"]
academic = policy["academic_url"]
DIRECT = policy["DIRECT"]
PROXY = policy["PROXY"]


class UrlPolicyTests(unittest.TestCase):
    def test_only_exact_https_login_origins(self):
        for host in [DIRECT, policy["CAS"], policy["ATRUST"]]:
            self.assertTrue(allowed(f"https://{host}/", DIRECT))
        for origin in [
            f"http://{DIRECT}", f"https://{DIRECT}:8443", f"https://{DIRECT}.example.org",
            f"https://{DIRECT}@example.org", f"https://person@{DIRECT}", f"https://{PROXY}",
            f"https://{DIRECT}\\@example.org", f"https://{DIRECT}.", "file:///tmp/test",
            f"https://{DIRECT}:oops", "https://[invalid", f"https://{DIRECT}\n.fake",
        ]:
            with self.subTest(origin=origin):
                self.assertFalse(allowed(origin, DIRECT))

    def test_only_completed_academic_pages_can_trigger_handoff(self):
        self.assertTrue(academic(f"https://{DIRECT}/student_index", DIRECT))
        self.assertTrue(academic(f"https://{PROXY}/authentication/main?view=1", PROXY))
        for path in ["/student_index_fake", "/student_index/login", "/casLogin", "/portal", "/"]:
            self.assertFalse(academic(f"https://{DIRECT}{path}", DIRECT))
        self.assertFalse(academic(f"https://{policy['CAS']}/student_index", DIRECT))


if __name__ == "__main__":
    unittest.main()
