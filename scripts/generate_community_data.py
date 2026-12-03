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
REGISTRY_INDEX_URLS = (
    "https://raw.githubusercontent.com/oh-my-hita/registry/main/registry/index.json",
    "https://raw.githubusercontent.com/oh-my-hita/registry/master/registry/index.json",
)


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


def classify_track(labels: List[str], module_text: str, title: str) -> Dict[str, str]:
    joined = " ".join(labels) + " " + module_text + " " + title
    if "本部" in title or "威海" in title or "独立仓" in joined or "外部独立插件" in module_text:
        return {"key": "campus", "name": "一校三区扩圈"}
    if "模块: 桌面端" in labels or "类型: 桌面端" in labels or "desktop-" in joined.lower() or "桌面端" in module_text:
        return {"key": "desktop", "name": "Compose Desktop"}
    if "模块: 工程CI" in labels or "tools/plugin-manifest" in joined or "official-plugins" in joined or "runtimeOnly" in joined:
        return {"key": "tooling", "name": "工具链与工程"}
    return {"key": "android", "name": "Android 宿主与 AI"}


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

    track = classify_track(labels, module_text, title)
    diff = classify_difficulty(labels, diff_text)
    if track["key"] == "campus" or "P2" in title:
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
    # 用户反馈 Bug 不计入 0.12.0 路线图 Stage 分母，以免临时 Bug 冲垮里程碑进度条
    planned = [t for t in tasks if t.get("kind") != "bug"]
    planned_done = sum(1 for t in planned if t["status"] == "done")
    campus_planned = [t for t in planned if t["track"] == "campus"]
    return [
        {
            "id": "stage-0",
            "tag": "Stage 0",
            "title": "社区协作点火",
            "status": "进行中",
            "description": "协作流水线、隐私门禁、任务大厅与首批 16 项分级任务上线",
            "done": 1 + min(planned_done, 4),
            "total": 5,
        },
        {
            "id": "stage-1",
            "tag": "Stage 1",
            "title": "0.12.0 生态闭环与跨端首秀",
            "status": "当前主线",
            "description": "registry v2 激活、official-plugins 收敛、Desktop 双端发布与课表互通",
            "done": planned_done,
            "total": max(len(planned) - 2, 1),
        },
        {
            "id": "stage-2",
            "tag": "Stage 2",
            "title": "0.13.0+ 生态放量",
            "status": "规划中",
            "description": "桌面端接入在线插件市场、一校三区整合包与更多校内 AI 数据源",
            "done": sum(1 for t in campus_planned if t["status"] == "done"),
            "total": max(len(campus_planned), 2),
        },
    ]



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


def build_snapshot(token: Optional[str]) -> Dict[str, Any]:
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
    track_meta = [
        ("android", "赛道 A · Android 宿主与 AI", "体验修复、诊断可视化、AI 工具与依赖事务"),
        ("desktop", "赛道 B · Compose Desktop", "纯 JVM 跨端课表、Windows 适配、双端 CI 与数据互通"),
        ("tooling", "赛道 C · 插件工具链与工程", "Python 清单校验 CLI、官方插件 Monorepo 与宿主减重"),
        ("campus", "赛道 D · 一校三区扩圈", "哈工大本部 / 威海教务独立插件招募"),
    ]
    tracks_summary = []
    for key, name, desc in track_meta:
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
        "metrics": {
            "totalTasks": len(tasks),
            "available": available_count,
            "claimed": claimed_count,
            "done": done_count,
            "goodFirstAvailable": sum(
                1 for t in tasks if t["status"] == "available" and t["difficulty"] == "good-first"
            ),
            "hostApiVersion": 15,
            "desktopApiVersion": 1,
        },
        "stages": stages,
        "tracks": tracks_summary,
        "tasks": tasks,
        "contributors": contributors,
        "pluginCatalog": build_market_catalog(),
    }


