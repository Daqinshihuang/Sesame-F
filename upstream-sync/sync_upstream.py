#!/usr/bin/env python3
"""Sesame-F 上游 Java 业务代码增量三方同步工具。

不做整仓 git merge，而是按上次同步基线逐 Java 文件三方合并：
entity/ 可直接采用上游；model/、hook/ 保留本地修改并自动合并；
ui/、Kotlin、Manifest、资源、构建脚本一律不自动覆盖，只列入报告。
默认遇到冲突整体中止且不修改工作区，构建成功后才推进基线。
"""
from __future__ import annotations

import argparse
import io
import json
import os
from pathlib import Path
import shlex
import subprocess
import sys
import tarfile
import tempfile
from datetime import datetime

from normalize_package import TARGET_PACKAGE, normalize_content

ROOT = Path(__file__).resolve().parent.parent
JAVA_ROOT = Path("app/src/main/java")
TARGET_ROOT = JAVA_ROOT / Path(*TARGET_PACKAGE.split("."))
STATE_FILE = ROOT / "upstream-sync" / "sync-state.json"
REPORT_DIR = ROOT / "upstream-sync" / "reports"
REMOTES = {
    "remote-m": "https://github.com/aw1y2z/Sesame-M.git",
    "remote-byff": "https://github.com/byff/Sesame-M.git",
    "remote-xu": "https://github.com/yu1989324402/Xu.git",
    "remote-gr": "https://github.com/Dragon813/Sesame-GR.git",
}


def git(args: list[str], *, check: bool = True, binary: bool = False):
    result = subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=not binary)
    if check and result.returncode != 0:
        error = result.stderr if isinstance(result.stderr, str) else result.stderr.decode()
        raise RuntimeError(f"git {' '.join(args)}\n{error.strip()}")
    return result


def git_text(args: list[str]) -> str:
    return git(args).stdout.strip()


def ensure_remote(name: str) -> None:
    current = git(["remote", "get-url", name], check=False)
    if current.returncode != 0:
        git(["remote", "add", name, REMOTES[name]])
    elif current.stdout.strip() != REMOTES[name]:
        git(["remote", "set-url", name, REMOTES[name]])


def resolve_head(remote: str, ref: str | None) -> str:
    if ref:
        return git_text(["rev-parse", f"{ref}^{{commit}}"])
    git(["remote", "set-head", remote, "--auto"], check=False)
    for candidate in (f"{remote}/main", f"{remote}/master"):
        if git(["show-ref", "--verify", "--quiet", f"refs/remotes/{candidate}"], check=False).returncode == 0:
            return git_text(["rev-parse", candidate])
    raise RuntimeError(f"无法确定 {remote} 的默认分支")


def load_snapshot(commit: str) -> dict[str, str]:
    archive = git(["archive", "--format=tar", commit, str(JAVA_ROOT)], binary=True).stdout
    with tarfile.open(fileobj=io.BytesIO(archive), mode="r:") as tar:
        members = [m for m in tar.getmembers() if m.isfile() and m.name.endswith(".java")]
        if not members:
            raise RuntimeError(f"{commit} 未包含 Java 源码")
        prefix = str(JAVA_ROOT) + "/"
        common = os.path.commonpath([os.path.dirname(m.name) for m in members])
        if not common.startswith(prefix) or common.rstrip("/") == prefix.rstrip("/"):
            raise RuntimeError(f"{commit} 无法识别唯一上游包名：{common}")
        source_package = common[len(prefix):].replace("/", ".")
        if len(source_package.split(".")) < 3:
            raise RuntimeError(f"{commit} 源码包层级异常，可能混用了多个包：{source_package}")
        snapshot: dict[str, str] = {}
        for member in members:
            relative = member.name[len(common) + 1:]
            if relative.startswith("../") or "/../" in relative:
                raise RuntimeError(f"上游包含不安全路径：{member.name}")
            handle = tar.extractfile(member)
            if handle is not None:
                snapshot[relative] = normalize_content(handle.read().decode("utf-8"), source_package)
        return snapshot


def target_path(relative: str) -> Path:
    path = (ROOT / TARGET_ROOT / relative).resolve()
    base = (ROOT / TARGET_ROOT).resolve()
    if path != base and base not in path.parents:
        raise RuntimeError(f"目标路径越界：{relative}")
    return path


def local_text(relative: str, overlay: dict[str, str | None]) -> str | None:
    if relative in overlay:
        return overlay[relative]
    path = target_path(relative)
    return path.read_text(encoding="utf-8") if path.is_file() else None


def put(overlay: dict[str, str | None], relative: str, content: str | None) -> None:
    path = target_path(relative)
    current = path.read_text(encoding="utf-8") if path.is_file() else None
    if content == current:
        overlay.pop(relative, None)
    else:
        overlay[relative] = content


