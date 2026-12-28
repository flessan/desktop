#!/usr/bin/env bash
# Assemble a macOS app bundle and versioned ZIP from the release binary.
# Usage: package-macos.sh <binary> <version> <out-zip>
set -euo pipefail
BIN="${1:?binary required}"
VERSION="${2:?version required}"
OUT="${3:?output path required}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ICO="$ROOT/apps/desktop/assets/graft.ico"
test -f "$BIN"
test -f "$ICO"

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

python3 - "$ICO" "$WORK/icon.iconset" "$WORK/big.png" <<'PY'
import struct, sys, os
ico_path, iconset, big_png = sys.argv[1:]
data = open(ico_path, "rb").read()
_, _, count = struct.unpack("<HHH", data[:6])
os.makedirs(iconset, exist_ok=True)
by_size = {}
for i in range(count):
    width, height, _colors, _reserved, _planes, _bpp, size, offset = struct.unpack("<BBBBHHII", data[6+i*16:6+(i+1)*16])
    by_size[width or 256] = data[offset:offset+size]
exact = {16:"icon_16x16.png",32:"icon_16x16@2x.png",64:"icon_32x32@2x.png",128:"icon_128x128.png",256:"icon_128x128@2x.png"}
missing = [size for size in exact if size not in by_size]
if missing:
    raise SystemExit(f"ICO missing required sizes: {missing}")
for size, name in exact.items():
    open(os.path.join(iconset, name), "wb").write(by_size[size])
open(big_png, "wb").write(by_size[256])
PY

sips -z 32 32 "$WORK/big.png" --out "$WORK/icon.iconset/icon_32x32.png" >/dev/null
sips -z 256 256 "$WORK/big.png" --out "$WORK/icon.iconset/icon_256x256.png" >/dev/null
sips -z 512 512 "$WORK/big.png" --out "$WORK/icon.iconset/icon_512x512.png" >/dev/null
sips -z 512 512 "$WORK/big.png" --out "$WORK/icon.iconset/icon_256x256@2x.png" >/dev/null
iconutil -c icns "$WORK/icon.iconset" -o "$APP/Contents/Resources/Desktop.icns"

# Ad-hoc signed only; this bundle is not notarized.
codesign --force --deep -s - "$APP"
codesign --verify --deep --strict "$APP"
mkdir -p "$(dirname "$OUT")"
ditto -c -k --sequesterRsrc --keepParent "$APP" "$OUT"
echo "packaged: $OUT"
