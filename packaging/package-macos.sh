#!/usr/bin/env bash
# Assemble a macOS app bundle and versioned ZIP from the release binary.
# Usage: package-macos.sh <binary> <version> <out-zip>
set -euo pipefail
BIN="${1:?binary required}"
VERSION="${2:?version required}"
OUT="${3:?output path required}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
WEBP="$ROOT/apps/desktop/assets/desktop.webp"
test -f "$BIN"
test -f "$WEBP"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
APP="$WORK/Desktop.app"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"
install -m 755 "$BIN" "$APP/Contents/MacOS/desktop"
SHORTVER="${VERSION%%-*}"

cat > "$APP/Contents/Info.plist" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleDevelopmentRegion</key><string>en</string>
  <key>CFBundleExecutable</key><string>desktop</string>
  <key>CFBundleIdentifier</key><string>io.github.flessan.desktop</string>
  <key>CFBundleInfoDictionaryVersion</key><string>6.0</string>
  <key>CFBundleName</key><string>flessan/desktop</string>
  <key>CFBundleDisplayName</key><string>flessan/desktop</string>
  <key>CFBundleIconFile</key><string>Desktop</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleShortVersionString</key><string>$SHORTVER</string>
  <key>CFBundleVersion</key><string>$VERSION</string>
  <key>LSMinimumSystemVersion</key><string>11.0</string>
  <key>NSHighResolutionCapable</key><true/>
</dict>
</plist>
EOF

dwebp "$WEBP" -o "$WORK/source.png" >/dev/null
mkdir -p "$WORK/icon.iconset"
while read -r size name; do
  sips -z "$size" "$size" "$WORK/source.png" --out "$WORK/icon.iconset/$name" >/dev/null
done <<'SIZES'
16 icon_16x16.png
32 icon_16x16@2x.png
32 icon_32x32.png
64 icon_32x32@2x.png
128 icon_128x128.png
256 icon_128x128@2x.png
256 icon_256x256.png
512 icon_256x256@2x.png
512 icon_512x512.png
1024 icon_512x512@2x.png
SIZES
iconutil -c icns "$WORK/icon.iconset" -o "$APP/Contents/Resources/Desktop.icns"

# Ad-hoc signed only; this bundle is not notarized.
codesign --force --deep -s - "$APP"
codesign --verify --deep --strict "$APP"
mkdir -p "$(dirname "$OUT")"
ditto -c -k --sequesterRsrc --keepParent "$APP" "$OUT"
echo "packaged: $OUT"