def merge3(local: str, base: str, upstream: str, relative: str) -> tuple[str, int]:
    with tempfile.TemporaryDirectory(prefix="sesame-sync-") as directory:
        files = []
        for name, content in (("local", local), ("base", base), ("upstream", upstream)):
            path = Path(directory) / f"{name}.java"
            path.write_text(content, encoding="utf-8")
            files.append(str(path))
        result = subprocess.run(["git", "merge-file", "-p", *files], capture_output=True, text=True)
    if result.returncode < 0 or result.returncode == 255:
        raise RuntimeError(f"三方合并失败：{relative}\n{result.stderr.strip()}")
    return result.stdout, result.returncode


def plan(remote: str, base_commit: str, head: str, policy: str, overlay: dict[str, str | None]):
    if base_commit == head:
        return [], [], 0
    base = load_snapshot(base_commit)
    upstream = load_snapshot(head)
    conflicts: list[dict] = []
    reviewed = 0

    def resolved(relative: str) -> None:
        nonlocal reviewed
        if policy == "abort":
            return
        reviewed += 1
        conflicts.append({"remote": remote, "path": relative,
                          "reason": "按显式策略处理", "resolution": policy})

    for relative in sorted(set(base) | set(upstream)):
        before, after = base.get(relative), upstream.get(relative)
        if before == after or "ui" in Path(relative).parts:
            continue
        local = local_text(relative, overlay)
        if after is None:
            if local is None or relative.startswith("entity/") or local == before:
                put(overlay, relative, None)
            elif policy == "theirs":
                put(overlay, relative, None)
                resolved(relative)
            elif policy == "ours":
                resolved(relative)
            else:
                conflicts.append({"remote": remote, "path": relative, "reason": "上游删除但本地已修改"})
            continue
        if local == after:
            continue
        if local is None:
            if before is None or relative.startswith("entity/") or policy == "theirs":
                put(overlay, relative, after)
                if before is not None:
                    resolved(relative)
            elif policy == "ours":
                resolved(relative)
            else:
                conflicts.append({"remote": remote, "path": relative, "reason": "本地文件缺失"})
            continue
        if before is None:
            if policy == "theirs":
                put(overlay, relative, after)
                resolved(relative)
            elif policy == "ours":
                resolved(relative)
            else:
                conflicts.append({"remote": remote, "path": relative, "reason": "新增文件与本地同名"})
            continue
        if local == before or relative.startswith("entity/"):
            put(overlay, relative, after)
            continue
        merged, count = merge3(local, before, after, relative)
        if count == 0:
            put(overlay, relative, merged)
        elif policy == "theirs":
            put(overlay, relative, after)
            resolved(relative)
        elif policy == "ours":
            resolved(relative)
        else:
            conflicts.append({"remote": remote, "path": relative,
                              "reason": f"三方合并有 {count} 处冲突", "candidate": merged})
    non_java = [p for p in git_text(["diff", "--name-only", base_commit, head]).splitlines()
                if not p.endswith(".java") or "/ui/" in p]
    return conflicts, non_java, reviewed


def write_report(stamp, heads, bases, conflicts, skipped, overlay, reviewed, message) -> Path:
    REPORT_DIR.mkdir(parents=True, exist_ok=True)
    report = REPORT_DIR / f"{stamp}-sync.md"
    lines = ["# 上游同步报告", "",
             f"- 时间：{datetime.now().astimezone().isoformat(timespec='seconds')}",
             f"- 结果：{message}", f"- 待写源码：{len(overlay)} 个文件",
             f"- 显式策略处理：{reviewed} 个", "", "## 上游提交", ""]
    for remote, head in heads.items():
        lines.append(f"- `{remote}`：`{bases.get(remote, '-')}` → `{head}`")
    lines.extend(["", "## 待写源码", ""])
    lines.extend([f"- `{p}`（{'删除' if c is None else '更新'}）" for p, c in sorted(overlay.items())] or ["- 无"])
    lines.extend(["", "## 冲突与策略（默认冲突不修改工作区）", ""])
    if conflicts:
        for item in conflicts:
            suffix = "" if "resolution" not in item else (
                "；已保留本地" if item["resolution"] == "ours" else "；已采用上游")
            lines.append(f"- `{item['remote']}` `{item['path']}`：{item['reason']}{suffix}")
        if any("resolution" not in item for item in conflicts):
            lines.extend(["", "复核后可用 `--conflict=ours` 或 `--conflict=theirs` 重跑。"])
        conflict_dir = REPORT_DIR / f"{stamp}-conflicts"
        for item in conflicts:
            if "candidate" in item:
                destination = conflict_dir / item["remote"] / item["path"]
                destination.parent.mkdir(parents=True, exist_ok=True)
                destination.write_text(item["candidate"], encoding="utf-8")
        if conflict_dir.is_dir():
            lines.append(f"\n冲突候选文件：`{conflict_dir.relative_to(ROOT)}`")
    else:
        lines.append("- 无")
    lines.extend(["", "## 未自动同步的非 Java / UI / 构建文件", ""])
    listed = [f"- `{remote}` `{path}`" for remote, paths in skipped.items() for path in paths]
    lines.extend(listed or ["- 无"])
    report.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return report


