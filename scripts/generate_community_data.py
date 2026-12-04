#!/usr/bin/env python3
"""
从 GitHub REST API 拉取 kajimi16/OH-MY-HITA 的开放任务、路线图、最新发布与贡献者，
生成社区任务大厅前端使用的静态 JSON 快照（portal/public/data/community-data.json）。
"""

from __future__ import annotations

import json
import os
import re
import sys
import urllib.error
import urllib.request
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional


REPO = os.environ.get("GITHUB_REPOSITORY", "kajimi16/OH-MY-HITA")
_RAW_REPOS = os.environ.get("PORTAL_REPOS", f"{REPO},oh-my-hita/official-plugins")
PORTAL_REPOS: List[str] = list(dict.fromkeys(r.strip() for r in _RAW_REPOS.split(",") if r.strip()))
API_BASE = f"https://api.github.com/repos/{REPO}"
DEFAULT_OUTPUT = os.path.join("portal", "public", "data", "community-data.json")
DEFAULT_PLUGINS_OUTPUT = os.path.join("portal", "public", "data", "plugins-data.json")
MIRROR_LATEST_URL = "https://ani2-ext.kajimi.cc/hita/releases/oh-my-hita-latest.apk"
DEFAULT_HOST_API_VERSION = 15
DEFAULT_DESKTOP_API_VERSION = 2
VALID_TRUST_TIERS = ("official", "verified", "community")
OFFICIAL_REPO_PREFIXES = (
    "https://github.com/oh-my-hita/",
    "https://github.com/kajimi16/oh-my-hita",
)
REGISTRY_INDEX_URLS = (
    "https://raw.githubusercontent.com/oh-my-hita/registry/main/registry/index.json",
    "https://raw.githubusercontent.com/oh-my-hita/registry/master/registry/index.json",
)


def detect_desktop_api_version(root: Path = Path(__file__).resolve().parents[1]) -> int:
    """从 desktop-api 的 DesktopPlugin.kt 读取 DESKTOP_API_VERSION，缺失时回退默认值。"""
    plugin_kt = (
        root
        / "desktop-api"
        / "src"
        / "main"
        / "kotlin"
        / "com"
        / "stupidtree"
        / "hita"
        / "desktop"
        / "api"
        / "DesktopPlugin.kt"
    )
    if plugin_kt.is_file():
        try:
            content = plugin_kt.read_text(encoding="utf-8")
            match = re.search(r"\bconst\s+val\s+DESKTOP_API_VERSION\s*=\s*(\d+)", content)
            if match:
                return int(match.group(1))
        except OSError:
            pass
    return DEFAULT_DESKTOP_API_VERSION


def _safe_https_url(value: Any) -> str:
    if isinstance(value, str):
        cleaned = value.strip()
        if cleaned.startswith("https://"):
            return cleaned
    return ""


def _normalize_sha256(value: Any) -> Optional[str]:
    if not isinstance(value, str):
        return None
    cleaned = value.strip()
    if cleaned.lower().startswith("sha256:"):
        cleaned = cleaned.split(":", 1)[1].strip()
    return cleaned.lower() or None


def resolve_trust_tier(item: Dict[str, Any], repo: str = "") -> str:
    """解析三级信任等级（official / verified / community），兼容旧版无 trust 字段索引。"""
    for field in ("trustTier", "trust"):
        raw_tier = item.get(field)
        if isinstance(raw_tier, str):
            normalized = raw_tier.strip().lower()
            if normalized in VALID_TRUST_TIERS:
                return normalized
    if item.get("catalogSample"):
        return "official"
    repo_lower = (repo or "").strip().lower().rstrip("/")
    if repo_lower:
        for prefix in OFFICIAL_REPO_PREFIXES:
            norm_prefix = prefix.rstrip("/")
            if repo_lower == norm_prefix or repo_lower.startswith(norm_prefix + "/"):
                return "official"
    return "community"


def api_get(path: str, token: Optional[str], repo: str = REPO) -> Any:
    url = path if path.startswith("http") else f"https://api.github.com/repos/{repo}{path}"
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": "oh-my-hita-portal-sync/1.0",
        "X-GitHub-Api-Version": "2022-11-28",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        body = exc.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"GitHub API {url} 返回 {exc.code}: {body[:300]}") from exc


def parse_sections(body: str) -> Dict[str, str]:
    sections: Dict[str, str] = {}
    current_key: Optional[str] = None
    buf: List[str] = []
    for raw in (body or "").splitlines():
        m = re.match(r"^###\s+(.+?)\s*$", raw)
        if m:
            if current_key is not None:
                sections[current_key] = "\n".join(buf).strip()
            current_key = m.group(1)
            buf = []
        elif raw.strip() == "---" and current_key is not None:
            sections[current_key] = "\n".join(buf).strip()
            current_key = None
            buf = []
        else:
            if current_key is not None:
                buf.append(raw)
    if current_key is not None:
        sections[current_key] = "\n".join(buf).strip()
    return sections


