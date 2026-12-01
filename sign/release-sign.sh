#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
GRADLE_BIN="${GRADLE_BIN:-$ROOT_DIR/gradlew}"
VERSION_NAME="${VERSION_NAME:-1.0.0}"

# Release 签名只接受外部注入的环境变量，不读取仓库内任何 properties，
# 避免 keystore 路径与密钥密码进入代码、配置或提交记录。
missing=0
for name in SESAME_RELEASE_STORE_FILE SESAME_RELEASE_STORE_PASSWORD SESAME_RELEASE_KEY_ALIAS SESAME_RELEASE_KEY_PASSWORD; do
  if [[ -z "${!name:-}" ]]; then
    echo "缺少外部签名环境变量：$name" >&2
    missing=1
  fi
done
if [[ "$missing" -ne 0 ]]; then
  echo "请通过环境变量注入 SESAME_RELEASE_STORE_FILE / SESAME_RELEASE_STORE_PASSWORD / SESAME_RELEASE_KEY_ALIAS / SESAME_RELEASE_KEY_PASSWORD。" >&2
  exit 2
fi

KEYSTORE="$SESAME_RELEASE_STORE_FILE"
[[ "$KEYSTORE" = /* ]] || KEYSTORE="$ROOT_DIR/$KEYSTORE"
if [[ ! -f "$KEYSTORE" ]]; then
  echo "Release 密钥文件不存在：$KEYSTORE" >&2
  exit 2
fi

cd "$ROOT_DIR"
# 两个 flavor 一次构建：标准版（现代 ART 打包）+ 兼容版（legacy JNI 打包），
# 共用同一版本号与签名配置；产物名见 app/build.gradle 的 androidComponents。
exec "$GRADLE_BIN" :app:assembleNormalRelease :app:assembleCompatibleRelease \
  -Pversion="$VERSION_NAME" -Dorg.gradle.workers.max=1 "$@"
