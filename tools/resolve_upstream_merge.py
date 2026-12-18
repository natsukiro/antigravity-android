#!/usr/bin/env python3
"""Auto-resolve predictable versionCode/versionName conflicts in app/build.gradle during upstream merge."""

from __future__ import annotations

import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CONFLICT_RE = re.compile(
    r"<<<<<<< [^\n]*\n(.*?)=======\n(.*?)>>>>>>> [^\n]*\n",
    re.DOTALL,
)
VERSION_LINE_RE = re.compile(r'^\s*(?:versionCode\s+\d+|versionName\s+"[^"]+")\s*$')
PERM_LINE_RE = re.compile(r'^\s*<uses-permission\b[^>]*/>\s*$')


def _is_version_only(block: str) -> bool:
    lines = [line for line in block.splitlines() if line.strip()]
    return bool(lines) and all(VERSION_LINE_RE.match(line) for line in lines)


def _resolve_version_block(ours: str, theirs: str) -> str:
    ours_vc = re.search(r"\bversionCode\s+(\d+)", ours)
    theirs_vc = re.search(r"\bversionCode\s+(\d+)", theirs)
    indent = "        "
    m_indent = re.match(r"^(\s*)", theirs or ours)
    if m_indent:
        indent = m_indent.group(1)

    lines: list[str] = []
    if ours_vc or theirs_vc:
        o_val = int(ours_vc.group(1)) if ours_vc else 0
        t_val = int(theirs_vc.group(1)) if theirs_vc else 0
        lines.append(f"{indent}versionCode {max(o_val + 1, t_val)}")

    theirs_vn = re.search(r'\bversionName\s+"([^"]+)"', theirs)
    ours_vn = re.search(r'\bversionName\s+"([^"]+)"', ours)
    vn_match = theirs_vn or ours_vn
    if vn_match:
        lines.append(f'{indent}versionName "{vn_match.group(1)}"')

    return "\n".join(lines) + "\n"


def resolve_build_gradle(path: Path) -> bool:
    if not path.is_file():
        return False
    text = path.read_text(encoding="utf-8")
    all_resolved = True

    def repl(match: re.Match[str]) -> str:
        nonlocal all_resolved
        ours, theirs = match.group(1), match.group(2)
        if _is_version_only(ours) and _is_version_only(theirs):
            return _resolve_version_block(ours, theirs)
        all_resolved = False
        return match.group(0)

    updated = CONFLICT_RE.sub(repl, text)
    if updated != text:
        path.write_text(updated, encoding="utf-8", newline="\n")
    return all_resolved and "<<<<<<< " not in updated


def _is_permission_only(block: str) -> bool:
    lines = [line for line in block.splitlines() if line.strip()]
    return bool(lines) and all(PERM_LINE_RE.match(line) for line in lines)


def resolve_manifest(path: Path) -> bool:
    if not path.is_file():
        return False
    text = path.read_text(encoding="utf-8")
    all_resolved = True

    def repl(match: re.Match[str]) -> str:
        nonlocal all_resolved
        ours, theirs = match.group(1), match.group(2)
        if _is_permission_only(ours) and _is_permission_only(theirs):
            merged: list[str] = []
            seen: set[str] = set()
            for line in ours.splitlines() + theirs.splitlines():
                key = line.strip()
                if key and key not in seen:
                    seen.add(key)
                    merged.append(line)
            return "\n".join(merged) + "\n"
        all_resolved = False
        return match.group(0)

    updated = CONFLICT_RE.sub(repl, text)
    if updated != text:
        path.write_text(updated, encoding="utf-8", newline="\n")
    return all_resolved and "<<<<<<< " not in updated


def main() -> int:
    res = subprocess.run(
        ["git", "diff", "--name-only", "--diff-filter=U"],
        cwd=ROOT,
        capture_output=True,
        text=True,
        check=True,
    )
    unmerged = [line.strip() for line in res.stdout.splitlines() if line.strip()]
    if not unmerged:
        return 0

    for rel in unmerged:
        if rel == "app/build.gradle":
            if resolve_build_gradle(ROOT / rel):
                subprocess.run(["git", "add", rel], cwd=ROOT, check=True)
        elif rel == "app/src/main/AndroidManifest.xml":
            if resolve_manifest(ROOT / rel):
                subprocess.run(["git", "add", rel], cwd=ROOT, check=True)

    res_after = subprocess.run(
        ["git", "diff", "--name-only", "--diff-filter=U"],
        cwd=ROOT,
        capture_output=True,
        text=True,
        check=True,
    )
    remaining = [line.strip() for line in res_after.stdout.splitlines() if line.strip()]
    return 0 if not remaining else 1


if __name__ == "__main__":
    sys.exit(main())