def extract_bullets(text: str) -> List[str]:
    items: List[str] = []
    for raw in text.splitlines():
        line = raw.strip()
        m = re.match(r"^(?:[-*]|\d+\.)\s+(?:\[[ xX]\]\s*)?(.*)$", line)
        if m and m.group(1).strip():
            items.append(re.sub(r"`([^`]+)`", r"\1", m.group(1).strip()))
    return items


def extract_code_block(text: str) -> str:
    m = re.search(r"```[a-zA-Z0-9_-]*\n(.*?)```", text, flags=re.DOTALL)
    if m:
        return m.group(1).strip()
    return text.strip()


def clean_summary(goal_text: str) -> str:
    lines = [ln.strip() for ln in goal_text.splitlines() if ln.strip() and not ln.strip().startswith(">")]
    joined = " ".join(lines)
    joined = re.sub(r"\s+", " ", joined).strip()
    return joined[:180] + ("..." if len(joined) > 180 else "")


def clean_bug_field(text: str) -> str:
    value = (text or "").strip()
    return "" if value == "_No response_" else value


def assemble_bug_goal(sections: Dict[str, str], raw_body: str) -> str:
    parts: List[str] = []
    meta_fields = [
        ("运行平台", "运行平台"),
        ("涉及功能 / 模块", "涉及模块"),
        ("应用版本与来源", "版本与来源"),
        ("当前整合包 / 插件组合", "整合包 / 插件"),
    ]
    meta_lines = []
    for key, label in meta_fields:
        val = clean_bug_field(sections.get(key, ""))
        if val:
            meta_lines.append(f"- {label}：{val}")
    if meta_lines:
        parts.append("\n".join(meta_lines))

    for key, heading in (
        ("复现步骤", "【复现步骤】"),
        ("预期行为 vs 实际行为", "【预期 vs 实际】"),
        ("脱敏日志 / 截图 / 诊断信息（可选）", "【脱敏日志 / 诊断信息】"),
    ):
        val = clean_bug_field(sections.get(key, ""))
        if val:
            parts.append(f"{heading}\n{val}")

    if parts:
        return "\n\n".join(parts)
    return clean_bug_field(raw_body)[:600]


# Batch 2 的五条主线与置顶路线图 #18 对齐。历史的一校三区任务归入插件生态。
TRACKS = {
    "desktop": ("Compose Desktop", "跨端课表、桌面端体验与独立教务"),
    "ecosystem": ("插件生态", "市场、插件契约、官方插件与一校三区适配"),
    "android": ("Android 宿主与 AI", "宿主体验、模块治理与 AI 助手"),
    "tooling": ("工程与构建", "CI 提速、构建链与代码现代化"),
    "portal": ("社区门户与文档", "共创门户、社区入口与项目文档"),
}
# 路线图明确列入生态主线但旧版标签同时属于 Desktop / CI 的四项。
ROADMAP_ECOSYSTEM = {43, 44, 45, 46}


def classify_track(
    labels: List[str], module_text: str, title: str, *,
    repo: str = REPO, number: Optional[int] = None,
) -> Dict[str, str]:
    tags = set(labels)
    text = f"{title} {module_text}".lower()
    if repo == REPO and number in {4, 6}:
        key = "android"
    elif repo == REPO and number == 15:
        key = "tooling"
    elif (
        "社区门户" in text or "portal/" in text or "generate_community_data" in text
        or ("模块: 文档" in tags and not tags.intersection({"模块: 桌面端", "类型: 桌面端"}))
    ):
        key = "portal"
    elif (
        (repo == REPO and number in ROADMAP_ECOSYSTEM)
        or repo.endswith("/official-plugins") or "本部" in title or "威海" in title
        or any(word in text for word in ("外部独立插件", "official-plugins", "plugin-manifest", "registry v2"))
        or tags.intersection({"类型: 插件生态", "模块: 插件生态"})
    ):
        key = "ecosystem"
    elif (
        tags.intersection({"模块: 桌面端", "类型: 桌面端"})
        or "desktop-" in text or "桌面端" in text
    ):
        key = "desktop"
    elif tags.intersection({"模块: 工程CI", "模块: 构建"}) or "gradle 构建" in text:
        key = "tooling"
    elif "类型: 插件" in tags:
        key = "ecosystem"
    else:
        key = "android"
    return {"key": key, "name": TRACKS[key][0]}


def classify_difficulty(labels: List[str], diff_text: str) -> Dict[str, str]:
    if "good first issue" in labels or "新手友好" in diff_text:
        return {"key": "good-first", "name": "新手友好"}
    if "进阶" in diff_text or "本部" in diff_text or "威海" in diff_text:
        return {"key": "advanced", "name": "进阶任务"}
    return {"key": "standard", "name": "标准任务"}


def classify_status(issue_state: str, labels: List[str], assignees: List[str]) -> Dict[str, str]:
    if issue_state == "closed":
        return {"key": "done", "name": "已完成"}
    if "状态: 阻塞" in labels:
        return {"key": "blocked", "name": "已阻塞"}
    if "状态: 开发中" in labels or assignees:
        return {"key": "claimed", "name": "开发中"}
    return {"key": "available", "name": "可认领"}


