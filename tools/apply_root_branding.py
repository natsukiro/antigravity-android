#!/usr/bin/env python3
"""Idempotently apply com.agy.rt branding, isolated local ports, and -root version suffix."""

from __future__ import annotations

import argparse
import os
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent

PKG_DIRS = [
    "app/src",
    "termux-shared/src",
]
PKG_FILES = [
    "app/build.gradle",
    "tools/agy_patch.c",
    "tools/test_agy_patch.py",
]
PKG_EXTS = {".kt", ".java", ".xml", ".sh", ".c", ".py", ".gradle", ".properties"}

PORT_FILES = [
    "app/src/main/assets/agy_bridge/start_hub.sh",
    "app/src/main/java/com/termux/app/AntigravityBackgroundController.kt",
    "app/src/main/java/com/termux/app/AntigravityEngine.kt",
    "app/src/main/java/com/termux/app/AntigravityFileHelper.kt",
    "app/src/main/java/com/termux/app/AntigravityMainActivity.kt",
    "app/src/main/java/com/termux/app/LocalBridgeServer.kt",
    "app/src/main/res/values/antigravity_strings.xml",
    "app/src/test/java/com/termux/app/AntigravityCoreTest.kt",
    "app/src/test/java/com/termux/app/AntigravityV121Test.kt",
    "app/src/test/java/com/termux/app/AntigravityV130Test.kt",
]

RELEASE_REPO_FILES = [
    "app/src/main/java/com/termux/app/AntigravityEngine.kt",
    "app/src/main/java/com/termux/app/InAppUpdater.kt",
    "app/src/test/java/com/termux/app/AntigravityCoreTest.kt",
]


def read_text(path: Path) -> str:
    return path.read_text(encoding="utf-8")


def write_text(path: Path, text: str) -> bool:
    old = read_text(path)
    if old == text:
        return False
    path.write_text(text, encoding="utf-8", newline="\n")
    return True


def replace_package_id() -> None:
    targets: list[Path] = [ROOT / f for f in PKG_FILES if (ROOT / f).is_file()]
    for rel_dir in PKG_DIRS:
        base = ROOT / rel_dir
        if not base.is_dir():
            continue
        for dirpath, _, filenames in os.walk(base):
            for name in filenames:
                p = Path(dirpath) / name
                if p.suffix in PKG_EXTS or name == "xdg-open":
                    targets.append(p)

    for p in targets:
        text = read_text(p)
        if "com.agy.os" in text:
            write_text(p, text.replace("com.agy.os", "com.agy.rt"))


def replace_local_ports() -> None:
    replacements = [
        ("HUB_PORT = 4400", "HUB_PORT = 4410"),
        ("BRIDGE_PORT = 4401", "BRIDGE_PORT = 4411"),
        ("hub-port=4400", "hub-port=4410"),
        ("localhost:4400", "localhost:4410"),
        ("127.0.0.1:4400", "127.0.0.1:4410"),
        ("localhost\\\\:4400", "localhost\\\\:4410"),
        ("127\\\\.0\\\\.0\\\\.1):4400", "127\\\\.0\\\\.0\\\\.1):4410"),
        ("localhost:4401", "localhost:4411"),
        ("127.0.0.1:4401", "127.0.0.1:4411"),
        ("example.com:4400", "example.com:4410"),
        ("example.com:4401", "example.com:4411"),
        ("uri.port == 4400 || uri.port == 4401", "uri.port == 4410 || uri.port == 4411"),
        ("== 4400", "== 4410"),
        ("== 4401", "== 4411"),
        ("(4400)", "(4410)"),
    ]
    for rel in PORT_FILES:
        p = ROOT / rel
        if not p.is_file():
            continue
        text = read_text(p)
        updated = text
        for old, new in replacements:
            updated = updated.replace(old, new)
        write_text(p, updated)


