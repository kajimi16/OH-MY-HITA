#!/usr/bin/env python3
"""Publish the JVM SDK into a temporary Maven repository and verify a standalone plugin."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
GROUP = "io.github.kajimi16.ohmyhita"
MODULES = {"core-api": "1.0.0", "desktop-api": "2.0.0"}
NAMESPACES = {"m": "http://maven.apache.org/POM/4.0.0"}


def run(*args, cwd=ROOT):
    subprocess.run(args, cwd=cwd, check=True)


def check_maven(repository):
    for artifact, version in MODULES.items():
        prefix = repository.joinpath(*GROUP.split("."), artifact, version, f"{artifact}-{version}")
        for suffix in (".jar", "-sources.jar", ".pom"):
            file = prefix.with_name(prefix.name + suffix)
            for algorithm in ("sha256", "md5"):
                expected = file.with_name(file.name + "." + algorithm).read_text().strip().lower()
                if hashlib.new(algorithm, file.read_bytes()).hexdigest() != expected:
                    raise RuntimeError(f"Checksum mismatch: {file.name}.{algorithm}")

        pom = ET.parse(prefix.with_name(prefix.name + ".pom"))
        dependencies = {}
        for dep in pom.findall("m:dependencies/m:dependency", NAMESPACES):
            group, name, dep_version = (
                dep.findtext(f"m:{key}", namespaces=NAMESPACES)
                for key in ("groupId", "artifactId", "version")
            )
            if group.startswith(("android.", "androidx.", "com.android.")):
                raise RuntimeError(f"Android/Compose dependency leaked into the POM: {group}:{name}")
            dependencies[(group, name)] = (dep_version, dep.findtext("m:scope", namespaces=NAMESPACES))

        if artifact == "desktop-api" and dependencies.get((GROUP, "core-api")) != (MODULES["core-api"], "compile"):
            raise RuntimeError("desktop-api must expose the published core-api as a compile dependency")


def main():
    gradlew = str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew"))
    common = ("--console=plain", "--configure-on-demand")
    with tempfile.TemporaryDirectory(prefix="hita-desktop-sdk-") as temp:
        temp = Path(temp)
        repository, independent = temp / "maven", temp / "standalone"
        run(gradlew, *common, ":core-api:publishAllPublicationsToStagingRepository",
            ":desktop-api:publishAllPublicationsToStagingRepository", f"-PdesktopSdkStagingDir={repository}")
        check_maven(repository)

        shutil.copytree(ROOT / "templates" / "desktop-plugin", independent,
                        ignore=shutil.ignore_patterns("build", ".gradle", ".kotlin"))
        # Copy only the Gradle bootstrap, not settings, build logic or source from the host.
        for name in ("gradlew", "gradlew.bat"):
            shutil.copy2(ROOT / name, independent / name)
        shutil.copytree(ROOT / "gradle" / "wrapper", independent / "gradle" / "wrapper")
        run(str(independent / Path(gradlew).name), "--console=plain", "test", "jar",
            f"-PhitaSdkRepository={repository}", cwd=independent)

        (jar,) = list((independent / "build" / "libs").glob("*.jar"))
        manifest = temp / "plugin.json"
        with ZipFile(jar) as plugin:
            manifest.write_bytes(plugin.read("META-INF/plugin.json"))
        run(sys.executable, "-B", str(ROOT / "tools/plugin-manifest/validate.py"), "--desktop-jar", str(manifest))
        run(gradlew, *common, ":desktop-host:test", "--tests", "*StandaloneSdkJarTest",
            f"-PdesktopSdkPluginJar={jar}")
    print("Desktop SDK: Maven POM/checksums, independent template, manifest and host lifecycle passed.")


if __name__ == "__main__":
    main()