TASK_ELIGIBLE_LABELS = {
    "状态: 可认领",
    "状态: 开发中",
    "状态: 阻塞",
    "help wanted",
    "good first issue",
}

INVALID_CLOSE_LABELS = {"duplicate", "invalid", "wontfix"}


def issue_to_task(it: Dict[str, Any], repo: str = REPO) -> Optional[Dict[str, Any]]:
    if "pull_request" in it:
        return None
    title = it.get("title", "")
    if repo == REPO and (title.startswith("[路线图]") or ("路线图" in title and it.get("number") == 18)):
        return None

    labels = [lbl["name"] for lbl in it.get("labels", [])]
    label_set = set(labels)
    state = it.get("state", "open")
    assignees = [a["login"] for a in it.get("assignees", [])]
    is_bug = ("bug" in label_set) or title.startswith("[Bug]")

    # 忽略重复、无效、不计划修复或仍在等待补充说明的 Issue
    if label_set & INVALID_CLOSE_LABELS:
        return None
    if state == "closed" and it.get("state_reason") == "not_planned":
        return None
    if state == "open":
        if "状态: 待讨论" in label_set:
            return None
        if is_bug and "状态: 阻塞" in label_set:
            return None
        if not (label_set & TASK_ELIGIBLE_LABELS) and not assignees:
            return None

    body = it.get("body", "") or ""
    sections = parse_sections(body)
    module_text = (
        clean_bug_field(sections.get("目标模块", ""))
        or clean_bug_field(sections.get("涉及功能 / 模块", ""))
        or clean_bug_field(sections.get("运行平台", ""))
    )
    diff_text = clean_bug_field(sections.get("推荐难度", ""))

    track = classify_track(labels, module_text, title, repo=repo, number=it["number"])
    diff = classify_difficulty(labels, diff_text)
    if "本部" in title or "威海" in title or "P2" in title:
        diff = {"key": "advanced", "name": "进阶任务"}
    status = classify_status(state, labels, assignees)

    if is_bug and not clean_bug_field(sections.get("任务背景与目标", "")):
        goal_text = assemble_bug_goal(sections, body)
    else:
        goal_text = clean_bug_field(sections.get("任务背景与目标", "")) or (body[:300])

    entries_text = sections.get("涉及范围与入口文件", "") or sections.get("涉及范围与入口文件（可选）", "")
    criteria_text = sections.get("验收标准（完成定义）", "") or sections.get("验收标准", "")
    verify_text = sections.get("本地验证方式与预期结果", "")

    entries = extract_bullets(entries_text)
    checklist = extract_bullets(criteria_text)
    verify_cmd = extract_code_block(verify_text)

    if is_bug:
        if not entries:
            if repo.endswith("/official-plugins"):
                entries = ["ui/", "core/", "catalog/plugins-manifest.json"]
            else:
                entries = (
                    ["desktop-app/", "desktop-data/", "desktop-host/"]
                    if track["key"] == "desktop"
                    else ["app/", "docs/dev-debugging.md"]
                )
        if not checklist:
            checklist = [
                "复现问题并定位根因，确认修复后按复现步骤不再触发异常",
                "补充或更新对应模块的回归单元测试",
                "通过架构边界守卫与隐私防泄露检查（python scripts/verify_no_pii.py --staged）",
            ]
        if not verify_cmd:
            if repo.endswith("/official-plugins"):
                verify_cmd = (
                    "python scripts/test_scaffold.py\n"
                    "python scripts/verify_no_pii.py --staged"
                )
            else:
                verify_cmd = (
                    "./gradlew :desktop-data:test :desktop-host:test :desktop-app:test\n"
                    "python scripts/verify_no_pii.py --staged"
                    if track["key"] == "desktop"
                    else "./gradlew :verifyMarketIndex :verifyPluginBoundary :verifyApiAbi\n"
                    "./gradlew :app:testDebugUnitTest\n"
                    "python scripts/verify_no_pii.py --staged"
                )

    clean_title = re.sub(r"^\[(?:任务|Bug)\]:\s*", "", title).strip()
    return {
        "number": it["number"],
        "repo": repo,
        "repoShort": repo.split("/")[-1],
        "kind": "bug" if is_bug else "task",
        "title": clean_title,
        "rawTitle": title,
        "url": it["html_url"],
        "commentUrl": f"{it['html_url']}#new_comment_field",
        "state": state,
        "status": status["key"],
        "statusLabel": status["name"],
        "track": track["key"],
        "trackLabel": track["name"],
        "milestone": (it.get("milestone") or {}).get("title"),
        "difficulty": diff["key"],
        "difficultyLabel": diff["name"],
        "module": module_text or track["name"],
        "summary": clean_summary(goal_text),
        "goal": goal_text,
        "entries": entries,
        "checklist": checklist,
        "verifyCmd": verify_cmd,
        "labels": labels,
        "assignees": [
            {
                "login": a["login"],
                "avatarUrl": a.get("avatar_url", ""),
                "url": a.get("html_url", ""),
            }
            for a in it.get("assignees", [])
        ],
        "comments": it.get("comments", 0),
        "createdAt": it.get("created_at"),
        "updatedAt": it.get("updated_at"),
    }


