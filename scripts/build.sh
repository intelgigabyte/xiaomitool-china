#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"

DEBUG_BUILD=0
INSTALL_APK=0
CLEAN_BUILD=0

for arg in "$@"; do
  case "$arg" in
    --debug|-d) DEBUG_BUILD=1 ;;
    --install|-i) INSTALL_APK=1 ;;
    --clean|-c) CLEAN_BUILD=1 ;;
    *) echo "Unknown option: $arg"; exit 1 ;;
  esac
done

cd "$REPO_ROOT"
TASKS=()
[ "$CLEAN_BUILD" -eq 1 ] && TASKS+=("clean")

if [ "$DEBUG_BUILD" -eq 1 ]; then
  TASKS+=("testDebugUnitTest" "assembleDebug")
else
  TASKS+=("lint" "testDebugUnitTest" "assembleRelease")
fi

./gradlew "${TASKS[@]}" --stacktrace

mkdir -p dist
SHORT_SHA="$(git rev-parse --short HEAD 2>/dev/null || echo 'nogit')"

if [ "$DEBUG_BUILD" -eq 1 ]; then
  SRC_APK="app/build/outputs/apk/debug/app-debug.apk"
  OUT_APK="dist/xiaomitool-china-debug-${SHORT_SHA}.apk"
else
  SRC_APK="app/build/outputs/apk/release/app-release.apk"
  OUT_APK="dist/xiaomitool-china-release-${SHORT_SHA}.apk"
fi

cp "$SRC_APK" "$OUT_APK"

if [ "$DEBUG_BUILD" -eq 0 ]; then
  APKSIGNER="$(find "${ANDROID_HOME:-$HOME/Android/Sdk}/build-tools" -name apksigner | sort -V | tail -n 1)"
  VERIFY_OUT="$("$APKSIGNER" verify --verbose --print-certs "$OUT_APK")"
  echo "$VERIFY_OUT"
  ACTUAL_SHA256="$(echo "$VERIFY_OUT" | grep -iE 'certificate SHA-256 digest:' | head -n 1 | awk '{print tolower($NF)}')"
  EXPECTED_SHA256="${ANDROID_CERT_SHA256:-}"
  if [ -z "$EXPECTED_SHA256" ] && [ -f docs/SIGNING.md ]; then
    EXPECTED_SHA256="$(grep -oE '[0-9a-fA-F]{64}' docs/SIGNING.md | head -n 1 | tr '[:upper:]' '[:lower:]')"
  fi
  if [ -n "$EXPECTED_SHA256" ] && [ "$ACTUAL_SHA256" != "$EXPECTED_SHA256" ]; then
    echo "ERROR: APK cert SHA-256 mismatch! actual=$ACTUAL_SHA256 expected=$EXPECTED_SHA256" >&2
    exit 1
  fi
fi

sha256sum "$OUT_APK" | tee "${OUT_APK}.sha256"

if [ "$INSTALL_APK" -eq 1 ]; then
  adb install -r "$OUT_APK"
fi
