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
import re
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
                content = normalize_content(handle.read().decode("utf-8"), source_package)
                # 加载即归一上游日志风格：把 Log.error + Log.printStackTrace 配对
                # 收敛为 F 约定的 Log.err。这样 entity/ 纯覆盖、干净合并与冲突消解
                # 三条写出路径拿到的都是归一后的上游内容，避免同步后再次人工批量
                # 修正日志风格回退。canonical_log 幂等，对已归一的本地内容无副作用。
                snapshot[relative] = canonical_log(content)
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


# ---------------------------------------------------------------------------
# 日志风格冲突自动消解
#
# Sesame-F 把成对的 Log.i/Log.error + Log.printStackTrace 收敛成单次
# Log.err(tag, msg, t)；上游 GR 在新版本里把它们改成了 Log.error +
# Log.printStackTrace。两边都从同一段旧代码改起，于是同一区域必然冲突，
# 但语义完全等价。归一两侧后若相等，就保留本地写法，避免成百上千个
# 伪冲突拖慢合并。
# ---------------------------------------------------------------------------

def _extract_args(text: str, open_paren_idx: int) -> tuple[str, int]:
    """text[open_paren_idx]=='('，返回 (括号内文本, 闭括号后下标)。"""
    depth = 0
    in_str: str | None = None
    escape = False
    i = open_paren_idx
    while i < len(text):
        c = text[i]
        if in_str:
            if escape:
                escape = False
            elif c == "\\":
                escape = True
            elif c == in_str:
                in_str = None
        else:
            if c in "\"'":
                in_str = c
            elif c == "(":
                depth += 1
            elif c == ")":
                depth -= 1
                if depth == 0:
                    return text[open_paren_idx + 1:i], i + 1
        i += 1
    raise ValueError("括号不匹配")


def _top_commas(args: str) -> list[str]:
    parts: list[str] = []
    cur: list[str] = []
    depth = 0
    in_str: str | None = None
    escape = False
    for c in args:
        if in_str:
            cur.append(c)
            if escape:
                escape = False
            elif c == "\\":
                escape = True
            elif c == in_str:
                in_str = None
        else:
            if c in "\"'":
                in_str = c
                cur.append(c)
            elif c == "(":
                depth += 1
                cur.append(c)
            elif c == ")":
                depth -= 1
                cur.append(c)
            elif c == "," and depth == 0:
                parts.append("".join(cur).strip())
                cur = []
            else:
                cur.append(c)
    parts.append("".join(cur).strip())
    return parts


def canonical_log(text: str) -> str:
    """把 Log.error(tag,msg); Log.printStackTrace(tag,t); 归一为 Log.err(tag,msg,t);。"""
    out: list[str] = []
    i = 0
    n = len(text)
    while i < n:
        idx = text.find("Log.error(", i)
        if idx == -1:
            out.append(text[i:])
            break
        out.append(text[i:idx])
        try:
            args1, end1 = _extract_args(text, idx + len("Log.error"))
        except ValueError:
            out.append("Log.error(")
            i = idx + len("Log.error")
            continue
        j = end1
        while j < n and text[j] in " \t\r\n":
            j += 1
        if j < n and text[j] == ";":
            j += 1
        while j < n and text[j] in " \t\r\n":
            j += 1
        if text.startswith("Log.printStackTrace(", j):
            try:
                args2, end2 = _extract_args(text, j + len("Log.printStackTrace"))
            except ValueError:
                out.append(text[idx:end1])
                i = end1
                continue
            p1 = _top_commas(args1)
            p2 = _top_commas(args2)
            if len(p1) >= 2 and len(p2) >= 2 and p1[0] == p2[0]:
                out.append(f"Log.err({p1[0]}, {p1[1]}, {p2[1]});")
                k = end2
                while k < n and text[k] in " \t\r\n":
                    k += 1
                if k < n and text[k] == ";":
                    k += 1
                i = k
                continue
        out.append(text[idx:end1])
        i = end1
    return "".join(out)


def _ws_norm(text: str) -> str:
    return re.sub(r"\s+", " ", text).strip()


def _style_equivalent(local_text: str, upstream_text: str) -> bool:
    return _ws_norm(canonical_log(local_text)) == _ws_norm(canonical_log(upstream_text))


def resolve_style_conflicts(merged: str) -> tuple[str, int]:
    """消解 merge-file 输出中"两侧只是日志写法不同"的冲突块，返回 (结果文本, 剩余冲突数)。"""
    lines = merged.splitlines(keepends=True)
    result: list[str] = []
    remaining = 0
    i = 0
    while i < len(lines):
        if lines[i].startswith("<<<<<<<"):
            local: list[str] = []
            up: list[str] = []
            i += 1
            while i < len(lines) and not lines[i].startswith("======="):
                local.append(lines[i])
                i += 1
            i += 1  # =======
            while i < len(lines) and not lines[i].startswith(">>>>>>>"):
                up.append(lines[i])
                i += 1
            i += 1  # >>>>>>>
            if _style_equivalent("".join(local), "".join(up)):
                result.extend(local)  # 保留本地（Sesame-F）写法
            else:
                result.append("<<<<<<< local\n")
                result.extend(local)
                result.append("=======\n")
                result.extend(up)
                result.append(">>>>>>> upstream\n")
                remaining += 1
        else:
            result.append(lines[i])
            i += 1
    return "".join(result), remaining


