#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:-/home/aun/.jdks/temurin-21}"
export ANDROID_HOME="${ANDROID_HOME:-/home/aun/Android/Sdk}"
ADB="$ANDROID_HOME/platform-tools/adb"

cd "$ROOT_DIR"

echo "==> [1/4] Running unit tests..."
./gradlew testDebugUnitTest

echo "==> [2/4] Building debug APK..."
./gradlew assembleDebug

APK="$ROOT_DIR/app/build/outputs/apk/debug/app-debug.apk"
if [[ ! -f "$APK" ]]; then
  echo "ERROR: APK not found at $APK"
  exit 1
fi

echo "==> [3/4] Installing on connected Android phone..."
"$ADB" devices -l
"$ADB" install -r -g "$APK"

echo "==> [4/4] Launching The Mind on device..."
"$ADB" shell am start -n com.themind.game/.MainActivity
echo "Done! App launched on connected device."
