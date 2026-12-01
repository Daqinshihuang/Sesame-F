#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SIGN_DIR="$ROOT_DIR/sign"
KEYSTORE="$SIGN_DIR/debug.keystore"
PROPERTIES="$SIGN_DIR/debug-signing.properties"
ALIAS="sesame-f-debug"
GRADLE_BIN="${GRADLE_BIN:-$ROOT_DIR/gradlew}"
VERSION_NAME="${VERSION_NAME:-1.0.0}"

if ! command -v keytool >/dev/null 2>&1; then
  echo "keytool 不可用，请先配置 JDK 17 的 JAVA_HOME 和 PATH。" >&2
  exit 1
fi

if [[ ! -f "$KEYSTORE" || ! -f "$PROPERTIES" ]]; then
  if [[ -f "$KEYSTORE" || -f "$PROPERTIES" ]]; then
    echo "Debug 密钥或配置不完整，请移走这两个文件后重新生成：$KEYSTORE / $PROPERTIES" >&2
    exit 1
  fi
  PASSWORD="$(od -An -N24 -tx1 /dev/urandom | tr -d ' \n')"
  keytool -genkeypair -noprompt \
    -keystore "$KEYSTORE" \
    -storepass "$PASSWORD" \
    -keypass "$PASSWORD" \
    -alias "$ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Sesame-F Debug, OU=Development, O=Sesame-F, L=Local, ST=Local, C=CN"
  umask 077
  printf 'storeFile=%s\nstorePassword=%s\nkeyAlias=%s\nkeyPassword=%s\n' \
    "$KEYSTORE" "$PASSWORD" "$ALIAS" "$PASSWORD" > "$PROPERTIES"
  chmod 600 "$PROPERTIES"
  unset PASSWORD
  echo "已生成本地 Debug 密钥：$KEYSTORE"
fi

cd "$ROOT_DIR"
exec "$GRADLE_BIN" :app:assembleNormalDebug :app:assembleCompatibleDebug \
  -Pversion="$VERSION_NAME" -Dorg.gradle.workers.max=1 "$@"
