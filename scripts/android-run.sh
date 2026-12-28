#!/usr/bin/env bash
# Build (and optionally install + launch) the flessan/desktop Android APK without Gradle.
# Adapted from Rune's scripts/android-run.sh; instead of a sibling rune checkout,
# the Rune Kotlin host sources are resolved from the cargo git checkout of `rune`.
# Usage: scripts/android-run.sh [--build-only] [--release] [--abi arm64-v8a|x86_64]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
BUILD_ONLY=0
PROFILE="debug"
CARGO_PROFILE_ARGS=()
ABI="x86_64"

while [ "$#" -gt 0 ]; do
  case "$1" in
    --build-only) BUILD_ONLY=1 ;;
    --release) PROFILE="release"; CARGO_PROFILE_ARGS=(--release) ;;
    --abi) shift; ABI="$1" ;;
    --help|-h)
      sed -n '2,5p' "$0"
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

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "ANDROID_HOME (or ANDROID_SDK_ROOT) is not set" >&2
  exit 1
fi

NDK="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-}}"
if [ -z "$NDK" ] && [ -d "$SDK/ndk" ]; then
  NDK="$(ls -1d "$SDK"/ndk/* 2>/dev/null | sort -V | tail -n 1)"
fi
if [ -z "$NDK" ] || [ ! -d "$NDK" ]; then
  echo "Android NDK not found (set ANDROID_NDK_LATEST_HOME or ANDROID_NDK_HOME)" >&2
  exit 1
fi

PLATFORM_DIR="$(ls -1d "$SDK"/platforms/android-* 2>/dev/null | sort -V | tail -n 1)"
BUILD_TOOLS="$(ls -1d "$SDK"/build-tools/* 2>/dev/null | sort -V | tail -n 1)"
ANDROID_JAR="$PLATFORM_DIR/android.jar"
if [ ! -f "$ANDROID_JAR" ] || [ ! -x "$BUILD_TOOLS/aapt2" ] || [ ! -x "$BUILD_TOOLS/d8" ]; then
  echo "Android SDK platform or build-tools (aapt2, d8) missing under $SDK" >&2
  exit 1
fi

HOST_OS="$(uname -s)"
case "$HOST_OS" in
  Linux) PREBUILT="linux-x86_64" ;;
  Darwin) PREBUILT="darwin-x86_64" ;;
  *) echo "unsupported host OS for scripts/android-run.sh: $HOST_OS" >&2; exit 1 ;;
esac

NDK_BIN="$NDK/toolchains/llvm/prebuilt/$PREBUILT/bin"
CC_PATH="$(ls -1 "$NDK_BIN/$TARGET"*-clang 2>/dev/null | sort -V | tail -n 1)"
AR_PATH="$NDK_BIN/llvm-ar"
if [ -z "$CC_PATH" ] || [ ! -x "$CC_PATH" ]; then
  echo "Android NDK clang not found for $TARGET in $NDK_BIN" >&2
  exit 1
fi

TARGET_ENV="${TARGET//-/_}"
TARGET_UPPER="$(printf '%s' "$TARGET_ENV" | tr '[:lower:]' '[:upper:]')"
export "CC_${TARGET_ENV}=$CC_PATH"
export "AR_${TARGET_ENV}=$AR_PATH"
export "CARGO_TARGET_${TARGET_UPPER}_LINKER=$CC_PATH"

PKG="graft-android"
LIB_STEM="graft_android"

# Resolve the Rune crate checkout so we can compile its Kotlin host sources.
# `cargo metadata` rewrites relative paths; grab the manifest dir of the `rune` package.
RUNE_MANIFEST="$(cargo metadata --format-version 1 --no-deps 2>/dev/null \
  | python3 -c '
import json, sys
meta = json.load(sys.stdin)
for pkg in meta.get("packages", []):
    if pkg["name"] == "rune":
        print(pkg["manifest_path"])
        break
' || true)"
# --no-deps omits git deps; fall back to the full metadata tree when needed.
if [ -z "$RUNE_MANIFEST" ]; then
  RUNE_MANIFEST="$(cargo metadata --format-version 1 \
    | python3 -c '
import json, sys
meta = json.load(sys.stdin)
for pkg in meta["packages"]:
    if pkg["name"] == "rune":
        print(pkg["manifest_path"])
        break
')"
fi
RUNE_DIR="$(dirname "$RUNE_MANIFEST")"
KOTLIN_HOST="$RUNE_DIR/android/src/main/java/dev/rune"
if [ ! -d "$KOTLIN_HOST" ]; then
  echo "Rune Kotlin host sources not found at $KOTLIN_HOST" >&2
  exit 1
fi

echo "Building $PKG ($TARGET, $PROFILE)..."
cargo build --locked --manifest-path "$ROOT/Cargo.toml" --target "$TARGET" -p "$PKG" "${CARGO_PROFILE_ARGS[@]}"

SO_PATH="$ROOT/target/$TARGET/$PROFILE/lib${LIB_STEM}.so"
if [ ! -f "$SO_PATH" ]; then
  echo "expected shared library not found: $SO_PATH" >&2
  exit 1
fi

python3 "$ROOT/scripts/check_android_so.py" \
  --so "$SO_PATH" \
  --clang "$CC_PATH" \
  --nm "$NDK_BIN/llvm-nm" \
  --readelf "$NDK_BIN/llvm-readelf" \
  --require-symbol JNI_OnLoad

OUT="$ROOT/target/android/flessan-desktop/$ABI"
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/apk/lib/$ABI"

