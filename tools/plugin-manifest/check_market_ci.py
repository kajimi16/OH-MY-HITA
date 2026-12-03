"""Gate market/index.json without renaming shipped, case-sensitive capabilities."""

import json
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
VALIDATE = Path(__file__).with_name("validate.py")

# These three names shipped before the lowercase validator was wired into CI.
# Allow one existing provides diagnostic per exact entry; dependencies, other
# fields, newly added entries and duplicated diagnostics are still rejected.
EXISTING = {
    ("plugins", "com.stupidtree.hitax.eas", "hita.core.courseCatalog"),
    ("uiPlugins", "com.kajimi.hita.ui.mudpig", "hita.ui.mainTab"),
    ("uiPlugins", "com.stupidtree.hita.ui.resource", "hita.ui.resourceSearch"),
}
PROVIDES_PATH = re.compile(r"(plugins|uiPlugins)\[\d+\] \(([^)]+)\)\.provides\[\d+\]")
CAPABILITY_MESSAGE = re.compile(r"capability '([^']+)' 不符合命名格式 .+")


def main():
    run = subprocess.run(
        [sys.executable, "-B", str(VALIDATE), "--json", "market/index.json"],
        cwd=ROOT,
        capture_output=True,
        encoding="utf-8",
        check=False,
    )
    if run.returncode not in (0, 1) or not run.stdout:
        print(run.stderr or run.stdout or "market/index.json: validator produced no result", file=sys.stderr)
        return 1

    allowed = set(EXISTING)
    failed = False
    for result in json.loads(run.stdout)["files"]:
        for issue in result["issues"]:
            level = issue["level"]
            path = PROVIDES_PATH.fullmatch(issue["path"])
            name = CAPABILITY_MESSAGE.fullmatch(issue["message"])
            if level == "ERROR" and issue["code"] == "INVALID_MANIFEST" and path and name:
                entry = (*path.groups(), name[1])
                if entry in allowed:
                    allowed.remove(entry)
                    level = "WARN (existing market capability)"
            print(f"{level} [{issue['code']}] {result['file']}:{issue['path']}: {issue['message']}")
            failed |= level == "ERROR"
    if not failed:
        print("OK market/index.json")
    return int(failed)


if __name__ == "__main__":
    sys.exit(main())
