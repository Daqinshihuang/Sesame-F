#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"
REPORT_DIR="$ROOT_DIR/upstream-sync/reports"
mkdir -p "$REPORT_DIR"
SELECTION="${1:-all}"

ensure_remote() {
  local name="$1" url="$2"
  if git remote get-url "$name" >/dev/null 2>&1; then
    git remote set-url "$name" "$url"
  else
    git remote add "$name" "$url"
  fi
}

ensure_remote remote-m https://github.com/aw1y2z/Sesame-M.git
ensure_remote remote-xu https://github.com/yu1989324402/Xu.git
ensure_remote remote-gr https://github.com/Dragon813/Sesame-GR.git

case "$SELECTION" in
  all) REMOTES=(remote-m remote-xu remote-gr) ;;
  remote-m|remote-xu|remote-gr) REMOTES=("$SELECTION") ;;
  *)
    echo "用法：upstream-sync/sync-upstream.sh [all|remote-m|remote-xu|remote-gr]" >&2
    exit 2
    ;;
esac

if ! git diff --quiet || ! git diff --cached --quiet || [[ -n "$(git ls-files --others --exclude-standard)" ]]; then
  echo "工作区必须干净（包括未跟踪文件），请先提交或移走改动。" >&2
  exit 2
fi
if [[ -f "$(git rev-parse --git-path MERGE_HEAD)" ]]; then
  echo "已有未完成的合并，请先处理后再同步。" >&2
  exit 2
fi

write_failure_report() {
  local remote="$1" reason="$2" log_file="$3" report="$4"
  {
    echo "# Sesame-F 上游同步停止报告"
    echo
    echo "- 时间：$(date -Iseconds)"
    echo "- 上游：$remote"
    echo "- 原因：$reason"
    echo
    echo "## 未解决冲突"
    git diff --name-only --diff-filter=U || true
    echo
    echo "## 工作区状态"
    git status --short || true
    echo
    echo "## 处理步骤"
    echo "1. 手工检查并解决上述冲突，不得直接覆盖一方的功能。"
    echo "2. 执行 python3 upstream-sync/normalize_package.py。"
    echo "3. 编译验证后再提交；确认无需保留合并现场时才执行 git merge --abort。"
    echo
    echo "## 命令输出"
    if [[ -f "$log_file" ]]; then
      cat "$log_file"
    fi
  } > "$report"
  echo "同步已停止，报告：$report" >&2
}

sync_one() {
  local remote="$1"
  local stamp branch_ref branch log_file report
  stamp="$(date +%Y%m%d-%H%M%S)"
  log_file="$REPORT_DIR/$stamp-$remote.log"
  report="$REPORT_DIR/$stamp-$remote-conflict.md"

  echo "==> 获取 $remote"
  if ! git fetch "$remote" --tags --prune >"$log_file" 2>&1; then
    write_failure_report "$remote" "fetch 失败，未修改当前分支" "$log_file" "$report"
    return 3
  fi
  git remote set-head "$remote" --auto >>"$log_file" 2>&1 || true
  branch_ref="$(git symbolic-ref --quiet --short "refs/remotes/$remote/HEAD" || true)"
  if [[ -n "$branch_ref" ]]; then
    branch="$branch_ref"
  elif git show-ref --verify --quiet "refs/remotes/$remote/main"; then
    branch="$remote/main"
  elif git show-ref --verify --quiet "refs/remotes/$remote/master"; then
    branch="$remote/master"
  else
    write_failure_report "$remote" "无法确定默认分支" "$log_file" "$report"
    return 3
  fi

  echo "==> 合并 $branch"
  set +e
  git merge --no-ff --no-commit --allow-unrelated-histories "$branch" >>"$log_file" 2>&1
  local merge_status=$?
  set -e
  if [[ "$merge_status" -ne 0 ]]; then
    write_failure_report "$remote" "Git 无法自动合并，已保留冲突现场" "$log_file" "$report"
    return 4
  fi
  if ! python3 upstream-sync/normalize_package.py >>"$log_file" 2>&1; then
    write_failure_report "$remote" "包名归一失败或发现路径碰撞" "$log_file" "$report"
    return 5
  fi
  if ! python3 upstream-sync/normalize_package.py --check >>"$log_file" 2>&1; then
    write_failure_report "$remote" "归一后仍存在旧包名或旧源码目录" "$log_file" "$report"
    return 5
  fi

  git add -A
  if git diff --cached --name-only | grep -E '(^|/)([^/]+\.(jks|keystore|p12|pem|key)|[^/]*-signing\.properties)$' >/dev/null; then
    write_failure_report "$remote" "上游包含私钥或签名配置，已停止提交" "$log_file" "$report"
    return 6
  fi
  if git diff --cached --quiet; then
    echo "$remote 已是最新，无需提交。"
    return 0
  fi
  if ! git -c user.name="${GIT_USER_NAME:-Daqinshihuang}" \
      -c user.email="${GIT_USER_EMAIL:-daqinshihuang@users.noreply.github.com}" \
      commit -m "sync: merge $remote" >>"$log_file" 2>&1; then
    write_failure_report "$remote" "同步提交失败，已保留暂存现场" "$log_file" "$report"
    return 7
  fi
  echo "$remote 同步完成。"
}

for remote in "${REMOTES[@]}"; do
  sync_one "$remote"
done
