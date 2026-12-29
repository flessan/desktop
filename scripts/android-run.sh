#!/usr/bin/env bash
# Cross-compile the Android JNI library and assemble the Compose APK with Gradle.
# Usage: scripts/android-run.sh [--build-only] [--release] [--abi arm64-v8a|x86_64]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ANDROID_DIR="$ROOT/apps/android"
BUILD_ONLY=0
PROFILE="debug"
CARGO_PROFILE_ARGS=()
ABI="x86_64"

while [ "$#" -gt 0 ]; do
  case "$1" in
    --build-only) BUILD_ONLY=1 ;;
    --release) PROFILE="release"; CARGO_PROFILE_ARGS=(--release) ;;
    --abi)
      shift
      ABI="${1:?--abi requires a value}"
      ;;
    --help|-h)
      sed -n '2,4p' "$0"
      exit 0
      ;;
    *) echo "unknown argument: $1" >&2; exit 2 ;;
  esac
  shift
done

case "$ABI" in
  arm64-v8a) TARGET="aarch64-linux-android" ;;
  x86_64) TARGET="x86_64-linux-android" ;;
  *) echo "unsupported ABI: $ABI (expected arm64-v8a or x86_64)" >&2; exit 2 ;;
esac

for tool in cargo python3; do
  command -v "$tool" >/dev/null 2>&1 || {
    echo "$tool is required" >&2
    exit 1
  }
done

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "ANDROID_HOME (or ANDROID_SDK_ROOT) is not set" >&2
  exit 1
fi
NDK="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-}}"
if [ -z "$NDK" ] && [ -d "$SDK/ndk" ]; then
  NDK="$(find "$SDK/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
fi
if [ -z "$NDK" ] || [ ! -d "$NDK" ]; then
  echo "Android NDK not found; install an NDK under $SDK/ndk" >&2
  exit 1
fi

HOST_OS="$(uname -s)"
case "$HOST_OS" in
  Linux) PREBUILT="linux-x86_64" ;;
  Darwin) PREBUILT="darwin-x86_64" ;;
  *) echo "unsupported host OS for scripts/android-run.sh: $HOST_OS" >&2; exit 1 ;;
esac
NDK_BIN="$NDK/toolchains/llvm/prebuilt/$PREBUILT/bin"
CC_PATH="$(find "$NDK_BIN" -maxdepth 1 -type f -name "$TARGET*-clang" | sort -V | tail -n 1)"
AR_PATH="$NDK_BIN/llvm-ar"
if [ -z "$CC_PATH" ] || [ ! -x "$CC_PATH" ] || [ ! -x "$AR_PATH" ]; then
  echo "Android NDK clang/llvm-ar not found for $TARGET in $NDK_BIN" >&2
  exit 1
fi

TARGET_ENV="${TARGET//-/_}"
TARGET_UPPER="$(printf '%s' "$TARGET_ENV" | tr '[:lower:]' '[:upper:]')"
export "CC_${TARGET_ENV}=$CC_PATH"
export "AR_${TARGET_ENV}=$AR_PATH"
export "RANLIB_${TARGET_ENV}=$NDK_BIN/llvm-ranlib"
export RANLIB="$NDK_BIN/llvm-ranlib"
export "CARGO_TARGET_${TARGET_UPPER}_LINKER=$CC_PATH"

echo "Building graft-android ($TARGET, $PROFILE)..."
cargo build --locked --manifest-path "$ROOT/Cargo.toml" \
  --target "$TARGET" -p graft-android "${CARGO_PROFILE_ARGS[@]}"
SO_PATH="$ROOT/target/$TARGET/$PROFILE/libgraft_android.so"
if [ ! -f "$SO_PATH" ]; then
  echo "expected shared library not found: $SO_PATH" >&2
  exit 1
fi

python3 "$ROOT/scripts/check_android_so.py" \
  --so "$SO_PATH" \
  --clang "$CC_PATH" \
  --nm "$NDK_BIN/llvm-nm" \
  --readelf "$NDK_BIN/llvm-readelf" \
  --require-symbol Java_io_github_flessan_desktop_NativeGitBridge_execute \
  --require-symbol Java_io_github_flessan_desktop_GitHubBridge_authenticate

# Gradle includes only this directory. Cleaning it prevents cross-ABI contamination.
STAGE="$ANDROID_DIR/build/nativeJniLibs"
rm -rf "$STAGE"
mkdir -p "$STAGE/$ABI"
cp "$SO_PATH" "$STAGE/$ABI/libgraft_android.so"

GRADLE_TASK="assembleDebug"
if [ "$PROFILE" = "release" ]; then GRADLE_TASK="assembleRelease"; fi
echo "Assembling $GRADLE_TASK with the Gradle wrapper..."
(
  cd "$ANDROID_DIR"
  ./gradlew --no-daemon "$GRADLE_TASK"
)

OUT="$ROOT/target/android/flessan-desktop/$ABI"
mkdir -p "$OUT"
APK="$ANDROID_DIR/build/outputs/apk/$PROFILE/flessan-desktop-android-$PROFILE.apk"
if [ ! -s "$APK" ]; then
  echo "Gradle did not produce the expected APK: $APK" >&2
  exit 1
fi
cp "$APK" "$OUT/flessan-desktop-$ABI.apk"
echo "Built APK: $OUT/flessan-desktop-$ABI.apk"

if [ "$BUILD_ONLY" -eq 1 ]; then
  exit 0
fi

APP_ID="io.github.flessan.desktop"
adb install -r "$OUT/flessan-desktop-$ABI.apk"
adb shell am start -n "$APP_ID/.MainActivity"
