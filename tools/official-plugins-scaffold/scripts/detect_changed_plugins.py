#!/usr/bin/env python3
"""
根据变更文件路径列表或 Git diff，计算需要增量构建与发版的插件 Matrix JSON（`{"include": [...]}`）。

规则：
- 改动位于 `core/<slug>/` 或 `ui/<slug>/` -> 仅触发对应插件；
- 改动 `gradle/official-dex-plugin.gradle` -> 触发全部 `dex` 插件；
- 改动 `gradle/official-ui-plugin.gradle` -> 触发全部 `ui` 插件；
- 改动根级 `settings.gradle` / `build.gradle` / `catalog/plugins-manifest.json` -> 触发全部插件；
- 支持 `--only <slug>` 手动点发单个插件；
- 仅改动文档或无关文件 -> 输出空 Matrix `{"include": []}`。
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
from typing import Any, Dict, List, Optional, Sequence


DEFAULT_MANIFEST = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "catalog",
    "plugins-manifest.json",
)


def load_plugins(manifest_path: str = DEFAULT_MANIFEST) -> List[Dict[str, Any]]:
    with open(manifest_path, "r", encoding="utf-8") as fp:
        return json.load(fp).get("plugins", [])


def detect_changed_plugins(
    changed_files: Sequence[str],
    plugins: Sequence[Dict[str, Any]],
    only_slug: Optional[str] = None,
) -> List[Dict[str, Any]]:
    if only_slug:
        wanted = {s.strip() for s in only_slug.split(",") if s.strip()}
        matched = [p for p in plugins if p["slug"] in wanted]
        if not matched:
            raise ValueError(f"未在清单中找到插件: {only_slug}")
        return matched

    norm_files = [f.replace("\\", "/").lstrip("./") for f in changed_files if f.strip()]
    trigger_all = any(
        f in {"settings.gradle", "build.gradle", "gradle.properties", "catalog/plugins-manifest.json"}
        for f in norm_files
    )
    if trigger_all:
        return list(plugins)

    trigger_all_dex = "gradle/official-dex-plugin.gradle" in norm_files
    trigger_all_ui = "gradle/official-ui-plugin.gradle" in norm_files

    selected: List[Dict[str, Any]] = []
    seen = set()
    for p in plugins:
        prefix = p["dir"].rstrip("/") + "/"
        hit = (
            (trigger_all_dex and p["type"] == "dex")
            or (trigger_all_ui and p["type"] == "ui")
            or any(f.startswith(prefix) for f in norm_files)
        )
        if hit and p["slug"] not in seen:
            seen.add(p["slug"])
            selected.append(p)
    return selected


def to_github_matrix(selected: Sequence[Dict[str, Any]]) -> Dict[str, List[Dict[str, Any]]]:
    items = []
    for p in selected:
        items.append({
            "slug": p["slug"],
            "dir": p["dir"],
            "gradleProject": p["gradleProject"],
            "type": p["type"],
            "gradleDistTask": p["gradleDistTask"],
            "artifactExt": p["artifactExt"],
            "id": p["id"],
        })
    return {"include": items}


def git_changed_files(base: str, head: str) -> List[str]:
    out = subprocess.check_output(["git", "diff", "--name-only", f"{base}...{head}"], text=True)
    return [ln.strip() for ln in out.splitlines() if ln.strip()]


def main() -> int:
    parser = argparse.ArgumentParser(description="Detect changed plugins for incremental Monorepo CI")
    parser.add_argument("--manifest", default=DEFAULT_MANIFEST)
    parser.add_argument("--base", help="Base git ref/SHA")
    parser.add_argument("--head", default="HEAD", help="Head git ref/SHA")
    parser.add_argument("--files", nargs="*", help="Explicit list of changed relative file paths")
    parser.add_argument("--only", help="Explicit comma-separated plugin slugs (workflow_dispatch)")
    args = parser.parse_args()

    plugins = load_plugins(args.manifest)
    if args.only:
        selected = detect_changed_plugins([], plugins, only_slug=args.only)
    elif args.files is not None:
        selected = detect_changed_plugins(args.files, plugins)
    elif args.base:
        files = git_changed_files(args.base, args.head)
        selected = detect_changed_plugins(files, plugins)
    else:
        selected = []

    print(json.dumps(to_github_matrix(selected), ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())
