#!/usr/bin/env python3
"""Check the actual createDistributable runtime, not the Gradle JVM."""

import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZipFile


CAMPUS_ID = "com.stupidtree.hita.desktop.campus"
REQUIRED_MODULES = {
    "java.sql", "jdk.unsupported", "java.net.http", "jdk.crypto.ec", "jdk.charsets",
}


def packaged_paths(app_dir):
    name = "ohmyhita-desktop"
    if sys.platform == "darwin":
        contents = app_dir / f"{name}.app" / "Contents"
        return contents / "MacOS" / name, contents / "runtime" / "Contents" / "Home" / "release"
    root = app_dir / name
    if sys.platform == "win32":
        return root / f"{name}.exe", root / "runtime" / "release"
    return root / "bin" / name, root / "lib" / "runtime" / "release"


def require_modules(release):
    modules = next(
        (line.partition("=")[2].strip('"').split()
         for line in release.read_text(encoding="utf-8").splitlines()
         if line.startswith("MODULES=")),
        (),
    )
    required = REQUIRED_MODULES | ({"jdk.crypto.mscapi"} if sys.platform == "win32" else set())
    missing = required.difference(modules)
    if missing:
        raise RuntimeError(f"Packaged runtime misses: {', '.join(sorted(missing))}")
    print(f"Packaged runtime modules verified: {', '.join(sorted(required))}", flush=True)


def smoke_batch(launcher, jars):
    plugin_ids = []
    for jar in jars:
        with ZipFile(jar) as archive:
            manifest = json.loads(archive.read("META-INF/plugin.json"))
        plugin_id = manifest["id"]
        if jar.name == "desktop-campus.jar" and (
            plugin_id != CAMPUS_ID or manifest.get("provides") != ["hita.desktop.campus"]
        ):
            raise RuntimeError(f"{jar.name}: missing canonical campus provides declaration")
        plugin_ids.append(plugin_id)

    # The desktop host honors XDG_DATA_HOME on all three platforms.
    with tempfile.TemporaryDirectory(prefix="hita-packaged-smoke-") as home:
        env = {**os.environ, "XDG_DATA_HOME": home, "SKIKO_RENDER_API": "SOFTWARE"}
        env.pop("JAVA_TOOL_OPTIONS", None)
        env.pop("JDK_JAVA_OPTIONS", None)
        env.pop("_JAVA_OPTIONS", None)
        data = Path(home) / "oh-my-hita"
        log_path = data / "logs" / "desktop.log"
        args = [str(launcher), "--smoke", "--verify-jars", *(str(jar) for jar in jars)]
        result = subprocess.run(args, env=env, capture_output=True, timeout=180)
        stdout = result.stdout.decode("utf-8", errors="replace")
        stderr = result.stderr.decode("utf-8", errors="replace")
        log = log_path.read_text(encoding="utf-8") if log_path.is_file() else ""
        record_file = data / "plugins" / "installed.json"
        if (
            result.returncode != 0
            or "SMOKE_FAIL" in stdout
            or "SMOKE_OK" not in stdout
            or not record_file.is_file()
            or json.loads(record_file.read_text(encoding="utf-8")) != []
        ):
            raise RuntimeError(
                f"packaged batch smoke failed (exit={result.returncode})\n"
                f"{stdout}\n{stderr}\n{log}"
            )
        for plugin_id in plugin_ids:
            installed = f"desktop plugin installed: {plugin_id}"
            uninstalled = f"desktop plugin uninstalled: {plugin_id}"
            pos_in = log.find(installed)
            pos_out = log.find(uninstalled, max(0, pos_in))
            if pos_in < 0 or pos_out < pos_in:
                raise RuntimeError(
                    f"{plugin_id}: missing install/uninstall log in packaged smoke\n"
                    f"{stdout}\n{stderr}\n{log}"
                )
        if stdout:
            print(stdout, end="", flush=True)
        for plugin_id in plugin_ids:
            print(f"Packaged plugin install and uninstall verified: {plugin_id}", flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("app_dir", type=Path)
    parser.add_argument("jars", nargs="+", type=Path)
    args = parser.parse_args()
    launcher, release = packaged_paths(args.app_dir.resolve())
    require_modules(release)
    smoke_batch(launcher, [jar.resolve() for jar in args.jars])


if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, KeyError, RuntimeError, subprocess.TimeoutExpired) as error:
        sys.exit(str(error))
