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
from typing import Any, Dict, List, Optional


REPO = os.environ.get("GITHUB_REPOSITORY", "kajimi16/OH-MY-HITA")
API_BASE = f"https://api.github.com/repos/{REPO}"
DEFAULT_OUTPUT = os.path.join("portal", "public", "data", "community-data.json")
MIRROR_LATEST_URL = "https://ani2-ext.kajimi.cc/hita/releases/oh-my-hita-latest.apk"


def api_get(path: str, token: Optional[str]) -> Any:
    url = path if path.startswith("http") else f"{API_BASE}{path}"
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


def build_snapshot(token: Optional[str]) -> Dict[str, Any]:
    raw_issues: List[Dict[str, Any]] = []
    page = 1
    while True:
        batch = api_get(f"/issues?state=all&per_page=100&page={page}", token)
        if not batch:
            break
        raw_issues.extend(batch)
        if len(batch) < 100:
            break
        page += 1

    roadmap_issue: Optional[Dict[str, Any]] = None
    tasks: List[Dict[str, Any]] = []

    for it in raw_issues:
        if "pull_request" in it:
            continue
        title = it.get("title", "")
        if title.startswith("[路线图]") or "路线图" in title and it.get("number") == 18:
            roadmap_issue = {
                "number": it["number"],
                "title": title,
                "url": it["html_url"],
                "state": it["state"],
                "updatedAt": it.get("updated_at"),
            }
            continue

        labels = [lbl["name"] for lbl in it.get("labels", [])]
        assignees = [a["login"] for a in it.get("assignees", [])]
        sections = parse_sections(it.get("body", ""))
        module_text = sections.get("目标模块", "")
        diff_text = sections.get("推荐难度", "")
        goal_text = sections.get("任务背景与目标", "") or (it.get("body", "")[:300])
        entries_text = sections.get("涉及范围与入口文件", "") or sections.get("涉及范围与入口文件（可选）", "")
        criteria_text = sections.get("验收标准（完成定义）", "") or sections.get("验收标准", "")
        verify_text = sections.get("本地验证方式与预期结果", "")

        track = classify_track(labels, module_text, title)
        diff = classify_difficulty(labels, diff_text)
        # 赛道 D 与明确进阶任务兜底
        if track["key"] == "campus" or "P2" in title:
            diff = {"key": "advanced", "name": "进阶任务"}
        status = classify_status(it.get("state", "open"), labels, assignees)

        clean_title = re.sub(r"^\[任务\]:\s*", "", title).strip()
        tasks.append({
            "number": it["number"],
            "title": clean_title,
            "rawTitle": title,
            "url": it["html_url"],
            "commentUrl": f"{it['html_url']}#new_comment_field",
            "state": it.get("state", "open"),
            "status": status["key"],
            "statusLabel": status["name"],
            "track": track["key"],
            "trackLabel": track["name"],
            "difficulty": diff["key"],
            "difficultyLabel": diff["name"],
            "module": module_text or track["name"],
            "summary": clean_summary(goal_text),
            "goal": goal_text,
            "entries": extract_bullets(entries_text),
            "checklist": extract_bullets(criteria_text),
            "verifyCmd": extract_code_block(verify_text),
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
        })

    tasks.sort(key=lambda x: x["number"])

    # 获取最新发布版本
    latest_release = {
        "version": "0.11.0",
        "tag": "v0.11.0",
        "url": f"https://github.com/{REPO}/releases/latest",
        "mirrorUrl": MIRROR_LATEST_URL,
        "publishedAt": None,
    }
    try:
        rel = api_get("/releases/latest", token)
        tag = rel.get("tag_name", "v0.11.0")
        latest_release = {
            "version": tag.lstrip("v"),
            "tag": tag,
            "url": rel.get("html_url", latest_release["url"]),
            "mirrorUrl": MIRROR_LATEST_URL,
            "publishedAt": rel.get("published_at"),
        }
    except Exception:
        pass

    # 贡献者与已合入 PR 统计
    merged_prs_by_user: Dict[str, int] = {}
    try:
        closed_prs = api_get("/pulls?state=closed&per_page=100", token)
        for pr in closed_prs:
            if pr.get("merged_at") and pr.get("user"):
                login = pr["user"]["login"]
                merged_prs_by_user[login] = merged_prs_by_user.get(login, 0) + 1
    except Exception:
        pass

    contributors: List[Dict[str, Any]] = []
    try:
        raw_contribs = api_get("/contributors?per_page=30", token)
        for c in raw_contribs:
            if c.get("type") == "Bot":
                continue
            login = c["login"]
            contributors.append({
                "login": login,
                "avatarUrl": c.get("avatar_url", ""),
                "url": c.get("html_url", ""),
                "commits": c.get("contributions", 0),
                "mergedPrs": merged_prs_by_user.get(login, 0),
            })
    except Exception:
        pass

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

    stages = [
        {
            "id": "stage-0",
            "tag": "Stage 0",
            "title": "社区协作点火",
            "status": "进行中",
            "description": "协作流水线、隐私门禁、任务大厅与首批 16 项分级任务上线",
            "done": 1 + min(done_count, 4),
            "total": 5,
        },
        {
            "id": "stage-1",
            "tag": "Stage 1",
            "title": "0.12.0 生态闭环与跨端首秀",
            "status": "当前主线",
            "description": "registry v2 激活、official-plugins 收敛、Desktop 双端发布与课表互通",
            "done": done_count,
            "total": max(len(tasks) - 2, 1),
        },
        {
            "id": "stage-2",
            "tag": "Stage 2",
            "title": "0.13.0+ 生态放量",
            "status": "规划中",
            "description": "桌面端接入在线插件市场、一校三区整合包与更多校内 AI 数据源",
            "done": sum(1 for t in tasks if t["track"] == "campus" and t["status"] == "done"),
            "total": max(sum(1 for t in tasks if t["track"] == "campus"), 2),
        },
    ]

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
    }


def main() -> int:
    output_path = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_OUTPUT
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
    return 0


if __name__ == "__main__":
    sys.exit(main())