def compute_stages(tasks: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
    # #18 的 Batch 1 是历史队列；其收官不包括两个独立校区招募。
    # 每个分子、分母都来自同一队列，迁入明确里程碑的新任务可进入收官。
    planned = [t for t in tasks if t.get("kind") != "bug"]

    def is_batch1(t: dict) -> bool:
        return t.get("repo", REPO) == REPO and 2 <= t["number"] <= 17

    def is_closeout(t: dict) -> bool:
        milestone = t.get("milestone") or ""
        if re.search(r"(?<![\d.])v?0\.12\.0(?![\d.])", milestone):
            return True
        return is_batch1(t) and t["number"] <= 15 and not is_expansion_milestone(t)

    def is_expansion_milestone(t: dict) -> bool:
        return bool(re.search(r"(?<![\d.])v?0\.(?:1[3-9]|[2-9]\d)\.\d+",
                              t.get("milestone") or ""))

    batch1 = [t for t in planned if is_batch1(t)]
    closeout = [t for t in planned if is_closeout(t)]
    expansion = [t for t in planned if not is_closeout(t) and (not is_batch1(t) or is_expansion_milestone(t))]

    def stage(identifier: str, tag: str, title: str, description: str, cohort: list) -> dict:
        done = sum(t["status"] == "done" for t in cohort)
        status = "暂无任务" if not cohort else "已完成" if done == len(cohort) else (
            "进行中" if done or any(t["status"] == "claimed" for t in cohort) else "待推进"
        )
        return {
            "id": identifier, "tag": tag, "title": title, "status": status,
            "description": description, "done": done, "total": len(cohort),
        }

    result = [
        stage("stage-0", "Stage 0", "社区协作点火", "首批共创任务（#2–#17）完成情况", batch1),
        stage("stage-1", "Stage 1", "0.12.0 收官", "首批主仓任务与显式纳入 0.12.0 里程碑的任务", closeout),
        stage("stage-2", "Stage 2", "0.13.0+ 五大赛道", "第二批及之后的共创任务；不计临时 Bug", expansion),
    ]
    result[-1]["tracks"] = [
        {"key": key, "label": label, "done": sum(t["status"] == "done" for t in expansion if t["track"] == key),
         "total": sum(t["track"] == key for t in expansion)}
        for key, (label, _) in TRACKS.items()
    ]
    return result


DESKTOP_FORMATS = {
    "linux": ((".deb", ".deb"), (".appimage", "AppImage")),
    "windows": ((".msi", ".msi"), (".zip", ".zip")),
    "macos": ((".dmg", ".dmg"),),
}
DESKTOP_ARTIFACTS = {
    "desktop-linux-deb": ("linux", ".deb"),
    "desktop-linux-appimage": ("linux", "AppImage"),
    "desktop-windows-msi": ("windows", ".msi"),
    "desktop-windows-portable": ("windows", ".zip"),
    "desktop-macos-arm64-dmg": ("macos", ".dmg · Apple Silicon"),
    "desktop-macos-x64-dmg": ("macos", ".dmg · Intel"),
    "desktop-macos-x86_64-dmg": ("macos", ".dmg · Intel"),
}


def desktop_downloads(token: Optional[str], release: Dict[str, Any]) -> Dict[str, Any]:
    """只展示真实的 Release 资产或 master CI 中未过期的桌面产物。"""
    workflow_url = f"https://github.com/{REPO}/actions/workflows/desktop-build.yml"
    downloads: list[dict] = []
    for asset in release.get("assets") or []:
        name = (asset.get("name") or "").lower()
        url = asset.get("browser_download_url") or ""
        if not url.startswith(f"https://github.com/{REPO}/releases/download/"):
            continue
        for platform, formats in DESKTOP_FORMATS.items():
            for suffix, label in formats:
                if name.endswith(suffix) and (suffix != ".zip" or "windows" in name):
                    downloads.append({"platform": platform, "label": label, "url": url, "source": "release"})
    released = {(d["platform"], d["label"]) for d in downloads}
    try:
        runs = api_get("/actions/workflows/desktop-build.yml/runs?branch=master&status=success&per_page=5", token)
        for run in runs.get("workflow_runs", []):
            # 过滤 PR、其他分支及过期产物，不把外部 Fork 构建当成正式预览。
            if run.get("event") not in {"push", "workflow_dispatch"} or run.get("head_branch") != "master":
                continue
            run_path = f"/actions/runs/{int(run['id'])}"
            run_url = f"https://github.com/{REPO}{run_path}"
            artifacts = api_get(f"{run_path}/artifacts?per_page=100", token).get("artifacts", [])
            previews = []
            for artifact in artifacts:
                format_info = DESKTOP_ARTIFACTS.get(artifact.get("name"))
                if not format_info or artifact.get("expired") is not False:
                    continue
                platform, label = format_info
                if (platform, label) in released or (platform, ".dmg") in released:
                    continue
                artifact_url = f"{run_url}/artifacts/{int(artifact['id'])}"
                previews.append({"platform": platform, "label": label, "url": artifact_url, "source": "ci"})
            if previews:
                downloads.extend(previews)
                break
    except (RuntimeError, OSError, ValueError, KeyError) as exc:
        print(f"WARN: desktop CI artifact lookup unavailable ({type(exc).__name__})", file=sys.stderr)
    return {"workflowUrl": workflow_url, "assets": downloads}


_LINKED_TASK = re.compile(
    r"\b(?:close[sd]?|fix(?:e[sd])?|resolve[sd]?)\s+"
    r"(?:(?:https://github\.com/(?P<url_repo>[\w.-]+/[\w.-]+)/issues/)"
    r"|(?:(?P<short_repo>[\w.-]+/[\w.-]+)?#))(?P<number>\d+)\b",
    re.IGNORECASE,
)


def merged_pr_tracks(
    pr: Dict[str, Any], tasks_by_key: Dict[tuple, Dict[str, Any]],
) -> set[str]:
    """Only award track credit for an explicit closing link to a known task."""
    base_repo = (((pr.get("base") or {}).get("repo") or {}).get("full_name") or REPO).lower()
    tracks = set()
    for match in _LINKED_TASK.finditer(pr.get("body") or ""):
        repo = (match["url_repo"] or match["short_repo"] or base_repo).lower()
        task = tasks_by_key.get((repo, int(match["number"])))
        if task and task.get("track"):
            tracks.add(task["track"])
    return tracks


def contribution_badges(merged: int, tracks: set[str]) -> list[str]:
    badges = []
    if merged >= 1:
        badges.append("first-merge")
    if {"desktop", "android"} <= tracks:
        badges.append("cross-platform")
    elif len(tracks) >= 2:
        badges.append("multi-track")
    if merged >= 5:
        badges.append("core-builder")
    return badges


def merge_contributors(
    raw_contribs: List[Dict[str, Any]],
    closed_prs: List[Dict[str, Any]],
    tasks: Optional[List[Dict[str, Any]]] = None,
) -> List[Dict[str, Any]]:
    """合并 `/contributors` 统计与已合入 PR 作者，确保新合入贡献者零延迟上墙。"""
    merged_prs_by_user: Dict[str, int] = {}
    pr_profile_by_user: Dict[str, Dict[str, str]] = {}
    tracks_by_user: Dict[str, set[str]] = {}
    tasks_by_key = {(t.get('repo', REPO).lower(), t['number']): t for t in tasks or []}
    for pr in closed_prs or []:
        user = pr.get("user") or {}
        login = user.get("login")
        if not pr.get("merged_at") or not login or user.get("type") == "Bot":
            continue
        merged_prs_by_user[login] = merged_prs_by_user.get(login, 0) + 1
        tracks_by_user.setdefault(login, set()).update(merged_pr_tracks(pr, tasks_by_key))
        pr_profile_by_user.setdefault(
            login,
            {
                "avatarUrl": user.get("avatar_url", ""),
                "url": user.get("html_url", ""),
            },
        )

    contributors: List[Dict[str, Any]] = []
    seen_logins = set()
    for c in raw_contribs or []:
        if c.get("type") == "Bot":
            continue
        login = c.get("login")
        if not login or login in seen_logins:
            continue
        seen_logins.add(login)
        contributors.append({
            "login": login,
            "avatarUrl": c.get("avatar_url", ""),
            "url": c.get("html_url", ""),
            "commits": c.get("contributions", 0),
            "mergedPrs": merged_prs_by_user.get(login, 0),
            "badges": contribution_badges(merged_prs_by_user.get(login, 0), tracks_by_user.get(login, set())),
            "tracks": sorted(tracks_by_user.get(login, set())),
        })

    extra_logins = sorted(
        (login for login in merged_prs_by_user if login not in seen_logins),
        key=lambda login: (-merged_prs_by_user[login], login.lower()),
    )
    for login in extra_logins:
        profile = pr_profile_by_user.get(login, {})
        contributors.append({
            "login": login,
            "avatarUrl": profile.get("avatarUrl", ""),
            "url": profile.get("url", ""),
            "commits": 0,
            "mergedPrs": merged_prs_by_user[login],
            "badges": contribution_badges(merged_prs_by_user[login], tracks_by_user.get(login, set())),
            "tracks": sorted(tracks_by_user.get(login, set())),
        })
    return contributors


def build_snapshot(
    token: Optional[str],
    plugin_catalog: Optional[Dict[str, Any]] = None,
) -> Dict[str, Any]:
    roadmap_issue: Optional[Dict[str, Any]] = None
    tasks: List[Dict[str, Any]] = []
    all_closed_prs: List[Dict[str, Any]] = []
    contrib_by_login: Dict[str, Dict[str, Any]] = {}

    for target_repo in PORTAL_REPOS:
        raw_issues: List[Dict[str, Any]] = []
        page = 1
        try:
            while True:
                batch = api_get(f"/issues?state=all&per_page=100&page={page}", token, repo=target_repo)
                if not batch:
                    break
                raw_issues.extend(batch)
                if len(batch) < 100:
                    break
                page += 1
        except Exception as exc:
            if target_repo == REPO:
                raise
            print(f"WARN: skip repo {target_repo} issues: {exc}", file=sys.stderr)
            continue

        for it in raw_issues:
            if "pull_request" in it:
                continue
            title = it.get("title", "")
            if target_repo == REPO and (title.startswith("[路线图]") or ("路线图" in title and it.get("number") == 18)):
                roadmap_issue = {
                    "number": it["number"],
                    "title": title,
                    "url": it["html_url"],
                    "state": it["state"],
                    "updatedAt": it.get("updated_at"),
                }
                continue

            task = issue_to_task(it, repo=target_repo)
            if task is not None:
                tasks.append(task)

        try:
            all_closed_prs.extend(api_get("/pulls?state=closed&per_page=100", token, repo=target_repo))
        except Exception:
            pass
        try:
            for c in api_get("/contributors?per_page=30", token, repo=target_repo) or []:
                login = c.get("login")
                if not login or c.get("type") == "Bot":
                    continue
                if login not in contrib_by_login:
                    contrib_by_login[login] = dict(c)
                else:
                    contrib_by_login[login]["contributions"] = (
                        contrib_by_login[login].get("contributions", 0) + c.get("contributions", 0)
                    )
        except Exception:
            pass

    tasks.sort(key=lambda x: (0 if x.get("repo") == REPO else 1, x["number"]))

    # 获取最新发布版本
    latest_release: Dict[str, Any] = {
        "version": "0.11.0",
        "tag": "v0.11.0",
        "url": f"https://github.com/{REPO}/releases/latest",
        "mirrorUrl": MIRROR_LATEST_URL,
        "publishedAt": None,
        "packageName": "io.github.kajimi16.ohmyhita",
        "apkName": "oh-my-hita-latest.apk",
        "apkSizeBytes": None,
        "apkSha256": None,
        "notes": "",
    }
    rel: Dict[str, Any] = {}
    try:
        rel = api_get("/releases/latest", token, repo=REPO)
        tag = rel.get("tag_name", "v0.11.0")
        apk_asset = None
        for asset in rel.get("assets") or []:
            if str(asset.get("name", "")).lower().endswith(".apk"):
                apk_asset = asset
                break
        digest_raw = str((apk_asset or {}).get("digest") or "")
        sha256 = digest_raw.split("sha256:", 1)[1] if digest_raw.startswith("sha256:") else (digest_raw or None)
        latest_release = {
            "version": tag.lstrip("v"),
            "tag": tag,
            "url": rel.get("html_url", latest_release["url"]),
            "mirrorUrl": MIRROR_LATEST_URL,
            "publishedAt": rel.get("published_at"),
            "packageName": "io.github.kajimi16.ohmyhita",
            "apkName": (apk_asset or {}).get("name") or f"oh-my-hita-{tag.lstrip('v')}.apk",
            "apkSizeBytes": (apk_asset or {}).get("size"),
            "apkSha256": sha256,
            "notes": (rel.get("body") or "").strip()[:2400],
        }
    except Exception:
        pass

    # 贡献者与已合入 PR 统计（跨仓合并并补充刚合入但尚未被 GitHub /contributors 缓存收录的作者）
    raw_contribs = sorted(contrib_by_login.values(), key=lambda c: -c.get("contributions", 0))
    contributors = merge_contributors(raw_contribs, all_closed_prs, tasks)

    # 计算路线图各赛道与阶段进度
    tracks_summary = []
    for key, (name, desc) in TRACKS.items():
        subset = [t for t in tasks if t["track"] == key]
        tracks_summary.append({
            "key": key,
            "name": name,
            "description": desc,
            "total": len(subset),
            "available": sum(1 for t in subset if t["status"] == "available"),
            "claimed": sum(1 for t in subset if t["status"] == "claimed"),
            "done": sum(1 for t in subset if t["status"] == "done"),
        })

    done_count = sum(1 for t in tasks if t["status"] == "done")
    available_count = sum(1 for t in tasks if t["status"] == "available")
    claimed_count = sum(1 for t in tasks if t["status"] == "claimed")

    stages = compute_stages(tasks)

    desktop_api_version = detect_desktop_api_version()
    catalog = plugin_catalog if plugin_catalog is not None else build_market_catalog()

    return {
        "generatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "repo": REPO,
        "repoUrl": f"https://github.com/{REPO}",
        "discussionsUrl": f"https://github.com/{REPO}/discussions",
        "registryUrl": "https://github.com/oh-my-hita/registry",
        "roadmapIssue": roadmap_issue or {
            "number": 18,
            "title": "[路线图]: 0.12.0 社区共创路线图：Android 插件生态 v2 闭环 + Compose Desktop 跨端首秀",
            "url": f"https://github.com/{REPO}/issues/18",
            "state": "open",
        },
        "latestRelease": latest_release,
        "desktopDownloads": desktop_downloads(token, rel),
        "metrics": {
            "totalTasks": len(tasks),
            "available": available_count,
            "claimed": claimed_count,
            "done": done_count,
            "goodFirstAvailable": sum(
                1 for t in tasks if t["status"] == "available" and t["difficulty"] == "good-first"
            ),
            "hostApiVersion": DEFAULT_HOST_API_VERSION,
            "desktopApiVersion": desktop_api_version,
        },
        "stages": stages,
        "tracks": tracks_summary,
        "tasks": tasks,
        "contributors": contributors,
        "pluginCatalog": catalog,
    }


def normalize_registry_snapshot(
    raw: Dict[str, Any],
    *,
    desktop_api_version: Optional[int] = None,
) -> Dict[str, Any]:
    """Project local/remote v1 and v2 indexes onto the same public catalog."""
    resolved_desktop_api = (
        desktop_api_version if desktop_api_version is not None else detect_desktop_api_version()
    )
    by_key = {}
    defaults = (("plugins", "dex"), ("uiPlugins", "ui"),
                ("apkPlugins", "apk"), ("desktopPlugins", "jar"))
    for section, default_type in defaults:
        for item in raw.get(section) or []:
            if not isinstance(item, dict) or not isinstance(item.get("id"), str) or not item["id"]:
                continue
            versions = item.get("versions") or []
            current = next(
                (v for v in versions if isinstance(v, dict) and v.get("version") and not v.get("yanked")),
                {},
            )
            # Top-level metadata takes precedence; an index containing only
            # versions[] can still expose the first published, non-yanked candidate.
            item = {**current, **item}
            plugin_type = item.get("type") or default_type
            if plugin_type not in {"dex", "ui", "apk", "jar"}:
                continue
            platform = "desktop" if plugin_type == "jar" else "android"
            tier = {"dex": "T1", "ui": "T2", "apk": "T3"}.get(plugin_type)
            artefact = item.get("artifact") if isinstance(item.get("artifact"), dict) else {}
            size = artefact.get("size") or item.get("size") or 0
            sha256 = _normalize_sha256(artefact.get("sha256") or item.get("sha256"))
            download_url = _safe_https_url(artefact.get("url") or item.get("url"))
            dependencies = item.get("dependencies") or []
            safe_repo = _safe_https_url(item.get("repo"))
            trust_tier = resolve_trust_tier(item, safe_repo)
            raw_provides = [c for c in (item.get("provides") or []) if isinstance(c, str) and c]
            raw_caps = [c for c in (item.get("capabilities") or []) if isinstance(c, str) and c]
            provides = list(dict.fromkeys([*raw_provides, *raw_caps]))
            capabilities = list(dict.fromkeys([*raw_caps, *raw_provides]))
            min_host_version = (
                item.get("minHostVersion")
                or item.get("compatibleHostVersion")
                or item.get("hostVersion")
                or None
            )
            entry = {
                "id": item["id"],
                "name": item.get("name") or item["id"],
                "version": str(item.get("version") or current.get("version") or ""),
                "description": item.get("description") or "",
                "type": plugin_type,
                "channel": plugin_type,
                "tier": tier,
                "platform": platform,
                "source": "sample" if item.get("catalogSample") else "registry",
                "trustTier": trust_tier,
                "minHostApi": item.get("minHostApi") or item.get("requiresApi") or item.get("apiVersion"),
                "requiresApi": item.get("requiresApi") or item.get("apiVersion"),
                "minHostVersion": str(min_host_version) if min_host_version else None,
                "composeVersion": item.get("composeVersion") or None,
                "entryClass": item.get("entryClass") or None,
                "size": size,
                "sha256": sha256,
                "downloadUrl": download_url,
                "tags": item.get("tags") or [],
                "provides": provides,
                "capabilities": capabilities,
                "dependencies": [dep for dep in dependencies if isinstance(dep, dict)],
                "mainTabs": item.get("mainTabs") or [],
                "repo": safe_repo,
                "author": item.get("author") or "OH-MY-HITA",
            }
            if item.get("monorepoDir"):
                entry["monorepoDir"] = item["monorepoDir"]
            by_key.setdefault((platform, item["id"]), entry)

    all_plugins = list(by_key.values())
    t1_list = [p for p in all_plugins if p["tier"] == "T1"]
    t2_list = [p for p in all_plugins if p["tier"] == "T2"]
    extras = [p for p in all_plugins if p["tier"] not in {"T1", "T2"}]
    desktop_list = [p for p in all_plugins if p["platform"] == "desktop"]
    presets = []
    for preset in raw.get("presets") or []:
        if not isinstance(preset, dict) or not preset.get("id"):
            continue
        presets.append({
            "id": preset["id"],
            "name": preset.get("name") or preset["id"],
            "version": preset.get("version") or "",
            "source": preset.get("source") or "",
            "description": preset.get("description") or "",
            "family": preset.get("family"),
            "shell": preset.get("shell"),
            "minHostApi": preset.get("minHostApi") or 11,
            "repo": preset.get("repo") or "",
            "tags": preset.get("tags") or [],
            "plugins": preset.get("plugins") or [],
            "tabs": preset.get("tabs") or [],
        })
    trust_counts = {
        tier_name: sum(p["trustTier"] == tier_name for p in all_plugins)
        for tier_name in VALID_TRUST_TIERS
    }
    return {
        "generatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "registryRepo": "oh-my-hita/registry",
        "officialPluginsRepo": "oh-my-hita/official-plugins",
        "summary": {
            "total": len(all_plugins),
            "androidCount": sum(p["platform"] == "android" for p in all_plugins),
            "t1Count": len(t1_list),
            "t2Count": len(t2_list),
            "t3Count": sum(p["tier"] == "T3" for p in extras),
            "desktopCount": len(desktop_list),
            "desktopRegistryCount": sum(p["source"] == "registry" for p in desktop_list),
            "desktopSampleCount": sum(p["source"] == "sample" for p in desktop_list),
            "trustCounts": trust_counts,
            "presetCount": len(presets),
            "presetNames": [p["id"] for p in presets],
            "hostApiVersion": DEFAULT_HOST_API_VERSION,
            "desktopApiVersion": resolved_desktop_api,
        },
        "t1Plugins": t1_list,
        "t2Plugins": t2_list,
        "extraPlugins": extras,
        "desktopPlugins": desktop_list,
        "presets": presets,
    }


def _attach_desktop_sample(raw: Dict[str, Any], root: Path) -> Dict[str, Any]:
    """将仓内 sample-desktop-plugin 明确标注为 catalogSample 追加到桌面插件列表。"""
    example_path = root / "sample-desktop-plugin/src/main/resources/META-INF/plugin.json"
    if not example_path.is_file():
        return raw
    merged = dict(raw)
    existing = list(raw.get("desktopPlugins") or [])
    example = json.loads(example_path.read_text(encoding="utf-8"))
    example.update({
        "description": "仓库内的纯 JVM 桌面 JAR 示例，演示服务与导航注册；需自行打包。",
        "catalogSample": True,
        "trustTier": "official",
        "tags": ["示例", "JAR"],
        "repo": f"https://github.com/{REPO}/tree/master/sample-desktop-plugin",
    })
    existing.append(example)
    merged["desktopPlugins"] = existing
    return merged


def build_market_catalog(root: Path = Path(__file__).resolve().parents[1]) -> Dict[str, Any]:
    raw = json.loads((root / "market/index.json").read_text(encoding="utf-8"))
    raw = _attach_desktop_sample(raw, root)
    return normalize_registry_snapshot(raw, desktop_api_version=detect_desktop_api_version(root))


def sync_plugins_snapshot(
    plugins_output_path: str,
    root: Path = Path(__file__).resolve().parents[1],
) -> Optional[Dict[str, Any]]:
    """尝试从线上 registry 拉取插件快照；失败时保留现有仓内快照不中断构建。"""
    for url in REGISTRY_INDEX_URLS:
        try:
            req = urllib.request.Request(
                url,
                headers={"User-Agent": "oh-my-hita-portal-sync/1.0"},
            )
            with urllib.request.urlopen(req, timeout=20) as resp:
                raw = json.loads(resp.read().decode("utf-8"))
            if isinstance(raw, dict) and any(
                raw.get(key) for key in ("plugins", "uiPlugins", "apkPlugins", "desktopPlugins")
            ):
                raw_with_sample = _attach_desktop_sample(raw, root)
                normalized = normalize_registry_snapshot(
                    raw_with_sample,
                    desktop_api_version=detect_desktop_api_version(root),
                )
                os.makedirs(os.path.dirname(plugins_output_path), exist_ok=True)
                with open(plugins_output_path, "w", encoding="utf-8") as fp:
                    json.dump(normalized, fp, ensure_ascii=False, indent=2)
                return normalized
        except Exception:
            continue
    return None


def main() -> int:
    output_path = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_OUTPUT
    plugins_output_path = os.path.join(os.path.dirname(output_path), "plugins-data.json")
    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")

    plugins_snapshot = sync_plugins_snapshot(plugins_output_path)
    if plugins_snapshot is not None:
        summary = plugins_snapshot["summary"]
        print(
            f"generate_community_data: 已同步 {plugins_output_path} "
            f"(total={summary['total']}, t1={summary['t1Count']}, t2={summary['t2Count']}, "
            f"desktop={summary['desktopCount']}, presets={summary['presetCount']}, "
            f"desktopApi={summary['desktopApiVersion']})"
        )
    else:
        print(f"generate_community_data: 在线 registry 拉取跳过，保留现有 {plugins_output_path}")

    snapshot = build_snapshot(token, plugin_catalog=plugins_snapshot)
    os.makedirs(os.path.dirname(output_path), exist_ok=True)
    with open(output_path, "w", encoding="utf-8") as fp:
        json.dump(snapshot, fp, ensure_ascii=False, indent=2)
    print(
        f"generate_community_data: 已写入 {output_path} "
        f"(tasks={snapshot['metrics']['totalTasks']}, available={snapshot['metrics']['available']}, "
        f"contributors={len(snapshot['contributors'])}, "
        f"desktopApi={snapshot['metrics']['desktopApiVersion']})"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
