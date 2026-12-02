#!/usr/bin/env python3
"""
校验官方插件清单 v2（含 9.4 节 `dependencies` -> `requiresApi >= 15` 门禁），
计算 `.dex` / `.apk` 产物的真实 `sha256` 与 `size`，并生成双写（v1 + v2 兼容）的
`oh-my-hita/registry` 索引条目与合并逻辑。
"""

from __future__ import annotations

import argparse
import hashlib
import json
import sys
from pathlib import Path
from typing import Any, Dict, List, Optional


def validate_v2_manifest(manifest: Dict[str, Any]) -> List[str]:
    errors: List[str] = []
    if manifest.get("schema") != 2:
        errors.append(f"schema 必须为 2，实际为 {manifest.get('schema')!r}")

    plugin_type = manifest.get("type")
    if plugin_type not in {"dex", "ui"}:
        errors.append(f"type 必须为 dex 或 ui，实际为 {plugin_type!r}")

    for field in ("id", "name", "version", "entryClass"):
        val = manifest.get(field)
        if not isinstance(val, str) or not val.strip():
            errors.append(f"缺少必填非空字符串字段: {field}")

    requires_api = manifest.get("requiresApi")
    if not isinstance(requires_api, int) or isinstance(requires_api, bool) or requires_api < 1:
        errors.append(f"requiresApi 必须为正整数，实际为 {requires_api!r}")

    if plugin_type == "ui":
        compose_ver = manifest.get("composeVersion")
        if not isinstance(compose_ver, str) or not compose_ver.strip():
            errors.append("ui 插件缺少 composeVersion 字段")

    deps = manifest.get("dependencies") or []
    if not isinstance(deps, list):
        errors.append("dependencies 必须是数组")
        deps = []

    if isinstance(requires_api, int) and not isinstance(requires_api, bool):
        if deps and requires_api < 15:
            errors.append(f"第 9.4 节门禁违约：声明 dependencies 时 requiresApi >= 15 才能通过（当前 {requires_api}）")
        if requires_api < 15 and deps:
            errors.append("requiresApi < 15 不得携带 dependencies")

    provides = manifest.get("provides")
    if provides is not None and not isinstance(provides, list):
        errors.append("provides 必须是字符串数组")

    return errors


def compute_sha256_and_size(artifact_path: Path) -> Dict[str, Any]:
    if not artifact_path.is_file():
        raise FileNotFoundError(f"找不到构建产物: {artifact_path}")
    h = hashlib.sha256()
    size = 0
    with open(artifact_path, "rb") as fp:
        while True:
            chunk = fp.read(64 * 1024)
            if not chunk:
                break
            h.update(chunk)
            size += len(chunk)
    return {"sha256": h.hexdigest(), "size": size}


def build_version_record(
    manifest: Dict[str, Any],
    sha256: str,
    size: int,
    download_url: str,
) -> Dict[str, Any]:
    requires_api = manifest["requiresApi"]
    min_sdk = (manifest.get("platform") or {}).get("minSdk", 23)
    record: Dict[str, Any] = {
        "schema": 2,
        "id": manifest["id"],
        "type": manifest["type"],
        "version": manifest["version"],
        "requiresApi": requires_api,
        "apiVersion": requires_api,
        "minHostApi": requires_api,
        "minSdk": min_sdk,
        "entryClass": manifest["entryClass"],
        "provides": manifest.get("provides", []),
        "dependencies": manifest.get("dependencies", []),
        "permissions": manifest.get("permissions", []),
        "url": download_url,
        "sha256": sha256,
        "size": size,
        "artifact": {
            "url": download_url,
            "sha256": sha256,
            "size": size,
        },
        "yanked": False,
    }
    if manifest["type"] == "ui":
        record["composeVersion"] = manifest["composeVersion"]
        record["capabilities"] = manifest.get("provides", [])
    return record