echo "Compiling Kotlin host (dev.rune)..."
kotlinc -cp "$ANDROID_JAR" -jvm-target 11 -d "$OUT/classes.jar" \
  "$KOTLIN_HOST"/*.kt \
  "$ROOT/apps/android/src/main/java/io/github/flessan/desktop/DesktopActivity.kt"

KOTLINC_BIN="$(command -v kotlinc || true)"
if [ -z "$KOTLINC_BIN" ]; then
  echo "Kotlin compiler (kotlinc) is required to build the Android host" >&2
  exit 1
fi
KOTLINC_REAL="$(python3 -c 'import os,sys; print(os.path.realpath(sys.argv[1]))' "$KOTLINC_BIN")"
KOTLIN_HOME="$(cd "$(dirname "$KOTLINC_REAL")/.." && pwd)"
KOTLIN_STDLIB=""
for candidate in \
  "$KOTLIN_HOME/lib/kotlin-stdlib.jar" \
  "$KOTLIN_HOME/libexec/lib/kotlin-stdlib.jar" \
  "/usr/share/kotlin/kotlinc/lib/kotlin-stdlib.jar" \
  "/usr/share/java/kotlin-stdlib.jar"; do
  if [ -f "$candidate" ]; then
    KOTLIN_STDLIB="$candidate"
    break
  fi
done
if [ -z "$KOTLIN_STDLIB" ]; then
  for search_root in "$KOTLIN_HOME" /usr/share/kotlin /usr/share/java /usr/local/share /opt "$HOME/.sdkman/candidates/kotlin"; do
    if [ -d "$search_root" ]; then
      KOTLIN_STDLIB="$(find "$search_root" -type f \( -name 'kotlin-stdlib.jar' -o -name 'kotlin-stdlib-[0-9]*.jar' \) -print -quit 2>/dev/null || true)"
      [ -z "$KOTLIN_STDLIB" ] || break
    fi
  done
fi
if [ -z "$KOTLIN_STDLIB" ]; then
  echo "Kotlin standard library not found; refusing to package an APK that will crash at launch" >&2
  exit 1
fi
if ! jar tf "$KOTLIN_STDLIB" | grep -qx 'kotlin/jvm/internal/Intrinsics.class'; then
  echo "Kotlin standard library is missing kotlin.jvm.internal.Intrinsics: $KOTLIN_STDLIB" >&2
  exit 1
fi

D8_INPUTS=("$OUT/classes.jar" "$KOTLIN_STDLIB")
for optional_stdlib in "$KOTLIN_HOME/lib/kotlin-stdlib-jdk7.jar" "$KOTLIN_HOME/lib/kotlin-stdlib-jdk8.jar"; do
  if [ -f "$optional_stdlib" ]; then
    D8_INPUTS+=("$optional_stdlib")
  fi
done
"$BUILD_TOOLS/d8" --lib "$ANDROID_JAR" --min-api 26 --output "$OUT/dex" "${D8_INPUTS[@]}"
if ! strings "$OUT/dex/classes.dex" | grep -Fq 'Lkotlin/jvm/internal/Intrinsics;'; then
  echo "Kotlin runtime was not included in classes.dex" >&2
  exit 1
fi

echo "Packaging APK..."
"$BUILD_TOOLS/aapt2" compile --dir "$ROOT/apps/android/src/main/res" -o "$OUT/resources.zip"
"$BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --manifest "$ROOT/apps/android/AndroidManifest.xml" -R "$OUT/resources.zip" --auto-add-overlay -o "$OUT/unaligned.apk"

cp "$OUT/dex/classes.dex" "$OUT/apk/classes.dex"
cp "$SO_PATH" "$OUT/apk/lib/$ABI/lib${LIB_STEM}.so"

(cd "$OUT/apk" && zip -q -r "$OUT/unaligned.apk" classes.dex "lib/$ABI/lib${LIB_STEM}.so")

"$BUILD_TOOLS/zipalign" -f -p 4 "$OUT/unaligned.apk" "$OUT/aligned.apk"

if [ -n "${ANDROID_KEYSTORE_PATH:-}" ]; then
  KEYSTORE="$ANDROID_KEYSTORE_PATH"
  if [ ! -f "$KEYSTORE" ]; then
    echo "Android signing keystore not found: $KEYSTORE" >&2
    exit 1
  fi
  STORE_PASSWORD="${ANDROID_KEYSTORE_PASSWORD:?ANDROID_KEYSTORE_PASSWORD is required with ANDROID_KEYSTORE_PATH}"
  KEY_ALIAS="${ANDROID_KEY_ALIAS:?ANDROID_KEY_ALIAS is required with ANDROID_KEYSTORE_PATH}"
  KEY_PASSWORD="${ANDROID_KEY_PASSWORD:-$STORE_PASSWORD}"
else
  KEYSTORE="$OUT/debug.keystore"
  keytool -genkeypair -noprompt \
    -keystore "$KEYSTORE" \
    -storepass android -keypass android \
    -alias androiddebugkey \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=flessan/desktop Preview,O=flessan/desktop,C=US" >/dev/null 2>&1
  STORE_PASSWORD="android"
  KEY_ALIAS="androiddebugkey"
  KEY_PASSWORD="android"
fi

APK="$OUT/flessan-desktop-${ABI}.apk"
"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-pass "pass:$STORE_PASSWORD" \
  --key-pass "pass:$KEY_PASSWORD" \
  --ks-key-alias "$KEY_ALIAS" \
  --out "$APK" \
  "$OUT/aligned.apk"

echo "Built APK: $APK"
if [ "$BUILD_ONLY" -eq 1 ]; then
  exit 0
fi

APP_ID="io.github.flessan.desktop"
echo "Installing and launching $APP_ID..."
adb install -r "$APK"
adb shell am start -n "$APP_ID/dev.rune.RuneActivity"
