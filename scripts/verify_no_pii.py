#!/usr/bin/env python3
"""
OH-MY-HITA 隐私、密钥与敏感文件防泄露检查脚本。

支持三种运行模式：
  1. --diff-range <base>...<head>  CI PR 模式：仅检查变更文件路径与新增(+)行
  2. --staged                      本地提交前模式：检查 git 暂存区变更
  3. --all                         全量基线模式：检查仓库内全部已跟踪文件
"""

from __future__ import annotations

import argparse
import fnmatch
import os
import re
import subprocess
import sys
from dataclasses import dataclass
from typing import Iterable, List, Optional, Tuple


FORBIDDEN_EXACT_NAMES = {
    "local.properties",
    "release.properties",
    ".env",
}

FORBIDDEN_GLOBS = [
    "*.jks",
    "*.keystore",
    "*.p12",
    "*.pem",
    "*.key",
    "*.har",
    "*.ics",
    "hita*.db",
    "hita*.db-*",
    "*.sqlite",
    "*.sqlite3",
    "cookies*.txt",
    "cookies*.json",
]

ALLOWED_ENV_TEMPLATES = {
    ".env.example",
    ".env.template",
    ".env.sample",
}

BINARY_EXTENSIONS = {
    ".png", ".jpg", ".jpeg", ".gif", ".webp", ".ico", ".bmp", ".svg",
    ".jar", ".dex", ".apk", ".aab", ".so", ".a", ".dll", ".exe",
    ".zip", ".tar", ".gz", ".7z", ".ttf", ".otf", ".woff", ".woff2",
    ".pdf", ".mp3", ".ogg", ".wav", ".mp4", ".class",
}

SKIP_CONTENT_PREFIXES = (
    "docs/evidence/",
    "docs/baselines/",
)

SKIP_CONTENT_FILES = {
    "scripts/verify_no_pii.py",
}

TEXT_SOURCE_EXTENSIONS = {
    ".kt", ".java", ".xml", ".gradle", ".kts", ".properties", ".json",
}

RE_PRIVATE_KEY = re.compile(r"-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----")
RE_API_TOKEN = re.compile(
    r"(?:ghp_[A-Za-z0-9]{36}|github_pat_[A-Za-z0-9_]{20,}|sk-[A-Za-z0-9-]{20,}|AKIA[0-9A-Z]{16})"
)
RE_EAS_COOKIE = re.compile(
    r"(JSESSIONID|CASTGC|MOD_AUTH_CAS|wengine_vpn_ticket)\s*=\s*([A-Za-z0-9._-]{8,})"
)
RE_BEARER_TOKEN = re.compile(
    r"""Authorization["']?\s*[:=]\s*["']?Bearer\s+[A-Za-z0-9._-]{16,}"""
)
RE_LOCAL_DEV_URL = re.compile(
    r"https?://(?:10\.0\.2\.2|192\.168\.\d{1,3}\.\d{1,3})(?::\d+)?"
)
RE_CN_ID_CARD = re.compile(
    r"(?<!\d)([1-9]\d{5}(?:19|20)\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\d|3[01])\d{3}[\dXx])(?![\dXx])"
)
RE_CN_MOBILE = re.compile(r"(?<!\d)(1[3-9]\d{9})(?!\d)")
RE_HARDCODED_PASSWORD = re.compile(
    r"""(?i)(eas_?password|jwxt_?password|stu_?password|keystore_?password)\s*[:=]\s*["']([^"'\s$]{4,})["']"""
)
RE_STUDENT_ID = re.compile(
    r"""(?i)(?:studentId|student_id|stuId|xh|学号)\s*[:=]\s*["']?((?:1[89]|2[0-6])[0-9]{7,8})["']?"""
)

CN_ID_WEIGHTS = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2]
CN_ID_CHECK_MAP = "10X98765432"

DUMMY_MOBILE_NUMBERS = {
    "13800138000",
    "13900000000",
    "13800000000",
    "13000000000",
    "18888888888",
    "13333333333",
}


@dataclass
class Finding:
    rule: str
    path: str
    line_no: Optional[int]
    detail: str


def normalize_path(path: str) -> str:
    return path.replace("\\", "/").lstrip("./")


def is_valid_cn_id(value: str) -> bool:
    if len(value) != 18 or not value[:17].isdigit():
        return False
    total = sum(int(value[i]) * CN_ID_WEIGHTS[i] for i in range(17))
    expected = CN_ID_CHECK_MAP[total % 11]
    return value[17].upper() == expected


