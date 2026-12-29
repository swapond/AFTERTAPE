#!/bin/sh
set -eu

BUILD_TYPE="${1:-debug}"

ROOT_DIR="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
cd "$ROOT_DIR"

if [ "$BUILD_TYPE" != "debug" ] && [ "$BUILD_TYPE" != "release" ]; then
  echo "Usage: sh scripts/build-apk.sh [debug|release]"
  exit 1
fi

if [ "$BUILD_TYPE" = "debug" ] && [ ! -f "debug.keystore" ]; then
  if [ -f "debug.keystore.base64" ]; then
    echo "Restoring debug.keystore from debug.keystore.base64..."
    tr -d '\r\n' < debug.keystore.base64 | base64 -d > debug.keystore
  else
    echo "Generating local debug.keystore..."
    keytool -genkeypair -v \
      -keystore debug.keystore \
      -storepass android \
      -alias androiddebugkey \
      -keypass android \
      -keyalg RSA \
      -keysize 2048 \
      -validity 10000 \
      -dname "CN=Android Debug,O=Android,C=US"
  fi
fi

if [ -f "./gradlew" ]; then
  chmod +x ./gradlew
  GRADLE_CMD="./gradlew"
elif command -v gradle >/dev/null 2>&1; then
  GRADLE_CMD="gradle"
else
  echo "Error: Neither ./gradlew nor gradle was found."
  exit 1
fi

if [ "$BUILD_TYPE" = "debug" ]; then
  echo "Running unit tests..."
  "$GRADLE_CMD" :app:testDebugUnitTest --stacktrace

  echo "Building debug APK..."
  "$GRADLE_CMD" :app:assembleDebug --stacktrace

  APK_PATH="app/build/outputs/apk/debug/app-debug.apk"
else
  if [ -z "${STORE_PASSWORD:-}" ] || [ -z "${KEY_PASSWORD:-}" ]; then
    echo "Error: Set STORE_PASSWORD and KEY_PASSWORD (and optional KEYSTORE_PATH) before building release."
    exit 1
  fi

  echo "Building release APK..."
  "$GRADLE_CMD" :app:assembleRelease --stacktrace

  APK_PATH="app/build/outputs/apk/release/app-release.apk"
fi

if [ -f "$APK_PATH" ]; then
  APK_SIZE="$(du -h "$APK_PATH" | cut -f1)"
  echo ""
  echo "APK built successfully:"
  echo "  Path: $APK_PATH"
  echo "  Size: $APK_SIZE"
else
  echo "Error: Expected APK not found at $APK_PATH"
  exit 1
fi

echo ""
echo "GitHub Actions CLI commands:"
echo "  gh workflow run build-apk.yml -f build_type=$BUILD_TYPE"
echo "  gh run watch"
echo "  gh run download --name AFTERTAPE-$BUILD_TYPE-apk"
