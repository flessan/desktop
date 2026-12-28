#!/usr/bin/env bash
# Package the native desktop binary into a versioned Linux tarball.
# Usage: package-linux.sh <binary> <version> <arch> <out-tarball>
set -euo pipefail
BIN="${1:?binary required}"
VERSION="${2:?version required}"
ARCH="${3:?arch required}"
OUT="${4:?output path required}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ICO="$ROOT/apps/desktop/assets/graft.ico"

test -f "$BIN"
test -f "$ICO"
case "$ARCH" in arm64|x86_64) ;; *) echo "::error::unsupported arch: $ARCH" >&2; exit 1 ;; esac

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
DIR="$WORK/desktop-$VERSION-linux-$ARCH"
mkdir -p "$DIR"
install -m 755 "$BIN" "$DIR/desktop"

python3 - "$ICO" "$DIR/desktop.png" <<'PY'
import struct, sys
data = open(sys.argv[1], "rb").read()
_, _, count = struct.unpack("<HHH", data[:6])
best = None
for i in range(count):
    width, height, _colors, _reserved, _planes, _bpp, size, offset = struct.unpack("<BBBBHHII", data[6 + i * 16 : 6 + (i + 1) * 16])
    edge = width or 256
    if best is None or edge > best[0]:
        best = (edge, data[offset : offset + size])
if best is None:
    raise SystemExit("ICO contains no image entries")
open(sys.argv[2], "wb").write(best[1])
PY

cat > "$DIR/desktop.desktop" <<'EOF'
[Desktop Entry]
Type=Application
Name=Flessan Desktop
GenericName=Git Client
Comment=Native Git client built with Rust and Rune
Exec=desktop
Icon=desktop
Terminal=false
Categories=Development;RevisionControl;
StartupWMClass=io.github.flessan.desktop
EOF

cat > "$DIR/README.linux.txt" <<EOF
Flessan Desktop $VERSION (linux-$ARCH)

Per-user installation:
  install -Dm755 desktop ~/.local/bin/desktop
  install -Dm644 desktop.png ~/.local/share/icons/hicolor/256x256/apps/desktop.png
  install -Dm644 desktop.desktop ~/.local/share/applications/desktop.desktop

Ensure ~/.local/bin is on PATH. A graphical X11 or Wayland session and
runtime libraries for GTK 3, D-Bus, fontconfig, ALSA, udev, xkbcommon,
and xkbcommon-x11 are required.

Project: https://github.com/flessan/desktop
EOF

mkdir -p "$(dirname "$OUT")"
tar -czf "$OUT" -C "$WORK" "desktop-$VERSION-linux-$ARCH"
echo "packaged: $OUT"