def is_dummy_mobile(value: str) -> bool:
    if value in DUMMY_MOBILE_NUMBERS:
        return True
    if len(set(value[1:])) <= 2:
        return True
    if value.endswith(("12345678", "00000000")):
        return True
    return False


def is_dummy_cookie(value: str) -> bool:
    lower = value.lower()
    return lower.startswith(("test-", "test_", "fake-", "fake_", "dummy-", "mock-", "sample-", "example-"))


def mask_value(raw: str) -> str:
    cleaned = raw.strip()
    if len(cleaned) <= 6:
        return "***"
    return f"{cleaned[:3]}***{cleaned[-2:]}"


def is_forbidden_path(rel_path: str) -> Optional[str]:
    norm = normalize_path(rel_path).lower()
    basename = norm.rsplit("/", 1)[-1]
    if basename in ALLOWED_ENV_TEMPLATES:
        return None
    if basename in FORBIDDEN_EXACT_NAMES or basename.startswith(".env."):
        return f"禁止提交敏感配置/密钥文件: {basename}"
    # 允许 .ics.txt 等合成文本夹具，仅拦截真实 .ics 文件
    if norm.endswith(".ics"):
        return "禁止提交真实 .ics 课表文件（测试夹具请使用 .ics.txt）"
    for pattern in FORBIDDEN_GLOBS:
        if pattern == "*.ics":
            continue
        if fnmatch.fnmatch(basename, pattern):
            return f"禁止提交敏感/个人数据文件（匹配 {pattern}）"
    return None


def is_binary_path(rel_path: str) -> bool:
    norm = normalize_path(rel_path).lower()
    _, ext = os.path.splitext(norm)
    return ext in BINARY_EXTENSIONS


def is_doc_or_test_path(rel_path: str) -> bool:
    norm = normalize_path(rel_path)
    lower = norm.lower()
    if (
        lower.startswith("docs/")
        or lower.startswith(".github/")
        or lower.startswith("scripts/")
        or lower in {"readme.md", "contributing.md", "agents.md", "api清单.md"}
    ):
        return True
    if "/src/test/" in lower or "/src/androidtest/" in lower or lower.endswith("test.kt") or lower.endswith("test.java"):
        return True
    return False


def should_skip_content(rel_path: str) -> bool:
    norm = normalize_path(rel_path)
    if norm in SKIP_CONTENT_FILES or is_binary_path(norm):
        return True
    return any(norm.startswith(prefix) for prefix in SKIP_CONTENT_PREFIXES)


def scan_line(rel_path: str, line_no: int, line: str) -> List[Finding]:
    if "pii-ok" in line:
        return []

    findings: List[Finding] = []
    norm = normalize_path(rel_path)
    _, ext = os.path.splitext(norm.lower())
    doc_or_test = is_doc_or_test_path(norm)

    if m := RE_PRIVATE_KEY.search(line):
        findings.append(Finding("private-key", norm, line_no, f"检测到私钥头: {mask_value(m.group(0))}"))

    if m := RE_API_TOKEN.search(line):
        findings.append(Finding("api-token", norm, line_no, f"检测到疑似 Token/密钥: {mask_value(m.group(0))}"))

    if m := RE_EAS_COOKIE.search(line):
        if not is_dummy_cookie(m.group(2)):
            findings.append(Finding("eas-cookie", norm, line_no, f"检测到教务 Cookie 凭据 ({m.group(1)}={mask_value(m.group(0))})"))

    if m := RE_BEARER_TOKEN.search(line):
        findings.append(Finding("bearer-token", norm, line_no, f"检测到硬编码 Bearer Token: {mask_value(m.group(0))}"))

    if m := RE_HARDCODED_PASSWORD.search(line):
        findings.append(Finding("hardcoded-password", norm, line_no, f"检测到硬编码密码字段 {m.group(1)}: {mask_value(m.group(2))}"))

    for m in RE_CN_ID_CARD.finditer(line):
        candidate = m.group(1)
        if is_valid_cn_id(candidate):
            findings.append(Finding("cn-id-card", norm, line_no, f"检测到有效校验位的身份证号: {mask_value(candidate)}"))

    if not doc_or_test:
        for m in RE_CN_MOBILE.finditer(line):
            candidate = m.group(1)
            if not is_dummy_mobile(candidate):
                findings.append(Finding("cn-mobile", norm, line_no, f"检测到疑似个人手机号: {mask_value(candidate)}"))

        if m := RE_STUDENT_ID.search(line):
            findings.append(Finding("student-id-literal", norm, line_no, f"检测到疑似真实学号字面量: {mask_value(m.group(1))}"))

        if ext in TEXT_SOURCE_EXTENSIONS:
            if m := RE_LOCAL_DEV_URL.search(line):
                findings.append(
                    Finding(
                        "hardcoded-local-dev-url",
                        norm,
                        line_no,
                        f"检测到硬编码本地联调地址 {m.group(0)}（请改用 -PhoaBaseUrl / -PpluginIndexUrl 参数注入）",
                    )
                )

    return findings


