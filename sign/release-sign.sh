#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GRADLE_BIN="${GRADLE_BIN:-$ROOT_DIR/gradlew}"
VERSION_NAME="${VERSION_NAME:-1.0.0}"
PROPERTIES="$ROOT_DIR/sign/release-signing.properties"

property_value() {
  local key="$1" line
  [[ -f "$PROPERTIES" ]] || return 0
  while IFS= read -r line || [[ -n "$line" ]]; do
    case "$line" in
      "$key="*) printf '%s' "${line#*=}"; return 0 ;;
    esac
  done < "$PROPERTIES"
}

export SESAME_RELEASE_STORE_FILE="${SESAME_RELEASE_STORE_FILE:-$(property_value storeFile)}"
export SESAME_RELEASE_STORE_PASSWORD="${SESAME_RELEASE_STORE_PASSWORD:-$(property_value storePassword)}"
export SESAME_RELEASE_KEY_ALIAS="${SESAME_RELEASE_KEY_ALIAS:-$(property_value keyAlias)}"
export SESAME_RELEASE_KEY_PASSWORD="${SESAME_RELEASE_KEY_PASSWORD:-$(property_value keyPassword)}"

missing=0
for name in SESAME_RELEASE_STORE_FILE SESAME_RELEASE_STORE_PASSWORD SESAME_RELEASE_KEY_ALIAS SESAME_RELEASE_KEY_PASSWORD; do
  if [[ -z "${!name:-}" ]]; then
    echo "缺少外部签名配置：$name" >&2
    missing=1
  fi
done
if [[ "$missing" -ne 0 ]]; then
  echo "请复制 sign/release-signing.properties.example 为 release-signing.properties 并填写，或使用上述环境变量。" >&2
  exit 2
fi

KEYSTORE="$SESAME_RELEASE_STORE_FILE"
[[ "$KEYSTORE" = /* ]] || KEYSTORE="$ROOT_DIR/$KEYSTORE"
if [[ ! -f "$KEYSTORE" ]]; then
  echo "Release 密钥文件不存在：$KEYSTORE" >&2
  exit 2
fi

cd "$ROOT_DIR"
exec "$GRADLE_BIN" :app:assembleNormalRelease \
  -Pversion="$VERSION_NAME" -Dorg.gradle.workers.max=1 "$@"
