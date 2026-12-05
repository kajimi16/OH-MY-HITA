"""Local macOS WebKit handoff regression, using only loopback and mock session values."""
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory
from threading import Event, Thread


class Fixture(BaseHTTPRequestHandler):
    candidate_headers = []
    redirected = Event()
    wrong_destination = Event()

    def do_GET(self):
        if self.path == "/start":
            self.send_response(302)
            self.send_header("Location", "/student_index")
            for value in self.candidate_headers:
                self.send_header("Set-Cookie", value)
            self.end_headers()
        elif self.path == "/redirection-test":
            self.send_response(302)
            self.send_header("Location", f"http://localhost:{self.server.server_port}/wrong-origin")
            self.end_headers()
            self.redirected.set()
        elif self.path == "/wrong-origin":
            self.wrong_destination.set()
            self.send_error(400)
        elif self.path == "/student_index":
            body = b"<!doctype html><title>Mock Academic Portal</title><h1>Mock Academic Portal</h1>"
            self.send_response(200)
            self.send_header("Content-Type", "text/html")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
        else:
            self.send_error(404)

    def log_message(self, *_):
        pass


def main():
    source = Path(__file__).with_name("EmbeddedEasLogin.m")
    server = ThreadingHTTPServer(("127.0.0.1", 0), Fixture)
    Thread(target=server.serve_forever, daemon=True).start()
    try:
        with TemporaryDirectory() as tmp:
            executable = Path(tmp) / "mock-eas-browser"
            subprocess.run(["xcrun", "clang", "-fobjc-arc", "-framework", "AppKit", "-framework", "WebKit",
                            "-DHITA_EAS_FIXTURE", str(source),
                            "-o", str(executable)], check=True)
            url = f"http://127.0.0.1:{server.server_port}/start"
            for mode, required in (("DIRECT", {"JSESSIONID", "route"}), ("PROXY", {"SESSION"})):
                Fixture.candidate_headers = [f"{name}=fixture-only; Path=/; HttpOnly" for name in sorted(required)]
                Fixture.candidate_headers.append("unrelated=fixture-only; Path=/")
                result = subprocess.run([str(executable), mode, url], check=True,
                                        capture_output=True, timeout=30)
                actual = json.loads(result.stdout)
                assert set(actual) == required and all(value == "fixture-only" for value in actual.values())
                print(f"{mode}: verified isolated WebKit login and allowlisted mock handoff.")

            bad = f"http://127.0.0.1:{server.server_port}/redirection-test"
            p = subprocess.Popen([str(executable), "DIRECT", bad], stdout=subprocess.PIPE)
            try:
                assert Fixture.redirected.wait(15), "WebKit never reached the mock redirect"
                assert not Fixture.wrong_destination.wait(2), "unapproved host received a request"
                assert p.poll() is None, "WebKit unexpectedly completed handoff"
                print("Redirect: unapproved origin was not reached.")
            finally:
                p.terminate()
                p.communicate(timeout=10)
    finally:
        server.shutdown()
        server.server_close()


if __name__ == "__main__":
    main()