def run_git(args: List[str]) -> str:
    cmd = ["git", "-c", "core.quotepath=false"] + args
    proc = subprocess.run(cmd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if proc.returncode != 0:
        raise RuntimeError(f"git {' '.join(args)} 失败 (code={proc.returncode}): {proc.stderr.strip()}")
    return proc.stdout


def scan_diff(diff_args: List[str]) -> List[Finding]:
    findings: List[Finding] = []

    name_status = run_git(["diff", "--name-status", "--diff-filter=ACMR"] + diff_args)
    changed_paths: List[str] = []
    for row in name_status.splitlines():
        if not row.strip():
            continue
        parts = row.split("\t")
        path = parts[-1]
        changed_paths.append(path)
        if reason := is_forbidden_path(path):
            findings.append(Finding("forbidden-file", normalize_path(path), None, reason))

    if not changed_paths:
        return findings

    patch_text = run_git(["diff", "-U0", "--no-color", "--diff-filter=ACMR"] + diff_args)
    current_file: Optional[str] = None
    current_line = 0
    hunk_re = re.compile(r"^@@ -\d+(?:,\d+)? \+(\d+)(?:,\d+)? @@")

    for raw_line in patch_text.splitlines():
        if raw_line.startswith("+++ b/"):
            current_file = raw_line[6:]
            continue
        if raw_line.startswith("+++ "):
            current_file = None
            continue
        if raw_line.startswith("@@ "):
            if m := hunk_re.match(raw_line):
                current_line = int(m.group(1))
            continue
        if raw_line.startswith("+") and not raw_line.startswith("+++"):
            if current_file and not should_skip_content(current_file):
                findings.extend(scan_line(current_file, current_line, raw_line[1:]))
            current_line += 1

    return findings


def scan_all_tracked() -> List[Finding]:
    findings: List[Finding] = []
    tracked = run_git(["ls-files"]).splitlines()
    for rel_path in tracked:
        if not rel_path.strip():
            continue
        if reason := is_forbidden_path(rel_path):
            findings.append(Finding("forbidden-file", normalize_path(rel_path), None, reason))
            continue
        if should_skip_content(rel_path) or not os.path.isfile(rel_path):
            continue
        with open(rel_path, "r", encoding="utf-8", errors="replace") as fp:
            for idx, line in enumerate(fp, start=1):
                findings.extend(scan_line(rel_path, idx, line.rstrip("\r\n")))
    return findings


def main(argv: Optional[Iterable[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="OH-MY-HITA 隐私、密钥与敏感文件扫描器")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--diff-range", help="扫描指定 git diff 范围，例如 origin/master...HEAD")
    group.add_argument("--staged", action="store_true", help="扫描 git 暂存区变更")
    group.add_argument("--all", action="store_true", help="扫描全部已跟踪文件")
    args = parser.parse_args(list(argv) if argv is not None else None)

    if args.diff_range:
        findings = scan_diff([args.diff_range])
    elif args.staged:
        findings = scan_diff(["--cached"])
    else:
        findings = scan_all_tracked()

    if not findings:
        print("verify_no_pii: OK (未发现敏感文件或个人隐私泄露)")
        return 0

    print(f"verify_no_pii: 发现 {len(findings)} 处疑似隐私/密钥/敏感文件风险：", file=sys.stderr)
    for item in findings:
        loc = f"{item.path}:{item.line_no}" if item.line_no is not None else item.path
        print(f"  - [{item.rule}] {loc} -> {item.detail}", file=sys.stderr)
    print("提示：若为非真实数据的合成测试夹具，可在对应行末尾添加 `pii-ok` 注释豁免。", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