def build(stamp: str) -> tuple[bool, Path]:
    REPORT_DIR.mkdir(parents=True, exist_ok=True)
    log = REPORT_DIR / f"{stamp}-build.log"
    command = ["./gradlew", os.environ.get("SYNC_GRADLE_TASK", "assembleNormalDebug"), "--no-daemon",
               *shlex.split(os.environ.get("SYNC_GRADLE_ARGS", ""))]
    with log.open("w", encoding="utf-8") as output:
        process = subprocess.Popen(command, cwd=ROOT, stdout=subprocess.PIPE,
                                   stderr=subprocess.STDOUT, text=True)
        assert process.stdout is not None
        for line in process.stdout:
            output.write(line)
            sys.stdout.write(line)
        return process.wait() == 0, log


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("remote", nargs="?", default="all", choices=["all", *REMOTES])
    parser.add_argument("--ref", help="同步到指定提交或本地引用，仅限单个 remote")
    parser.add_argument("--dry-run", action="store_true", help="只生成计划，不修改源码和基线")
    parser.add_argument("--no-build", action="store_true", help="合并后不执行 Gradle 构建")
    parser.add_argument("--init", action="store_true", help="无基线的上游先记录当前提交，不同步历史差异")
    parser.add_argument("--conflict", choices=["abort", "ours", "theirs"], default="abort")
    args = parser.parse_args()
    if args.remote == "all" and args.ref:
        parser.error("--ref 只能用于单个 remote")
    selected = list(REMOTES) if args.remote == "all" else [args.remote]
    if not args.dry_run and git(["status", "--porcelain"]).stdout.strip():
        print("工作区必须干净；请先提交或暂存改动，或使用 --dry-run。", file=sys.stderr)
        return 2

    state = json.loads(STATE_FILE.read_text(encoding="utf-8")) if STATE_FILE.is_file() else {"version": 1, "remotes": {}}
    heads, bases, skipped, conflicts = {}, {}, {}, []
    overlay: dict[str, str | None] = {}
    reviewed = 0
    initialized: list[str] = []
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    try:
        for remote in selected:
            print(f"==> 获取 {remote}")
            ensure_remote(remote)
            # 不拉 tags：多个仓库重用 v2.0.2 等同名标签，--tags 会因 would clobber 失败
            git(["fetch", remote, "--prune"])
            heads[remote] = resolve_head(remote, args.ref)
            recorded = state.get("remotes", {}).get(remote, {}).get("commit")
            if not recorded:
                if not args.init:
                    raise RuntimeError(f"{remote} 没有同步基线；确认后先用 --init 记录当前提交")
                bases[remote] = heads[remote]
                initialized.append(remote)
                continue
            bases[remote] = recorded
            new_conflicts, non_java, count = plan(remote, recorded, heads[remote], args.conflict, overlay)
            conflicts.extend(new_conflicts)
            skipped[remote] = non_java
            reviewed += count
    except (RuntimeError, UnicodeError, json.JSONDecodeError) as error:
        print(f"同步失败：{error}", file=sys.stderr)
        return 3

    if conflicts and args.conflict == "abort":
        report = write_report(stamp, heads, bases, conflicts, skipped, overlay, reviewed, "发现冲突，未修改工作区")
        print(f"发现 {len(conflicts)} 个冲突，未修改工作区。报告：{report}", file=sys.stderr)
        return 4
    if not args.dry_run:
        for relative, content in overlay.items():
            path = target_path(relative)
            if content is None:
                if path.is_file():
                    path.unlink()
            else:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(content, encoding="utf-8")
    ok, log = True, None
    if overlay and not args.dry_run and not args.no_build:
        print(f"==> 构建验证 {len(overlay)} 个变更文件")
        ok, log = build(stamp)
    if ok and not args.dry_run:
        state.setdefault("remotes", {})
        for remote in selected:
            state["remotes"][remote] = {"commit": heads[remote]}
        STATE_FILE.write_text(json.dumps(state, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if args.dry_run:
        message = "计划完成（未修改工作区）"
    elif not ok:
        message = f"构建失败，基线未更新；日志：{log}"
    elif initialized and not overlay:
        message = "已初始化 " + ", ".join(initialized)
    else:
        message = "同步完成"
    report = write_report(stamp, heads, bases, conflicts, skipped, overlay, reviewed, message)
    print(f"{message}\n报告：{report}")
    return 0 if ok else 5


if __name__ == "__main__":
    raise SystemExit(main())
