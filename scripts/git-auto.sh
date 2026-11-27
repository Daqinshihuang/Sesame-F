#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"
MESSAGE="${1:-chore: update Sesame-F}"
ORIGIN_URL="https://github.com/Daqinshihuang/Sesame-F.git"

if [[ "$(git branch --show-current)" != "main" ]]; then
  echo "自动提交仅允许在 main 分支执行。" >&2
  exit 1
fi
if ! git remote get-url origin >/dev/null 2>&1; then
  git remote add origin "$ORIGIN_URL"
fi

python3 upstream-sync/normalize_package.py
git add -A
if git diff --cached --quiet; then
  echo "没有需要提交的改动。"
  exit 0
fi
if git diff --cached --name-only | grep -E '(^|/)([^/]+\.(jks|keystore|p12|pem|key)|[^/]*-signing\.properties)$' >/dev/null; then
  echo "检测到待提交的私钥或签名配置，已停止。" >&2
  exit 2
fi

git -c user.name="${GIT_USER_NAME:-Daqinshihuang}" \
  -c user.email="${GIT_USER_EMAIL:-daqinshihuang@users.noreply.github.com}" \
  commit -m "$MESSAGE"
git push -u origin main