def replace_release_repo(fork_slug: str) -> None:
    if not fork_slug or fork_slug == "MasterPieceZez/antigravity-android":
        return
    for rel in RELEASE_REPO_FILES:
        p = ROOT / rel
        if not p.is_file():
            continue
        text = read_text(p)
        updated = text.replace(
            "https://api.github.com/repos/MasterPieceZez/antigravity-android/releases/latest",
            f"https://api.github.com/repos/{fork_slug}/releases/latest",
        )
        updated = updated.replace(
            "https://api.github.com/repos/MasterPieceZez/antigravity-android/releases?per_page=",
            f"https://api.github.com/repos/{fork_slug}/releases?per_page=",
        )
        updated = updated.replace(
            "/MasterPieceZez/antigravity-android/releases/download/",
            f"/{fork_slug}/releases/download/",
        )
        updated = updated.replace(
            "https://github.com/MasterPieceZez/antigravity-android/releases/download/",
            f"https://github.com/{fork_slug}/releases/download/",
        )
        updated = updated.replace(
            '"https://github.com/MasterPieceZez/antigravity-android/releases"',
            f'"https://github.com/{fork_slug}/releases"',
        )
        write_text(p, updated)


def update_build_gradle(bump_root: bool, min_version_code: int) -> None:
    p = ROOT / "app/build.gradle"
    text = read_text(p)

    text = text.replace(
        'manifestPlaceholders.TERMUX_APP_NAME = "Antigravity"',
        'manifestPlaceholders.TERMUX_APP_NAME = "Antigravity Root"',
    )

    m_vc = re.search(r"(\bversionCode\s+)(\d+)", text)
    if m_vc:
        vc = int(m_vc.group(2))
        new_vc = max(vc, min_version_code)
        if bump_root:
            new_vc = max(vc + 1, min_version_code)
        text = text[: m_vc.start(2)] + str(new_vc) + text[m_vc.end(2) :]

    m_vn = re.search(r'(\bversionName\s+")([^"]+)(")', text)
    if m_vn:
        vn = m_vn.group(2)
        m_root = re.match(r"^(.*)-root\.(\d+)$", vn)
        if m_root:
            if bump_root:
                vn = f"{m_root.group(1)}-root.{int(m_root.group(2)) + 1}"
        else:
            vn = f"{vn}-root.1"
        text = text[: m_vn.start(2)] + vn + text[m_vn.end(2) :]

    write_text(p, text)


def update_strings() -> None:
    p = ROOT / "app/src/main/res/values/strings.xml"
    if p.is_file():
        text = read_text(p)
        text = text.replace(
            '<string name="antigravity_app_name">Antigravity</string>',
            '<string name="antigravity_app_name">Antigravity Root</string>',
        )
        write_text(p, text)

    phone_strings = ROOT / "app/src/main/res/values/phone_root_strings.xml"
    expected_phone_strings = (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        "<resources>\n"
        '    <string name="phone_lab_title">Atelier Android</string>\n'
        "</resources>\n"
    )
    if not phone_strings.is_file():
        phone_strings.write_text(expected_phone_strings, encoding="utf-8", newline="\n")

    theme_p = ROOT / "app/src/main/res/values/antigravity_theme.xml"
    if theme_p.is_file():
        theme_text = read_text(theme_p)
        updated_theme = theme_text.replace(
            '<string name="antigravity_app_name">Antigravity</string>',
            '<string name="antigravity_app_name">Antigravity Root</string>',
        )
        write_text(theme_p, updated_theme)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--fork", default="natsukiro/antigravity-android")
    parser.add_argument("--bump-root", action="store_true")
    parser.add_argument("--min-version-code", type=int, default=128)
    args = parser.parse_args()

    replace_package_id()
    replace_local_ports()
    replace_release_repo(args.fork)
    update_build_gradle(bump_root=args.bump_root, min_version_code=args.min_version_code)
    update_strings()


if __name__ == "__main__":
    main()
