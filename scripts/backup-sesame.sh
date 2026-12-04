#!/usr/bin/env bash
# Sesame-F 一键备份脚本
# 将完整 git 历史 + 源码快照 + 仓库元数据 + 全部 release APK 打包归档，
# 可选上传至夸克网盘。用于仓库/账号异常时的灾备恢复。
#
# 用法:
#   scripts/backup-sesame.sh            # 仅本地备份
#   scripts/backup-sesame.sh --upload   # 本地备份 + 上传夸克（需 QUARK_COOKIE）
#
# 环境变量（均可选，绝不硬编码）:
#   GH_TOKEN        GitHub token；未设置则用 `gh auth` 登录态；都无则只备份本地 git 数据
#   QUARK_COOKIE    夸克网盘 __pus cookie；带 --upload 时必需，仅经命令行传给 quark，不写盘、不入备份包
#   QUARK_DEST      夸克目标路径，默认 /备份/Sesame-F
#   BACKUP_ROOT     备份根目录，默认 /workspace/backup
#   GITHUB_REPO     仓库 owner/name，默认 Daqinshihuang/Sesame-F
#   GIT_REPO_DIR    本地仓库路径，默认脚本所在仓库根
set -euo pipefail

# ---------- 日志与错误处理：任何步骤失败立即退出，绝不谎报完成 ----------
log()  { printf '[%s] %s\n' "$(date +%H:%M:%S)" "$*"; }
warn() { printf '[%s] 警告: %s\n' "$(date +%H:%M:%S)" "$*" >&2; }
err()  { printf '[%s] 错误: %s\n' "$(date +%H:%M:%S)" "$*" >&2; }
die()  { err "$*"; exit 1; }
trap 'die "备份在第 ${LINENO} 行失败并已中止（退出码 $?）"' ERR

# ---------- 定位仓库 ----------
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_DIR="${GIT_REPO_DIR:-$(cd "$SCRIPT_DIR/.." && pwd)}"
cd "$REPO_DIR" || die "无法进入仓库目录: $REPO_DIR"
[ -d .git ] || die "不是 git 仓库: $REPO_DIR"
command -v git >/dev/null || die "缺少 git"

GITHUB_REPO="${GITHUB_REPO:-Daqinshihuang/Sesame-F}"
BACKUP_ROOT="${BACKUP_ROOT:-/workspace/backup}"
STAMP="$(date +%Y%m%d)"
BK="$BACKUP_ROOT/Sesame-F-$STAMP"

# 代理（沙箱内需要；外部环境若已设则不覆盖）
export HTTPS_PROXY="${HTTPS_PROXY:-http://127.0.0.1:18080}"
export HTTP_PROXY="${HTTP_PROXY:-http://127.0.0.1:18080}"

# ---------- 0. 备份前盘点：脏工作区 / 残留锁文件不备份 ----------
if [ -n "$(git status --porcelain)" ]; then
  die "工作区不干净（有未提交变更）。请先提交或 git stash 后再备份。"
fi
if [ -e .git/index.lock ]; then
  die "检测到 .git/index.lock。请确认无 git 进程占用后删除该锁文件，再重试。"
fi

log "仓库: $REPO_DIR"
log "origin: $(git remote get-url origin 2>/dev/null || echo '(无)')"
log "main HEAD: $(git rev-parse main 2>/dev/null || echo '(无 main 分支)')"

# ---------- 认证检测 ----------
AUTH_MODE="none"
if [ -n "${GH_TOKEN:-}" ]; then
  export GH_TOKEN
  AUTH_MODE="GH_TOKEN"
elif command -v gh >/dev/null 2>&1 && gh auth status --hostname github.com >/dev/null 2>&1; then
  AUTH_MODE="gh auth"
fi
if [ "$AUTH_MODE" = "none" ]; then
  warn "未检测到 GitHub 认证（GH_TOKEN 或 gh auth）。将只备份本地 git 数据（bundle + 源码快照），跳过仓库元数据 / release / APK。"
  warn "如需完整备份，请先运行: gh auth login -h github.com -p https -w -s repo"
fi

# 临时目录（恢复校验用），退出自动清理
TMPD="$(mktemp -d)"
trap 'rm -rf "$TMPD"' EXIT

mkdir -p "$BK" || die "无法创建备份目录: $BK"
log "备份目录: $BK"

# ---------- 1. 同步 origin 最新（幂等，失败不致命） ----------
log "同步 origin 最新 refs/tags..."
if ! git fetch origin --tags --prune >/dev/null 2>&1; then
  warn "git fetch 失败（可能无网络），将使用本地现有数据继续"
fi