def build_registry_entry(
    manifest: Dict[str, Any],
    artifact_path: Path,
    download_url: str,
) -> Dict[str, Any]:
    errors = validate_v2_manifest(manifest)
    if errors:
        raise ValueError("清单校验失败：\n- " + "\n- ".join(errors))

    meta = compute_sha256_and_size(artifact_path)
    ver = build_version_record(manifest, meta["sha256"], meta["size"], download_url)

    entry: Dict[str, Any] = {
        "schema": 2,
        "id": manifest["id"],
        "type": manifest["type"],
        "name": manifest["name"],
        "version": manifest["version"],
        "requiresApi": manifest["requiresApi"],
        "apiVersion": manifest["requiresApi"],
        "minHostApi": manifest["requiresApi"],
        "minSdk": ver["minSdk"],
        "entryClass": manifest["entryClass"],
        "provides": ver["provides"],
        "dependencies": ver["dependencies"],
        "permissions": ver["permissions"],
        "url": download_url,
        "sha256": meta["sha256"],
        "size": meta["size"],
        "artifact": ver["artifact"],
        "yanked": False,
        "versions": [ver],
    }
    if manifest["type"] == "ui":
        entry["composeVersion"] = manifest["composeVersion"]
        entry["capabilities"] = ver["provides"]
    return entry


def merge_into_registry_index(index_data: Dict[str, Any], new_entry: Dict[str, Any]) -> Dict[str, Any]:
    """把单个插件新版本条目幂等合并到 registry/index.json，保留历史 versions[] 记录。"""
    bucket_key = "uiPlugins" if new_entry["type"] == "ui" else "plugins"
    bucket: List[Dict[str, Any]] = list(index_data.get(bucket_key, []))
    new_version = new_entry["version"]
    new_ver_record = new_entry["versions"][0]

    replaced = False
    updated_bucket: List[Dict[str, Any]] = []
    for old in bucket:
        if old.get("id") != new_entry["id"]:
            updated_bucket.append(old)
            continue
        replaced = True
        merged = dict(old)
        merged.update(new_entry)
        history = [v for v in old.get("versions", []) if v.get("version") != new_version]
        merged["versions"] = [new_ver_record] + history
        updated_bucket.append(merged)

    if not replaced:
        updated_bucket.append(new_entry)

    updated_bucket.sort(key=lambda item: item.get("id", ""))
    result = dict(index_data)
    result[bucket_key] = updated_bucket
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description="Validate v2 plugin.json and sync registry index entry")
    parser.add_argument("--manifest", required=True, help="Path to built plugin.json")
    parser.add_argument("--verify-only", action="store_true", help="Only validate plugin.json schema & v2 rules")
    parser.add_argument("--artifact", help="Path to built .dex or .apk artifact")
    parser.add_argument("--download-url", help="Public GitHub Release download URL for artifact")
    parser.add_argument("--merge-index", help="Path to oh-my-hita/registry/registry/index.json to update in place")
    args = parser.parse_args()

    with open(args.manifest, "r", encoding="utf-8") as fp:
        manifest = json.load(fp)

    errors = validate_v2_manifest(manifest)
    if errors:
        print("清单校验失败：\n- " + "\n- ".join(errors), file=sys.stderr)
        return 1

    if args.verify_only:
        print(f"MANIFEST_OK id={manifest['id']} type={manifest['type']} version={manifest['version']} requiresApi={manifest['requiresApi']}")
        return 0

    if not args.artifact or not args.download_url:
        raise SystemExit("发布模式必须同时传入 --artifact 与 --download-url")

    entry = build_registry_entry(manifest, Path(args.artifact), args.download_url)
    if args.merge_index:
        index_path = Path(args.merge_index)
        with open(index_path, "r", encoding="utf-8") as fp:
            index_data = json.load(fp)
        merged = merge_into_registry_index(index_data, entry)
        with open(index_path, "w", encoding="utf-8") as fp:
            json.dump(merged, fp, ensure_ascii=False, indent=2)
            fp.write("\n")
        print(f"REGISTRY_MERGED id={entry['id']} version={entry['version']} sha256={entry['sha256'][:12]}...")
    else:
        print(json.dumps(entry, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
