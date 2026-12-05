#!/usr/bin/env python3
"""
从 GitHub REST API 拉取仓库贡献者并生成内嵌 Base64 头像的贡献者墙 SVG
（默认输出至 portal/public/contributors.svg，随 GitHub Pages 一并发布）。
"""

from __future__ import annotations

import argparse
import base64
import hashlib
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Sequence, Tuple
from xml.sax.saxutils import escape as xml_escape


DEFAULT_REPO = "kajimi16/OH-MY-HITA"
DEFAULT_OUTPUT = os.path.join("portal", "public", "contributors.svg")
DEFAULT_COLUMNS = 12
DEFAULT_AVATAR_SIZE = 64
DEFAULT_GAP = 12
MAX_PAGES = 10
PER_PAGE = 100
USER_AGENT = "oh-my-hita-contributors-bot"

FALLBACK_PALETTE: Tuple[str, ...] = (
    "#2563eb",
    "#059669",
    "#d97706",
    "#7c3aed",
    "#db2777",
    "#0891b2",
    "#dc2626",
    "#4f46e5",
)


def _xml_attr(value: str) -> str:
    return xml_escape(value, {'"': "&quot;", "'": "&apos;"})


def _xml_text(value: str) -> str:
    return xml_escape(value)


def _format_num(value: float) -> str:
    if float(value).is_integer():
        return str(int(value))
    return f"{value:.2f}".rstrip("0").rstrip(".")


def detect_image_mime(data: bytes, content_type: Optional[str] = None) -> Optional[str]:
    """根据魔数或 Content-Type 检测图片 MIME 类型；非图片数据返回 None。"""
    if not data:
        return None
    if data.startswith(b"\x89PNG\r\n\x1a\n") or data.startswith(b"\x89PNG"):
        return "image/png"
    if data.startswith(b"\xff\xd8\xff"):
        return "image/jpeg"
    if len(data) >= 12 and data[:4] == b"RIFF" and data[8:12] == b"WEBP":
        return "image/webp"
    if data.startswith((b"GIF87a", b"GIF89a")):
        return "image/gif"

    if content_type:
        mime = content_type.split(";", 1)[0].strip().lower()
        if mime.startswith("image/") and mime != "image/svg+xml":
            return mime
    return None


def deterministic_color(login: str) -> str:
    """根据用户名生成稳定的占位背景色。"""
    digest = hashlib.sha256(login.lower().encode("utf-8")).digest()
    return FALLBACK_PALETTE[digest[0] % len(FALLBACK_PALETTE)]


def _build_github_headers(token: Optional[str] = None) -> Dict[str, str]:
    headers = {
        "Accept": "application/vnd.github+json",
        "User-Agent": USER_AGENT,
        "X-GitHub-Api-Version": "2022-11-28",
    }
    if token:
        headers["Authorization"] = f"Bearer {token}"
    return headers


def fetch_json(url: str, token: Optional[str] = None, timeout: int = 30) -> Any:
    req = urllib.request.Request(url, headers=_build_github_headers(token))
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def fetch_bytes(url: str, timeout: int = 20) -> Tuple[bytes, Optional[str]]:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        content_type = resp.headers.get("Content-Type") if resp.headers else None
        return resp.read(), content_type


def fetch_contributors(
    repo: str,
    token: Optional[str] = None,
    max_pages: int = MAX_PAGES,
    fetcher: Optional[Callable[[str, Optional[str]], Any]] = None,
) -> List[Dict[str, Any]]:
    """分页请求 GitHub Contributors API，过滤机器人、按小写 login 去重并排序。"""
    get_json = fetcher or fetch_json
    deduped: Dict[str, Dict[str, Any]] = {}

    for page in range(1, max_pages + 1):
        url = (
            f"https://api.github.com/repos/{repo}/contributors"
            f"?per_page={PER_PAGE}&page={page}"
        )
        payload = get_json(url, token)
        if not isinstance(payload, list) or not payload:
            break

        for entry in payload:
            if not isinstance(entry, dict):
                continue
            login = str(entry.get("login") or "").strip()
            if not login:
                continue
            if entry.get("type") != "User" or login.lower().endswith("[bot]"):
                continue

            contributions = int(entry.get("contributions") or 0)
            key = login.lower()
            existing = deduped.get(key)
            if existing is None or contributions > existing["contributions"]:
                deduped[key] = {
                    "id": entry.get("id"),
                    "login": login,
                    "contributions": contributions,
                    "avatar_url": str(entry.get("avatar_url") or "").strip(),
                }

        if len(payload) < PER_PAGE:
            break

    return sorted(deduped.values(), key=lambda item: (-item["contributions"], item["login"].lower()))


