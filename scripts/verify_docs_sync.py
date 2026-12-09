#!/usr/bin/env python3
"""
Verify that OH-MY-HITA documentation stays in sync with code and settings.gradle.

Checks:
1. HITA_API_VERSION and DESKTOP_API_VERSION in README.md, AGENTS.md, and
   docs/README.md match the actual Kotlin constants (or --expected-desktop-api /
   --expected-hita-api overrides).
2. market/README.md has no stale `HITA_API_VERSION` = 8 or
   `kajimi16/hita-community-plugins` references, and references `oh-my-hita/registry`
   with the expected HITA_API_VERSION.
3. Every Gradle module declared in settings.gradle is documented in
   docs/architecture/modules.md.
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path
from typing import List, Optional


def read_text(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def parse_constant_from_file(path: Path, const_name: str) -> int:
    text = read_text(path)
    match = re.search(rf"\bconst\s+val\s+{re.escape(const_name)}\s*=\s*(\d+)\b", text)
    if not match:
        raise RuntimeError(f"Could not find `const val {const_name} = <int>` in {path}")
    return int(match.group(1))


def parse_settings_modules(settings_path: Path) -> List[str]:
    text = read_text(settings_path)
    modules: List[str] = []
    seen = set()
    for raw_line in text.splitlines():
        line = raw_line.split("//", 1)[0].strip()
        if not line.startswith("include"):
            continue
        for match in re.finditer(r"""['"]([^'"]+)['"]""", line):
            mod = match.group(1).strip()
            if not mod:
                continue
            normalized = mod if mod.startswith(":") else f":{mod}"
            if normalized not in seen:
                seen.add(normalized)
                modules.append(normalized)
    return modules


def check_version_mentions(
    doc_path: Path,
    rel_name: str,
    expected_hita_api: int,
    expected_desktop_api: int,
    errors: List[str],
) -> None:
    if not doc_path.is_file():
        errors.append(f"Missing required document: {rel_name}")
        return
    text = read_text(doc_path)

    hita_matches = re.findall(r"\bHITA_API_VERSION\s*=\s*(\d+)\b", text)
    if not hita_matches:
        errors.append(f"{rel_name}: missing `HITA_API_VERSION = {expected_hita_api}`")
    else:
        for val in hita_matches:
            if int(val) != expected_hita_api:
                errors.append(
                    f"{rel_name}: stale `HITA_API_VERSION = {val}` (expected {expected_hita_api})"
                )

    desktop_matches = re.findall(r"\bDESKTOP_API_VERSION\s*=\s*(\d+)\b", text)
    if not desktop_matches:
        errors.append(f"{rel_name}: missing `DESKTOP_API_VERSION = {expected_desktop_api}`")
    else:
        for val in desktop_matches:
            if int(val) != expected_desktop_api:
                errors.append(
                    f"{rel_name}: stale `DESKTOP_API_VERSION = {val}` (expected {expected_desktop_api})"
                )


def check_market_readme(
    market_readme: Path,
    expected_hita_api: int,
    errors: List[str],
) -> None:
    if not market_readme.is_file():
        errors.append("Missing required document: market/README.md")
        return
    text = read_text(market_readme)

    if "kajimi16/hita-community-plugins" in text.lower():
        errors.append("market/README.md: contains stale `kajimi16/hita-community-plugins`")

    if "oh-my-hita/registry" not in text:
        errors.append("market/README.md: must reference `oh-my-hita/registry`")

    if re.search(r"\bHITA_API_VERSION\s*(?:=\s*8\b|[^\n0-9]{0,16}\b8\b)", text):
        errors.append("market/README.md: contains stale `HITA_API_VERSION` = 8")

    explicit_hita = re.findall(r"\bHITA_API_VERSION\s*(?:=|（当前|当前)?\s*(\d+)\b", text)
    # Also accept `HITA_API_VERSION`（当前 `15`） or `HITA_API_VERSION = 15`
    if re.search(rf"\bHITA_API_VERSION\b[^\n0-9]{{0,16}}\b{expected_hita_api}\b", text) is None:
        errors.append(
            f"market/README.md: missing up-to-date `HITA_API_VERSION` ({expected_hita_api})"
        )
    for val in explicit_hita:
        if int(val) != expected_hita_api:
            errors.append(
                f"market/README.md: stale `HITA_API_VERSION` value {val} (expected {expected_hita_api})"
            )


def check_modules_doc(
    settings_path: Path,
    modules_doc: Path,
    errors: List[str],
) -> int:
    if not settings_path.is_file():
        errors.append("Missing settings.gradle")
        return 0
    if not modules_doc.is_file():
        errors.append("Missing docs/architecture/modules.md")
        return 0

    modules = parse_settings_modules(settings_path)
    if not modules:
        errors.append("No Gradle modules parsed from settings.gradle")
        return 0

    doc_text = read_text(modules_doc)
    for mod in modules:
        pattern = re.compile(rf"(?<![A-Za-z0-9_-]){re.escape(mod)}(?![A-Za-z0-9_-])")
        if not pattern.search(doc_text):
            errors.append(f"docs/architecture/modules.md: undocumented module `{mod}` from settings.gradle")
    return len(modules)


def verify(
    root: Path,
    expected_hita_api: Optional[int] = None,
    expected_desktop_api: Optional[int] = None,
) -> List[str]:
    hita_api = (
        expected_hita_api
        if expected_hita_api is not None
        else parse_constant_from_file(
            root / "api" / "src" / "main" / "java" / "com" / "stupidtree" / "hita" / "api" / "Plugin.kt",
            "HITA_API_VERSION",
        )
    )
    desktop_api = (
        expected_desktop_api
        if expected_desktop_api is not None
        else parse_constant_from_file(
            root / "desktop-api" / "src" / "main" / "kotlin" / "com" / "stupidtree" / "hita" / "desktop" / "api" / "DesktopPlugin.kt",
            "DESKTOP_API_VERSION",
        )
    )

    errors: List[str] = []
    for rel in ("README.md", "AGENTS.md", "docs/README.md"):
        check_version_mentions(root / rel, rel, hita_api, desktop_api, errors)

    check_market_readme(root / "market" / "README.md", hita_api, errors)
    check_modules_doc(root / "settings.gradle", root / "docs" / "architecture" / "modules.md", errors)
    return errors


def main(argv: Optional[List[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Verify documentation sync against codebase constants and modules.")
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1], help="Repository root path")
    parser.add_argument("--expected-hita-api", type=int, default=None, help="Override expected HITA_API_VERSION")
    parser.add_argument("--expected-desktop-api", type=int, default=None, help="Override expected DESKTOP_API_VERSION")
    args = parser.parse_args(argv)

    root = args.root.resolve()
    errors = verify(root, expected_hita_api=args.expected_hita_api, expected_desktop_api=args.expected_desktop_api)
    if errors:
        print("Docs sync verification FAILED:", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        return 1

    hita_val = args.expected_hita_api or parse_constant_from_file(
        root / "api" / "src" / "main" / "java" / "com" / "stupidtree" / "hita" / "api" / "Plugin.kt",
        "HITA_API_VERSION",
    )
    desktop_val = args.expected_desktop_api or parse_constant_from_file(
        root / "desktop-api" / "src" / "main" / "kotlin" / "com" / "stupidtree" / "hita" / "desktop" / "api" / "DesktopPlugin.kt",
        "DESKTOP_API_VERSION",
    )
    mod_count = len(parse_settings_modules(root / "settings.gradle"))
    print(
        f"Docs sync verification PASSED (HITA_API_VERSION={hita_val}, "
        f"DESKTOP_API_VERSION={desktop_val}, settings.gradle modules={mod_count})."
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