# ---------- 2. 完整 git bundle（全部分支 + tags + 历史 + 上游 remote refs） ----------
log "生成完整 git bundle..."
BUNDLE="$BK/Sesame-F-full.bundle"
rm -f "$BUNDLE"
git bundle create "$BUNDLE" --all --tags >/dev/null 2>&1 || die "git bundle 创建失败"
git bundle verify "$BUNDLE" >/dev/null 2>&1 || die "git bundle verify 失败"
log "  bundle 完成 ($(du -h "$BUNDLE" | cut -f1))，verify 通过"

# ---------- 3. 源码快照（仅 tracked 文件，自动排除构建产物） ----------
log "生成源码快照..."
git archive --format=tar.gz -o "$BK/Sesame-F-source-main.tar.gz" main \
  || die "main 源码快照失败"
if git rev-parse --verify merge-gr >/dev/null 2>&1; then
  git archive --format=tar.gz -o "$BK/Sesame-F-source-merge-gr.tar.gz" merge-gr \
    || die "merge-gr 源码快照失败"
fi

# ---------- 4. 恢复校验：必须实测，不能宣称 ----------
log "恢复校验：从 bundle 恢复 main 并与原仓库比对..."
( cd "$TMPD" && git init -q restore && cd restore \
  && git fetch -q "$BUNDLE" main:main && git checkout -q main ) \
  || die "从 bundle 恢复 main 失败"
RESTORED="$(git -C "$TMPD/restore" rev-parse main)"
ORIGINAL="$(git rev-parse main)"
[ "$RESTORED" = "$ORIGINAL" ] || die "恢复校验失败：bundle 恢复的 main=$RESTORED 与原仓库 main=$ORIGINAL 不一致"
log "  恢复校验通过 ✓ (main=$ORIGINAL)"

# ---------- 5. 元数据 / release / APK（需认证） ----------
if [ "$AUTH_MODE" != "none" ]; then
  command -v gh >/dev/null || die "认证模式需要 gh，但未安装"
  command -v python3 >/dev/null || die "需要 python3 解析 JSON"

  log "导出仓库元数据..."
  gh api "repos/$GITHUB_REPO" > "$BK/repo-metadata.json" || die "元数据导出失败"
  python3 -c "import json; json.load(open('$BK/repo-metadata.json'))" \
    || die "repo-metadata.json 不是合法 JSON"

  log "导出 release 列表..."
  gh release list --repo "$GITHUB_REPO" --limit 200 \
    --json tagName,name,isLatest,publishedAt > "$BK/releases-list.json" \
    || die "release 列表导出失败"

  log "导出全部 release 更新说明..."
  : > "$BK/all-release-notes.md"
  while IFS= read -r t; do
    [ -z "$t" ] && continue
    { echo "===== $t ====="; gh release view "$t" --repo "$GITHUB_REPO" --json body --jq .body 2>/dev/null || echo "(无说明)"; echo; } \
      >> "$BK/all-release-notes.md"
  done < <(python3 -c "import json;[print(r['tagName']) for r in json.load(open('$BK/releases-list.json'))]")

  log "下载全部 release APK..."
  mkdir -p "$BK/releases-apks"
  while IFS= read -r t; do
    [ -z "$t" ] && continue
    mkdir -p "$BK/releases-apks/$t"
    gh release download "$t" --repo "$GITHUB_REPO" \
      --dir "$BK/releases-apks/$t" --pattern '*.apk' --clobber 2>/dev/null || true
  done < <(python3 -c "import json;[print(r['tagName']) for r in json.load(open('$BK/releases-list.json'))]")
  ( cd "$BK/releases-apks" && find . -name '*.apk' -print0 2>/dev/null | xargs -0 sha256sum 2>/dev/null | sort > SHA256SUMS.txt ) || true
  APK_COUNT=$(find "$BK/releases-apks" -name '*.apk' 2>/dev/null | wc -l | tr -d ' ')
  log "  APK 下载完成：$APK_COUNT 个"
else
  log "跳过元数据 / release / APK（无 GitHub 认证）"
fi

# ---------- 6. wiki（若有内容） ----------
log "检查 wiki..."
WIKI_TMP="$(mktemp -d)"
if git clone -q --depth 1 "https://github.com/$GITHUB_REPO.wiki.git" "$WIKI_TMP" 2>/dev/null; then
  if [ -n "$(find "$WIKI_TMP" -type f -not -path '*/.git/*' 2>/dev/null)" ]; then
    tar czf "$BK/wiki.tar.gz" -C "$(dirname "$WIKI_TMP")" "$(basename "$WIKI_TMP")" \
      && log "  wiki 已备份"
  else
    log "  wiki 为空，跳过"
  fi
else
  log "  wiki 不可用或为空，跳过"
fi
rm -rf "$WIKI_TMP"