def resolve_avatar_url(contributor: Dict[str, Any]) -> str:
    user_id = contributor.get("id")
    if user_id is not None and str(user_id).strip() != "":
        return f"https://avatars.githubusercontent.com/u/{user_id}?s=128&v=4"
    return str(contributor.get("avatar_url") or "").strip()


def fetch_avatar_data_uri(
    contributor: Dict[str, Any],
    downloader: Optional[Callable[[str], Tuple[bytes, Optional[str]]]] = None,
) -> Optional[str]:
    """下载头像并编码为 data:<mime>;base64,...；失败时返回 None 以触发占位降级。"""
    url = resolve_avatar_url(contributor)
    if not url:
        return None
    get_bytes = downloader or fetch_bytes
    try:
        raw_bytes, content_type = get_bytes(url)
    except (urllib.error.URLError, urllib.error.HTTPError, TimeoutError, OSError, ValueError):
        return None

    mime = detect_image_mime(raw_bytes, content_type)
    if not mime:
        return None
    encoded = base64.b64encode(raw_bytes).decode("ascii")
    return f"data:{mime};base64,{encoded}"


def render_contributors_svg(
    contributors: Sequence[Dict[str, Any]],
    columns: int = DEFAULT_COLUMNS,
    avatar_size: int = DEFAULT_AVATAR_SIZE,
    gap: int = DEFAULT_GAP,
    avatar_fetcher: Optional[Callable[[Dict[str, Any]], Optional[str]]] = None,
) -> str:
    """将贡献者列表渲染为严格合法的 SVG XML 字符串。"""
    if columns < 1:
        raise ValueError("columns must be >= 1")
    if avatar_size < 1:
        raise ValueError("avatar_size must be >= 1")
    if gap < 0:
        raise ValueError("gap must be >= 0")

    count = len(contributors)
    if count == 0:
        return (
            '<svg xmlns="http://www.w3.org/2000/svg" '
            'width="0" height="0" viewBox="0 0 0 0" '
            'role="img" aria-label="Contributors" />\n'
        )

    actual_cols = min(columns, count)
    actual_rows = (count + columns - 1) // columns
    width = actual_cols * avatar_size + max(0, actual_cols - 1) * gap
    height = actual_rows * avatar_size + max(0, actual_rows - 1) * gap
    radius = avatar_size / 2.0
    stroke_radius = max(0.5, radius - 0.75)
    font_size = max(10, round(avatar_size * 0.42))

    get_avatar = avatar_fetcher or (lambda item: fetch_avatar_data_uri(item))

    defs_lines: List[str] = []
    item_lines: List[str] = []

    for idx, contributor in enumerate(contributors):
        row = idx // columns
        col = idx % columns
        x = col * (avatar_size + gap)
        y = row * (avatar_size + gap)
        cx = x + radius
        cy = y + radius

        login = str(contributor.get("login") or "").strip()
        contributions = int(contributor.get("contributions") or 0)
        escaped_login = _xml_text(login)
        safe_url_login = urllib.parse.quote(login, safe="-._~")
        profile_href = _xml_attr(f"https://github.com/{safe_url_login}")

        cx_str = _format_num(cx)
        cy_str = _format_num(cy)
        r_str = _format_num(radius)
        stroke_r_str = _format_num(stroke_radius)

        defs_lines.append(
            f'    <clipPath id="c-{idx}"><circle cx="{cx_str}" cy="{cy_str}" r="{r_str}" /></clipPath>'
        )

        data_uri = contributor.get("data_uri")
        if data_uri is None:
            data_uri = get_avatar(contributor)

        if data_uri:
            body_el = (
                f'    <image x="{x}" y="{y}" width="{avatar_size}" height="{avatar_size}" '
                f'href="{_xml_attr(data_uri)}" clip-path="url(#c-{idx})" '
                f'preserveAspectRatio="xMidYMid slice" />'
            )
        else:
            initial = _xml_text(login[0].upper() if login else "?")
            bg_color = deterministic_color(login)
            body_el = (
                f'    <circle cx="{cx_str}" cy="{cy_str}" r="{r_str}" fill="{bg_color}" />\n'
                f'    <text x="{cx_str}" y="{cy_str}" text-anchor="middle" '
                f'dominant-baseline="central" fill="#ffffff" '
                f'font-family="-apple-system,BlinkMacSystemFont,Segoe UI,Helvetica,Arial,sans-serif" '
                f'font-size="{font_size}" font-weight="600">{initial}</text>'
            )

        border_el = (
            f'    <circle cx="{cx_str}" cy="{cy_str}" r="{stroke_r_str}" '
            f'fill="none" stroke="rgba(128,128,128,0.28)" stroke-width="1.5" />'
        )

        item_lines.append(
            f'  <a href="{profile_href}" target="_blank" rel="noopener noreferrer">\n'
            f'    <title>{escaped_login} ({contributions})</title>\n'
            f'{body_el}\n'
            f'{border_el}\n'
            f'  </a>'
        )

    lines = [
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" '
        f'viewBox="0 0 {width} {height}" role="img" aria-label="Contributors">',
        "  <defs>",
        *defs_lines,
        "  </defs>",
        *item_lines,
        "</svg>",
        "",
    ]
    return "\n".join(lines)


