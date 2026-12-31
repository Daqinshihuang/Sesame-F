#!/usr/bin/env python3
# 从源码生成 docs/配置项说明.md（docs/tools/gen_fields.ps1 的跨平台等价实现，可直接用于 CI）
#
# 用法（在仓库任意位置执行都可以，路径相对本脚本解析）：
#   python3 docs/tools/gen_fields.py
#   python3 docs/tools/gen_fields.py --check   # 仅校验文档是否与源码一致，不写文件

import argparse
import re
import sys
from pathlib import Path

ZERO = "\u7a7a"


def join_str(s: str) -> str:
    for _ in range(4):
        s = re.sub(r'"\s*\+\s*"', "", s)
    return s


def unquote(s: str) -> str:
    t = join_str(s).strip()
    if len(t) >= 2 and t.startswith('"') and t.endswith('"'):
        return t[1:-1]
    return t


def eval_num(s: str) -> str:
    t = s.strip()
    m = re.match(r"^(\d+)\s*\*\s*(\d+)$", t)
    if m:
        return str(int(m.group(1)) * int(m.group(2)))
    return t


def fmt_default(s: str) -> str:
    t = join_str(s).strip()
    if not t.startswith('"') and ("->" in t or "::" in t):
        return ""
    if re.match(r"^new\s+(Linked)?Hash(Set|Map)<", t):
        return ZERO
    m = re.match(r"^ListUtil\.newArrayList\((.*)\)$", t)
    if m:
        return join_str(m.group(1).replace('"', ""))
    return unquote(t)


def get_text_const(text: str, ident: str):
    m = re.search(
        r"(?m)^\s*(?:private|public|protected)?\s*(?:static)?\s*(?:final)?\s*String\s+"
        + re.escape(ident)
        + r"\s*=\s*([^;]+);",
        text,
    )
    return unquote(m.group(1)) if m else None


def get_model_name(text: str, fallback: str) -> str:
    m = re.search(r"getName\s*\(\s*\)\s*\{[^}]*?return\s+([^;]+);", text)
    if m:
        expr = m.group(1).strip()
        if expr.startswith('"'):
            return unquote(expr)
        if re.match(r"^[A-Za-z_]\w*$", expr):
            c = get_text_const(text, expr)
            if c:
                return c
    return fallback


def get_balance(s: str) -> int:
    return s.count("(") - s.count(")")


def split_top_level(s: str):
    parts = []
    depth = 0
    cur = ""
    for c in s:
        if c in "(<[":
            depth += 1
        elif c in ")>]":
            depth -= 1
        if c == "," and depth == 0:
            parts.append(cur.strip())
            cur = ""
        else:
            cur += c
    if cur.strip():
        parts.append(cur.strip())
    return parts


def esc(s: str) -> str:
    return s.replace("|", "\\|")


