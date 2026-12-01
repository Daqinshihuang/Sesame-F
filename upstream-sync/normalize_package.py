#!/usr/bin/env python3
"""Normalize legacy upstream packages to the isolated Sesame-F package.

Used by upstream-sync/sync-upstream.sh. This script and the automation folders
are excluded from text replacement. It is idempotent and never unlinks a file
when source and destination are the same path.
"""
from __future__ import annotations

import argparse
import os
from pathlib import Path
import shutil
import sys

TARGET_PACKAGE = "io.github.daqinshihuang.sesame"
LEGACY_PACKAGES = (
    "io.github.aw1y2z.sesame",
    "com.surexu.sesame",
    "io.github.Dragon813.sesame",
)
SOURCE_PACKAGE_ROOT = Path("app/src/main/java")
SKIP_DIRS = {
    ".git", ".gradle", ".idea", ".kotlin", "build", "captures",
    "upstream-sync", "scripts", "sign",
}
TEXT_SUFFIXES = {
    ".java", ".kt", ".kts", ".xml", ".gradle", ".properties", ".pro",
    ".txt", ".md", ".list", ".prop", ".json", ".yml", ".yaml", ".csv",
    ".html", ".css", ".js",
}
# 隔离清单需要准确保留历史包名，不能把它改写成三个目标包名。
TEXT_EXEMPT_FILES = {"docs/项目隔离改动清单.md"}
# 上游仍在使用旧 Xposed API 时，归一到本仓库的兼容层，避免编译期缺包。
XPOSED_REPLACEMENTS = {
    "de.robv.android.xposed.XposedHelpers": f"{TARGET_PACKAGE}.util.XHelpers",
    "de.robv.android.xposed.XC_MethodHook": f"{TARGET_PACKAGE}.util.compat.XC_MethodHook",
    "de.robv.android.xposed.XC_MethodReplacement": f"{TARGET_PACKAGE}.util.compat.XC_MethodReplacement",
    "de.robv.android.xposed.XposedBridge": f"{TARGET_PACKAGE}.util.compat.XposedBridge",
    "de.robv.android.xposed.callbacks.XC_LoadPackage": f"{TARGET_PACKAGE}.util.compat.XC_LoadPackage",
}


def normalize_content(text: str, source_package: str) -> str:
    """归一化内存中的上游源码，供逐文件三方合并使用。"""
    for package in dict.fromkeys((source_package, *LEGACY_PACKAGES)):
        text = text.replace(package, TARGET_PACKAGE)
        text = text.replace(package.replace(".", "/"), TARGET_PACKAGE.replace(".", "/"))
    for old, new in XPOSED_REPLACEMENTS.items():
        text = text.replace(old, new)
    return text.replace("Sesame-Fusion", "Sesame-F")


def iter_files(root: Path):
    for current, dirs, files in os.walk(root):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
        for name in files:
            yield Path(current) / name


def is_text_candidate(path: Path) -> bool:
    return path.suffix.lower() in TEXT_SUFFIXES or path.name in {
        "AndroidManifest.xml", ".gitignore", "gradlew", "gradlew.bat",
    }


def move_legacy_source_trees(root: Path, check: bool) -> tuple[list[str], list[str]]:
    moved: list[str] = []
    conflicts: list[str] = []
    target_root = root / SOURCE_PACKAGE_ROOT / Path(*TARGET_PACKAGE.split("."))
    for package in LEGACY_PACKAGES:
        legacy_root = root / SOURCE_PACKAGE_ROOT / Path(*package.split("."))
        # Hard guard: even a corrupted rule file must never delete the target tree.
        if legacy_root == target_root or not legacy_root.is_dir():
            continue
        if check:
            moved.append(f"legacy source tree: {legacy_root.relative_to(root)}")
            continue
        for source in sorted(p for p in legacy_root.rglob("*") if p.is_file()):
            relative = source.relative_to(legacy_root)
            destination = target_root / relative
            if source == destination:
                continue
            if destination.exists():
                if destination.read_bytes() == source.read_bytes():
                    source.unlink()
                    continue
                conflicts.append(
                    f"{source.relative_to(root)} -> {destination.relative_to(root)}"
                )
                continue
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.move(str(source), str(destination))
            moved.append(f"{source.relative_to(root)} -> {destination.relative_to(root)}")
        for directory in sorted(
            (p for p in legacy_root.rglob("*") if p.is_dir()),
            key=lambda p: len(p.parts), reverse=True,
        ):
            try:
                directory.rmdir()
            except OSError:
                pass
        try:
            legacy_root.rmdir()
        except OSError:
            pass
    return moved, conflicts


def normalize_text(root: Path, check: bool) -> tuple[list[str], list[str]]:
    changed: list[str] = []
    remaining: list[str] = []
    for path in iter_files(root):
        relative = str(path.relative_to(root))
        if relative in TEXT_EXEMPT_FILES or not is_text_candidate(path):
            continue
        try:
            original = path.read_text(encoding="utf-8")
        except (UnicodeDecodeError, OSError):
            continue
        updated = normalize_content(original, TARGET_PACKAGE)
        updated = updated.replace(
            f"原包名：{TARGET_PACKAGE}", "原包名：见对应上游仓库（已隔离）"
        )
        if updated != original:
            changed.append(relative)
            if not check:
                path.write_text(updated, encoding="utf-8")
        if check:
            for legacy in LEGACY_PACKAGES:
                if legacy in original or legacy.replace(".", "/") in original:
                    remaining.append(relative)
                    break
    return changed, remaining


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--project-root", type=Path, default=Path.cwd())
    parser.add_argument("--check", action="store_true", help="only report; do not modify")
    args = parser.parse_args()
    root = args.project_root.resolve()
    if not (root / "app").is_dir():
        print(f"ERROR: not an Android project root: {root}", file=sys.stderr)
        return 2
    moved, conflicts = move_legacy_source_trees(root, args.check)
    changed, remaining = normalize_text(root, args.check)
    for item in moved:
        print(f"TREE  {item}")
    for item in changed:
        print(f"TEXT  {item}")
    if conflicts:
        print("\nPackage-path collisions require manual review:", file=sys.stderr)
        for item in conflicts:
            print(f"CONFLICT  {item}", file=sys.stderr)
        return 3
    if args.check and (moved or remaining):
        print(f"Legacy package references remain: {len(remaining)} files", file=sys.stderr)
        return 1
    print(f"Package normalization complete: {TARGET_PACKAGE}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