def build_contributors_svg(
    repo: str,
    output_path: Path,
    columns: int = DEFAULT_COLUMNS,
    avatar_size: int = DEFAULT_AVATAR_SIZE,
    gap: int = DEFAULT_GAP,
    token: Optional[str] = None,
) -> int:
    contributors = fetch_contributors(repo=repo, token=token)
    svg_content = render_contributors_svg(
        contributors,
        columns=columns,
        avatar_size=avatar_size,
        gap=gap,
    )
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(svg_content, encoding="utf-8")
    return len(contributors)


def parse_args(argv: Optional[Sequence[str]] = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="Generate self-hosted contributors SVG with embedded base64 avatars."
    )
    parser.add_argument(
        "--repo",
        default=os.environ.get("GITHUB_REPOSITORY", DEFAULT_REPO),
        help="Target GitHub repository in owner/name format.",
    )
    parser.add_argument(
        "--output",
        default=DEFAULT_OUTPUT,
        help="Output SVG file path.",
    )
    parser.add_argument(
        "--columns",
        type=int,
        default=DEFAULT_COLUMNS,
        help="Maximum number of avatars per row.",
    )
    parser.add_argument(
        "--avatar-size",
        type=int,
        default=DEFAULT_AVATAR_SIZE,
        help="Avatar diameter in pixels.",
    )
    parser.add_argument(
        "--gap",
        type=int,
        default=DEFAULT_GAP,
        help="Spacing between avatars in pixels.",
    )
    return parser.parse_args(argv)


def main(argv: Optional[Sequence[str]] = None) -> int:
    args = parse_args(argv)
    token = os.environ.get("GITHUB_TOKEN")
    count = build_contributors_svg(
        repo=args.repo,
        output_path=Path(args.output),
        columns=args.columns,
        avatar_size=args.avatar_size,
        gap=args.gap,
        token=token,
    )
    print(f"Generated {args.output} with {count} contributor(s) from {args.repo}.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