# ---------------------------------------------------------------------------
# 日志严重度恢复
#
# 上游常把 Sesame-F 用于预期路径的 Log.i / Log.record / Log.debug 等升级为
# Log.error，造成运行日志噪音。合并后若能在本地（F）版本中找到"参数归一后
# 完全一致、仅日志级别不同"的调用，就把结果中的 Log.error 还原为本地原级
# 别。只改级别记号，不动参数与上游逻辑；基数不一致或级别有歧义时跳过，交
# 由人工复核。
# ---------------------------------------------------------------------------

_LOG_CALL_RE = re.compile(r"Log\.(error|err|i|d|w|v|debug|record|info|warn)\s*\(")
_LOW_LEVELS = {"i", "d", "w", "v", "debug", "record", "info", "warn", "err"}


def _iter_log_calls(text: str):
    for match in _LOG_CALL_RE.finditer(text):
        try:
            args, _end = _extract_args(text, match.end() - 1)
        except ValueError:
            continue
        yield match.group(1), args, match.start(1), match.end(1)


def _norm_args(args: str) -> str:
    return re.sub(r"\s+", " ", args).strip()


def restore_severity(local: str, content: str) -> tuple[str, int]:
    """把 content 中被上游升级为 Log.error 的调用还原为 local 的原级别。

    返回 (新文本, 恢复处数)。仅当 local 中存在"参数归一后完全相同、级别唯
    一且非 error"的调用，且 content 中 Log.error 数量与 local 该低级别调用
    数量一致时才恢复，避免误伤上游新增的错误日志。
    """
    from collections import Counter

    local_levels: dict[str, set] = {}
    local_counts: dict[str, Counter] = {}
    for level, args, _s, _e in _iter_log_calls(local):
        key = _norm_args(args)
        local_levels.setdefault(key, set()).add(level)
        local_counts.setdefault(key, Counter())[level] += 1

    content_calls = list(_iter_log_calls(content))
    content_err_counts: Counter = Counter()
    for level, args, _s, _e in content_calls:
        if level == "error":
            content_err_counts[_norm_args(args)] += 1

    restorable: dict[str, str] = {}
    for key, levels in local_levels.items():
        low = levels & _LOW_LEVELS
        if not low or "error" in levels or len(low) != 1:
            continue
        low_lvl = next(iter(low))
        if content_err_counts.get(key, 0) == local_counts[key][low_lvl]:
            restorable[key] = low_lvl

    if not restorable:
        return content, 0

    chars = list(content)
    restored = 0
    for level, args, lev_start, lev_end in reversed(content_calls):
        if level != "error":
            continue
        target = restorable.get(_norm_args(args))
        if target is None:
            continue
        chars[lev_start:lev_end] = list(target)
        restored += 1
    return "".join(chars), restored


def plan(remote: str, base_commit: str, head: str, policy: str, overlay: dict[str, str | None],
         style_resolve: bool, severity_restore: bool):
    if base_commit == head:
        return [], [], 0, 0, 0
    base = load_snapshot(base_commit)
    upstream = load_snapshot(head)
    conflicts: list[dict] = []
    reviewed = 0
    style_resolved = 0
    severity_restored = 0

    def resolved(relative: str) -> None:
        nonlocal reviewed
        if policy == "abort":
            return
        reviewed += 1
        conflicts.append({"remote": remote, "path": relative,
                          "reason": "按显式策略处理", "resolution": policy})

    def emit(relative: str, local_ref, content) -> None:
        """写入 overlay；若启用且存在本地参照，先恢复日志严重度。"""
        nonlocal severity_restored
        if severity_restore and local_ref is not None and content is not None:
            content, n = restore_severity(local_ref, content)
            severity_restored += n
        put(overlay, relative, content)

    for relative in sorted(set(base) | set(upstream)):
        before, after = base.get(relative), upstream.get(relative)
        if before == after or "ui" in Path(relative).parts:
            continue
        local = local_text(relative, overlay)
        if after is None:
            if local is None or relative.startswith("entity/") or local == before:
                emit(relative, local, None)
            elif policy == "theirs":
                emit(relative, local, None)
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
                emit(relative, local, after)
                if before is not None:
                    resolved(relative)
            elif policy == "ours":
                resolved(relative)
            else:
                conflicts.append({"remote": remote, "path": relative, "reason": "本地文件缺失"})
            continue
        if before is None:
            if policy == "theirs":
                emit(relative, local, after)
                resolved(relative)
            elif policy == "ours":
                resolved(relative)
            else:
                conflicts.append({"remote": remote, "path": relative, "reason": "新增文件与本地同名"})
            continue
        if local == before or relative.startswith("entity/"):
            emit(relative, local, after)
            continue
        merged, count = merge3(local, before, after, relative)
        if count > 0 and style_resolve:
            merged, auto_resolved = resolve_style_conflicts(merged)
            style_resolved += count - auto_resolved
            count = auto_resolved
        if count == 0:
            emit(relative, local, merged)
        elif policy == "theirs":
            emit(relative, local, after)
            resolved(relative)
        elif policy == "ours":
            resolved(relative)
        else:
            conflicts.append({"remote": remote, "path": relative,
                              "reason": f"三方合并有 {count} 处冲突", "candidate": merged})
    non_java = [p for p in git_text(["diff", "--name-only", base_commit, head]).splitlines()
                if not p.endswith(".java") or "/ui/" in p]
    return conflicts, non_java, reviewed, style_resolved, severity_restored


