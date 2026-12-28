#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
APP_BUNDLE="$ROOT_DIR/LumenDesk.app"
MACOS_DIR="$APP_BUNDLE/Contents/MacOS"
RES_DIR="$APP_BUNDLE/Contents/Resources"

echo "[1/4] Preparing LumenDesk.app bundle..."
rm -rf "$APP_BUNDLE" "$ROOT_DIR/AuraPilot.app"
mkdir -p "$MACOS_DIR" "$RES_DIR"
cp "$ROOT_DIR/Info.plist" "$APP_BUNDLE/Contents/Info.plist"
if [ -f "$ROOT_DIR/assets/AppIcon.icns" ]; then
  cp "$ROOT_DIR/assets/AppIcon.icns" "$RES_DIR/AppIcon.icns"
fi

echo "[2/4] Compiling Swift sources..."
SDK_PATH="$(xcrun --show-sdk-path)"
ARCH="$(uname -m)"
MODULE_CACHE="${LUMENDESK_MODULE_CACHE:-/tmp/lumendesk-module-cache}"
mkdir -p "$MODULE_CACHE"

swiftc \
  -swift-version 5 \
  -O \
  -sdk "$SDK_PATH" \
  -module-cache-path "$MODULE_CACHE" \
  -target "${ARCH}-apple-macosx14.0" \
  -framework AppKit \
  -framework ApplicationServices \
  -framework AVFAudio \
  -framework AVFoundation \
  -framework Carbon \
  -framework Combine \
  -framework CoreAudio \
  -framework CoreGraphics \
  -framework CoreMedia \
  -framework CoreVideo \
  -framework Foundation \
  -framework ImageIO \
  -framework Network \
  -framework QuartzCore \
  -framework ScreenCaptureKit \
  -framework Speech \
  -framework SwiftUI \
  -framework UniformTypeIdentifiers \
  -o "$MACOS_DIR/LumenDesk" \
  "$ROOT_DIR"/Sources/*.swift

echo "[3/4] Signing LumenDesk.app..."
SIGN_ID="${LUMENDESK_SIGN_IDENTITY:--}"
codesign --force --deep --sign "$SIGN_ID" --identifier "com.lumendesk.agent" "$APP_BUNDLE"
if [ "$SIGN_ID" = "-" ]; then
  echo "  (Note: ad-hoc signed. Set LUMENDESK_SIGN_IDENTITY='Your Cert' to preserve macOS TCC permissions across rebuilds.)"
fi

echo "[4/4] Setting executable permissions..."
chmod +x "$ROOT_DIR/bin/lumendesk" "$ROOT_DIR/mcp/lumendesk_mcp.py" "$ROOT_DIR/scripts/connect_antigravity.py" "$ROOT_DIR/windows/lumendesk_win.py" "$ROOT_DIR/install.py" "$ROOT_DIR/Setup-LumenDesk.command" 2>/dev/null || true

echo "Build complete: $APP_BUNDLE"