def generate(repo_root: Path) -> str:
    root = repo_root / "app/src/main/java/io/github/daqinshihuang/sesame"
    out_file = repo_root / "docs/配置项说明.md"

    group_name = {}
    for line in (root / "data/ModelGroup.java").read_text(encoding="utf-8").splitlines():
        m = re.search(r',?\s*[A-Z_]+\("([A-Z_]+)",\s*"([^"]*)"', line)
        if m:
            group_name[m.group(1)] = m.group(2)

    order = []
    for line in (root / "model/base/ModelOrder.java").read_text(encoding="utf-8").splitlines():
        m = re.search(r"clazzList\.add\((\w+)\.class\)", line)
        if m:
            order.append(m.group(1))

    file_of = {}
    for p in sorted((root / "model").rglob("*.java")):
        file_of[p.stem] = p

    out = [
        "# 配置项说明（按模块）",
        "",
        "> 本文件由 `docs/tools/gen_fields.ps1` 从源码中的字段声明自动生成，顺序与源码声明一致（与配置页显示顺序基本一致）。",
        "> 修改源码配置项后重新生成：`powershell -ExecutionPolicy Bypass -File docs/tools/gen_fields.ps1`",
        "> 分组与模型顺序取自 `ModelGroup` / `ModelOrder`。",
        ">",
        "> - 「默认 / 范围」里的枚举常量（如 `DonationType.ZERO`）是源码里的取值名，对应配置页下拉框的选项。",
        "> - 「依赖」列表示该项依赖的开关，父开关关闭时该项不生效。",
        "> - 同一模型内字段顺序与配置页一致；不同分组的模型排列顺序由 `ModelOrder` 决定。",
        "",
    ]

    rows = 0
    for cls in order:
        if cls not in file_of:
            continue
        lines = file_of[cls].read_text(encoding="utf-8").splitlines()
        text = "\n".join(lines)
        model_name = get_model_name(text, cls)

        g = re.search(r"getGroup\s*\(\s*\)\s*\{[^}]*?ModelGroup\.([A-Z_]+)", text)
        if not g:
            g = re.search(r"ModelGroup\.([A-Z_]+)", text)
        grp = g.group(1) if g else ""
        grp_label = group_name.get(grp, grp)

        out.append(f"## {grp_label} | {model_name} ({cls})")
        out.append("")
        tbl = []
        count = 0
        i = 0
        while i < len(lines):
            line = lines[i]
            if not re.search(r"new\s+[\w.]+ModelField\s*\(", line):
                i += 1
                continue
            if re.match(r"^\s*(//|\*)", line):
                i += 1
                continue

            buf = line
            j = i
            while get_balance(buf) > 0 and j < len(lines) - 1:
                j += 1
                buf += " " + lines[j]

            fm = re.search(r"new\s+([\w.]+ModelField)\s*\(", buf)
            if not fm:
                i += 1
                continue
            type_name = fm.group(1)
            start = fm.end()
            depth = 1
            k = start
            arg_chars = []
            while k < len(buf) and depth > 0:
                ch = buf[k]
                if ch == "(":
                    depth += 1
                elif ch == ")":
                    depth -= 1
                    if depth == 0:
                        break
                arg_chars.append(ch)
                k += 1
            args = split_top_level("".join(arg_chars))
            if len(args) < 2:
                i += 1
                continue

            code = unquote(args[0])
            label = unquote(args[1])
            if not code or not label:
                i += 1
                continue

            default = ZERO
            if "ReadOnlyText" in type_name:
                default = "只读提示"
            elif "Integer" in type_name:
                if len(args) >= 5:
                    default = (
                        "默认 " + eval_num(unquote(args[2]))
                        + "，范围 " + eval_num(unquote(args[3]))
                        + "~" + eval_num(unquote(args[4]))
                    )
                elif len(args) >= 3:
                    default = "默认 " + eval_num(unquote(args[2]))
            elif len(args) >= 3:
                d = fmt_default(args[2])
                if d:
                    default = "默认 " + d

            dm = re.search(r'setDependsOn\("([^"]*)"\)', buf)
            dep = "`" + dm.group(1) + "`" if dm else ""

            code_cell = "`" + esc(code) + "`"
            tbl.append(f"| {code_cell} | {esc(label)} | {esc(default)} | {dep} |")
            count += 1
            i = j + 1

        if tbl:
            out.append("| 配置项 (code) | 显示名称 | 默认 / 范围 | 依赖 |")
            out.append("| --- | --- | --- | --- |")
            out.extend(tbl)
        else:
            out.append("> 本模块无独立配置项，只有继承自 `Model` 的「开启」开关。")
        out.append("")
        rows += count

    # 手工维护的小节（脚本扫不到 AppConfig 和普通全局字段），按锚点插回
    manual_anchors = [
        "## 多账号切换 (全局配置，不分账号)",
        "## 全局配置 (AppConfig，不分账号)",
    ]
    keep = []
    if out_file.is_file():
        old = out_file.read_text(encoding="utf-8").splitlines()
        for anchor_title in manual_anchors:
            if anchor_title not in old:
                continue
            idx = old.index(anchor_title)
            block = []
            for j in range(idx, len(old)):
                if j > idx and old[j].startswith("## "):
                    break
                block.append(old[j])
            while block and not block[-1].strip():
                block.pop()
            keep.append("")
            keep.extend(block)
    if keep:
        out.extend(keep)

    return "\n".join(out) + "\n", rows


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true", help="仅校验文档是否与源码一致")
    args = ap.parse_args()
    repo_root = Path(__file__).resolve().parents[2]
    out_file = repo_root / "docs/配置项说明.md"
    content, rows = generate(repo_root)
    if args.check:
        old = out_file.read_text(encoding="utf-8") if out_file.is_file() else ""
        if old == content:
            print(f"OK: 配置项说明.md 与源码一致（{rows} 行字段）")
            return 0
        print("FAIL: 配置项说明.md 与源码不一致，请运行 python3 docs/tools/gen_fields.py 重新生成", file=sys.stderr)
        return 1
    out_file.write_text(content, encoding="utf-8")
    print(f"written: {out_file}  lines={len(content.splitlines())}  rows={rows}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
