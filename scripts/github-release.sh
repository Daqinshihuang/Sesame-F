#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"
VERSION="${1:-}"

if [[ ! "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+([.-][0-9A-Za-z.-]+)?$ ]]; then
  echo "用法：scripts/github-release.sh <版本号，例如 1.0.0>" >&2
  exit 2
fi
if [[ "$(git branch --show-current)" != "main" ]]; then
  echo "发布仅允许在 main 分支执行。" >&2
  exit 1
fi
if ! git diff --quiet || ! git diff --cached --quiet; then
  echo "工作区有未提交改动，请先运行 scripts/git-auto.sh。" >&2
  exit 1
fi

TAG="v$VERSION"
if git rev-parse "refs/tags/$TAG" >/dev/null 2>&1; then
  echo "标签已存在：$TAG" >&2
  exit 1
fi

git tag -a "$TAG" -m "芝麻粒-F $VERSION"
git push origin "$TAG"
echo "已推送 $TAG；GitHub Actions 将构建、签名并上传 universal APK 与更新日志。"