def write_report(stamp, heads, bases, conflicts, skipped, overlay, reviewed, style_resolved,
                 severity_restored, message) -> Path:
    REPORT_DIR.mkdir(parents=True, exist_ok=True)
    report = REPORT_DIR / f"{stamp}-sync.md"
    lines = ["# 上游同步报告", "",
             f"- 时间：{datetime.now().astimezone().isoformat(timespec='seconds')}",
             f"- 结果：{message}", f"- 待写源码：{len(overlay)} 个文件",
             f"- 显式策略处理：{reviewed} 个",
             f"- 日志风格自动消解：{style_resolved} 处",
             f"- 日志严重度恢复：{severity_restored} 处", "", "## 上游提交", ""]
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
    parser.add_argument("--no-style-resolve", dest="style_resolve", action="store_false",
                        default=True, help="关闭日志风格等价冲突的自动消解（保留本地 Log.err 写法）")
    parser.add_argument("--no-severity-restore", dest="severity_restore", action="store_false",
                        default=True, help="关闭日志严重度恢复（不把上游 Log.error 还原为本地原级别）")
    parser.add_argument("--write-conflicts", action="store_true",
                        help="把仍有冲突的合并候选（带冲突标记）写入源码树，供人工解决；不构建、不推进基线")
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
    style_resolved = 0
    severity_restored = 0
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
            new_conflicts, non_java, count, auto, sev = plan(
                remote, recorded, heads[remote], args.conflict, overlay,
                args.style_resolve, args.severity_restore)
            conflicts.extend(new_conflicts)
            skipped[remote] = non_java
            reviewed += count
            style_resolved += auto
            severity_restored += sev
    except (RuntimeError, UnicodeError, json.JSONDecodeError) as error:
        print(f"同步失败：{error}", file=sys.stderr)
        return 3

    if conflicts and args.conflict == "abort" and not args.write_conflicts:
        report = write_report(stamp, heads, bases, conflicts, skipped, overlay, reviewed,
                              style_resolved, severity_restored, "发现冲突，未修改工作区")
        print(f"发现 {len(conflicts)} 个文件仍有冲突（已自动消解 {style_resolved} 处等价冲突），"
              f"未修改工作区。报告：{report}", file=sys.stderr)
        return 4
    # 候选合并结果：干净文件来自 overlay；仍有冲突的文件用带标记的候选覆盖。
    # candidate 已基于 overlay（前面远程的合并结果）做本地，因此比 overlay 更新，必须覆盖。
    to_write: dict[str, str | None] = dict(overlay)
    for item in conflicts:
        if "candidate" in item:
            to_write[item["path"]] = item["candidate"]
    has_markers = bool(conflicts) and args.conflict == "abort"
    if not args.dry_run:
        for relative, content in to_write.items():
            path = target_path(relative)
            if content is None:
                if path.is_file():
                    path.unlink()
            else:
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(content, encoding="utf-8")
    ok, log = True, None
    if to_write and not args.dry_run and not args.no_build and not has_markers:
        print(f"==> 构建验证 {len(to_write)} 个变更文件")
        ok, log = build(stamp)
    if ok and not args.dry_run and not has_markers:
        state.setdefault("remotes", {})
        for remote in selected:
            state["remotes"][remote] = {"commit": heads[remote]}
        STATE_FILE.write_text(json.dumps(state, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    if args.dry_run:
        message = "计划完成（未修改工作区）"
    elif has_markers:
        message = (f"已写入 {len(to_write)} 个文件，其中 {len(conflicts)} 个带冲突标记需人工解决；"
                   f"解决后构建，再手动推进基线")
    elif not ok:
        message = f"构建失败，基线未更新；日志：{log}"
    elif initialized and not overlay:
        message = "已初始化 " + ", ".join(initialized)
    else:
        message = "同步完成"
    report = write_report(stamp, heads, bases, conflicts, skipped, overlay, reviewed,
                          style_resolved, severity_restored, message)
    print(f"{message}\n报告：{report}")
    return 0 if (ok or has_markers) else 5


if __name__ == "__main__":
    raise SystemExit(main())