def normalize_registry_snapshot(raw: Dict[str, Any]) -> Dict[str, Any]:
    """Project local/remote v1 and v2 indexes onto the same public catalog."""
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
            artefact = item.get("artifact")
            size = artefact.get("size") if isinstance(artefact, dict) else None
            dependencies = item.get("dependencies") or []
            repo = item.get("repo") or ""
            by_key.setdefault((platform, item["id"]), {
                "id": item["id"],
                "name": item.get("name") or item["id"],
                "version": str(item.get("version") or current.get("version") or ""),
                "description": item.get("description") or "",
                "type": plugin_type,
                "tier": tier,
                "platform": platform,
                "source": "sample" if item.get("catalogSample") else "registry",
                "minHostApi": item.get("minHostApi") or item.get("requiresApi") or item.get("apiVersion"),
                "requiresApi": item.get("requiresApi") or item.get("apiVersion"),
                "composeVersion": item.get("composeVersion") or None,
                "size": size or item.get("size") or 0,
                "tags": item.get("tags") or [],
                "provides": item.get("provides") or item.get("capabilities") or [],
                "dependencies": [dep for dep in dependencies if isinstance(dep, dict)],
                "mainTabs": item.get("mainTabs") or [],
                "repo": repo if isinstance(repo, str) and repo.startswith("https://") else "",
                "author": item.get("author") or "OH-MY-HITA",
            })

    all_plugins = list(by_key.values())
    t1_list = [p for p in all_plugins if p["tier"] == "T1"]
    t2_list = [p for p in all_plugins if p["tier"] == "T2"]
    extras = [p for p in all_plugins if p["tier"] not in {"T1", "T2"}]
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
    return {
        "generatedAt": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "registryRepo": "oh-my-hita/registry",
        "officialPluginsRepo": "oh-my-hita/official-plugins",
        "summary": {
            "total": len(all_plugins),
            "t1Count": len(t1_list),
            "t2Count": len(t2_list),
            "t3Count": sum(p["tier"] == "T3" for p in extras),
            "desktopCount": sum(p["platform"] == "desktop" for p in all_plugins),
            "presetCount": len(presets),
            "hostApiVersion": 15,
            "desktopApiVersion": 1,
        },
        "t1Plugins": t1_list,
        "t2Plugins": t2_list,
        "extraPlugins": extras,
        "presets": presets,
    }


def build_market_catalog(root: Path = Path(__file__).resolve().parents[1]) -> Dict[str, Any]:
    raw = json.loads((root / "market/index.json").read_text(encoding="utf-8"))
    # Desktop distribution hasn't been published in the market yet. List the
    # checked-in example separately and never imply it is an installable release.
    example_path = root / "sample-desktop-plugin/src/main/resources/META-INF/plugin.json"
    if example_path.is_file():
        example = json.loads(example_path.read_text(encoding="utf-8"))
        example.update({
            "description": "仓库内的纯 JVM 桌面 JAR 示例，演示服务与导航注册；需自行打包。",
            "catalogSample": True,
            "tags": ["示例", "JAR"],
            "repo": f"https://github.com/{REPO}/tree/master/sample-desktop-plugin",
        })
        raw["desktopPlugins"] = [*(raw.get("desktopPlugins") or []), example]
    return normalize_registry_snapshot(raw)


def sync_plugins_snapshot(plugins_output_path: str) -> Optional[Dict[str, Any]]:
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
                normalized = normalize_registry_snapshot(raw)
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
    snapshot = build_snapshot(token)
    os.makedirs(os.path.dirname(output_path), exist_ok=True)
    with open(output_path, "w", encoding="utf-8") as fp:
        json.dump(snapshot, fp, ensure_ascii=False, indent=2)
    print(
        f"generate_community_data: 已写入 {output_path} "
        f"(tasks={snapshot['metrics']['totalTasks']}, available={snapshot['metrics']['available']}, "
        f"contributors={len(snapshot['contributors'])})"
    )

    plugins_snapshot = sync_plugins_snapshot(plugins_output_path)
    if plugins_snapshot is not None:
        summary = plugins_snapshot["summary"]
        print(
            f"generate_community_data: 已同步 {plugins_output_path} "
            f"(total={summary['total']}, t1={summary['t1Count']}, t2={summary['t2Count']}, presets={summary['presetCount']})"
        )
    else:
        print(f"generate_community_data: 在线 registry 拉取跳过，保留现有 {plugins_output_path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