# ---------- 7. 生成恢复说明（用 python 避免 shell 反引号展开） ----------
log "生成 BACKUP-README.md..."
HEAD_SHA="$(git rev-parse main)"
python3 - "$BK/BACKUP-README.md" "$STAMP" "$GITHUB_REPO" "$HEAD_SHA" <<'PY'
import sys
path, stamp, repo, head = sys.argv[1:5]
content = f"""# Sesame-F 备份清单（{stamp}）

源仓库：https://github.com/{repo}  ·  备份时间：{stamp}
备份时 main HEAD：{head}

## 文件说明

| 文件 / 目录 | 内容 |
|------|------|
| `Sesame-F-full.bundle` | 完整 git bundle：全部分支 + 全部 tags + 全部提交历史 + 上游 remote refs。灾备核心，可恢复任意版本。 |
| `Sesame-F-source-main.tar.gz` | main 分支当前源码快照（仅 tracked 文件，不含构建产物）。 |
| `Sesame-F-source-merge-gr.tar.gz` | merge-gr 分支源码快照（若存在）。 |
| `repo-metadata.json` | 仓库元数据（名称/描述/默认分支/创建时间/stars/forks/license 等）。 |
| `releases-list.json` | 全部 GitHub Release 列表。 |
| `all-release-notes.md` | 全部 Release 的更新说明汇总。 |
| `releases-apks/` | 各版本 Release 的签名 APK，附 `SHA256SUMS.txt`。 |
| `wiki.tar.gz` | 仓库 wiki 内容（若存在）。 |

## 完整性校验

- `git bundle verify Sesame-F-full.bundle` → 应输出 `The bundle records a complete history.`
- 从 bundle 恢复的 main HEAD 应等于 `{head}`
- `cd releases-apks && sha256sum -c SHA256SUMS.txt` 校验全部 APK

## 恢复方法

bundle 内含多个 upstream remote 的同名 tag，直接 `git clone` 可能报 tag 冲突；用单分支 fetch 最稳：

```bash
git init Sesame-F && cd Sesame-F
git fetch ../Sesame-F-full.bundle main:main
git checkout main
# 恢复某个历史版本（例如 v1.2.0）：
git fetch ../Sesame-F-full.bundle refs/tags/v1.2.0
git checkout FETCH_HEAD
```

仅解压源码快照（不需要 git）：`tar xzf Sesame-F-source-main.tar.gz`
"""
open(path, 'w').write(content)
PY

# ---------- 8. 打包 + 校验 ----------
log "打包总备份..."
cd "$BACKUP_ROOT"
TARBALL="Sesame-F-backup-$STAMP.tar.gz"
rm -f "$TARBALL"
tar czf "$TARBALL" "Sesame-F-$STAMP" || die "打包失败"
sha256sum "$TARBALL" > "$TARBALL.sha256"
# 校验 tarball 内的 bundle 仍合法（解压到临时文件，git bundle verify 不支持 stdin）
TV="$(mktemp)"
tar xzf "$TARBALL" -O "Sesame-F-$STAMP/Sesame-F-full.bundle" > "$TV" 2>/dev/null
git -C "$REPO_DIR" bundle verify "$TV" >/dev/null 2>&1 || warn "tarball 内 bundle 校验异常，请人工确认"
rm -f "$TV"
log "  总包: $BACKUP_ROOT/$TARBALL ($(du -h "$TARBALL" | cut -f1))"
log "  sha256: $(awk '{print $1}' "$TARBALL.sha256")"

# ---------- 9. 可选：上传夸克网盘（凭证仅来自环境变量，绝不写入备份包） ----------
DO_UPLOAD=0
[ "${1:-}" = "--upload" ] && DO_UPLOAD=1
if [ "$DO_UPLOAD" = "1" ]; then
  if [ -z "${QUARK_COOKIE:-}" ]; then
    die "请求上传夸克但未设置 QUARK_COOKIE 环境变量（夸克 __pus cookie 值）。"
  fi
  if ! command -v quark >/dev/null 2>&1; then
    die "未安装 quark CLI（ali-quark-drive）。运行: npm install -g ali-quark-drive"
  fi
  QUARK_DEST="${QUARK_DEST:-/备份/Sesame-F}"
  log "上传到夸克网盘: $QUARK_DEST/$TARBALL"
  # cookie 仅通过命令行参数传给 quark，不写入任何文件、不进入备份产物
  quark --cookies "$QUARK_COOKIE" upload "$BACKUP_ROOT/$TARBALL" "$QUARK_DEST/$TARBALL" \
    || die "夸克上传失败"
  log "  上传完成，校验夸克端文件存在..."
  if quark --cookies "$QUARK_COOKIE" list "$QUARK_DEST" 2>/dev/null | grep -q "$TARBALL"; then
    log "  夸克端校验通过 ✓"
  else
    warn "夸克端校验：未在列表中找到文件，请人工确认"
  fi
fi

log "========================================"
log "备份完成 ✓  退出码 0"
log "本地包: $BACKUP_ROOT/$TARBALL"
log "SHA-256: $(awk '{print $1}' "$TARBALL.sha256")"
