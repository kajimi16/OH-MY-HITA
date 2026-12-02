#!/usr/bin/env python3
"""
将 oh-my-hita 组织下分散的官方 plugin 仓库按 `git subtree` 无损保留历史迁移进 Monorepo，
生成或升级清单 v2（requiresApi: 15），并在切换完成后提供归档旧仓命令。

示例：
  python scripts/migrate_repos.py --dry-run
  python scripts/migrate_repos.py --only timetable-core,ui-score --execute
  python scripts/migrate_repos.py --print-archive-commands
"""

from __future__ import annotations

import argparse
import json
import os
import subprocess
import sys
from pathlib import Path
from typing import Any, Dict, List, Optional


DEFAULT_MANIFEST = os.path.join(
    os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
    "catalog",
    "plugins-manifest.json",
)


def load_catalog(manifest_path: str = DEFAULT_MANIFEST) -> Dict[str, Any]:
    with open(manifest_path, "r", encoding="utf-8") as fp:
        return json.load(fp)


def select_plugins(catalog: Dict[str, Any], only: Optional[str]) -> List[Dict[str, Any]]:
    plugins = list(catalog.get("plugins", []))
    if not only:
        return plugins
    wanted = {s.strip() for s in only.split(",") if s.strip()}
    selected = [p for p in plugins if p["slug"] in wanted]
    missing = wanted - {p["slug"] for p in selected}
    if missing:
        raise SystemExit(f"清单中未找到以下插件 slug: {', '.join(sorted(missing))}")
    return selected


def build_v2_manifest_from_catalog(plugin: Dict[str, Any]) -> Dict[str, Any]:
    """根据目录清单构造升级后的 schema=2、requiresApi=15 plugin.json 模板。"""
    doc: Dict[str, Any] = {
        "schema": 2,
        "id": plugin["id"],
        "type": plugin["type"],
        "name": plugin["name"],
        "version": plugin["version"],
        "requiresApi": plugin["requiresApi"],
        "platform": {"minSdk": 23},
        "entryClass": plugin["entryClass"],
        "permissions": [],
        "provides": plugin.get("provides", []),
        "dependencies": plugin.get("dependencies", []),
    }
    if plugin["type"] == "ui":
        doc["composeVersion"] = plugin.get("composeVersion", "1.9.4")
    else:
        doc["conflicts"] = []
        doc["replaces"] = []
    return doc


def subtree_commands(plugin: Dict[str, Any]) -> List[List[str]]:
    url = f"https://github.com/{plugin['sourceRepo']}.git"
    branch = plugin["sourceBranch"]
    prefix = plugin["dir"]
    return [
        ["git", "subtree", "add", f"--prefix={prefix}", url, branch],
    ]


def archive_command(plugin: Dict[str, Any]) -> List[str]:
    return [
        "gh",
        "repo",
        "archive",
        plugin["sourceRepo"],
        "--yes",
    ]


def write_upgraded_manifest(repo_root: Path, plugin: Dict[str, Any], dry_run: bool) -> Path:
    target = repo_root / plugin["dir"] / "src" / "main" / "assets" / "plugin.json"
    doc = build_v2_manifest_from_catalog(plugin)
    if dry_run:
        return target
    target.parent.mkdir(parents=True, exist_ok=True)
    if target.is_file():
        with open(target, "r", encoding="utf-8") as fp:
            existing = json.load(fp)
        # 保留原有图标、简介或已有权限等自定义字段，同时强制升到 v2 + API 15
        for preserve_key in ("description", "author", "permissions", "mainTabs", "minSdk"):
            if preserve_key in existing and preserve_key not in doc:
                doc[preserve_key] = existing[preserve_key]
        if existing.get("permissions"):
            doc["permissions"] = existing["permissions"]
    with open(target, "w", encoding="utf-8") as fp:
        json.dump(doc, fp, ensure_ascii=False, indent=2)
        fp.write("\n")
    return target


def main() -> int:
    parser = argparse.ArgumentParser(description="Migrate official OH-MY-HITA plugin repos via git subtree")
    parser.add_argument("--manifest", default=DEFAULT_MANIFEST, help="Path to plugins-manifest.json")
    parser.add_argument("--only", help="Comma-separated plugin slugs to migrate")
    parser.add_argument("--target-root", default=".", help="Root of oh-my-hita/official-plugins checkout")
    parser.add_argument("--dry-run", action="store_true", help="Preview migration commands without mutating files (default)")
    parser.add_argument("--execute", action="store_true", help="Actually run git subtree add and write plugin.json")
    parser.add_argument("--write-v2-manifests", action="store_true", help="Upgrade plugin.json to schema=2/API=15")
    parser.add_argument("--print-archive-commands", action="store_true", help="Print gh repo archive commands")
    args = parser.parse_args()

    catalog = load_catalog(args.manifest)
    plugins = select_plugins(catalog, args.only)
    repo_root = Path(args.target_root).resolve()

    if args.print_archive_commands:
        for p in plugins:
            print(" ".join(archive_command(p)))
        return 0

    dry_run = args.dry_run or (not args.execute)
    print(f"# 迁移计划：共 {len(plugins)} 个插件（mode={'EXECUTE' if not dry_run else 'DRY-RUN'}）")
    for p in plugins:
        for cmd in subtree_commands(p):
            print(" ".join(cmd))
            if not dry_run:
                subprocess.run(cmd, cwd=repo_root, check=True)
        if args.write_v2_manifests:
            manifest_file = write_upgraded_manifest(repo_root, p, dry_run=dry_run)
            print(f"# {'Wrote' if not dry_run else 'Would write'} v2 manifest: {manifest_file}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
