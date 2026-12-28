#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
APP_BUNDLE="$ROOT_DIR/AuraPilot.app"
MACOS_DIR="$APP_BUNDLE/Contents/MacOS"
RES_DIR="$APP_BUNDLE/Contents/Resources"

echo "[1/4] Preparing AuraPilot.app bundle (v4.0 Liquid Glass)..."
rm -rf "$APP_BUNDLE"
mkdir -p "$MACOS_DIR" "$RES_DIR"
cp "$ROOT_DIR/Info.plist" "$APP_BUNDLE/Contents/Info.plist"

echo "[2/4] Compiling Swift sources..."
SDK_PATH="$(xcrun --show-sdk-path)"
ARCH="$(uname -m)"
MODULE_CACHE="${AURAPILOT_MODULE_CACHE:-/tmp/aurapilot-module-cache}"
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
  -framework Foundation \
  -framework ImageIO \
  -framework Network \
  -framework QuartzCore \
  -framework ScreenCaptureKit \
  -framework Speech \
  -framework SwiftUI \
  -framework UniformTypeIdentifiers \
  -o "$MACOS_DIR/AuraPilot" \
  "$ROOT_DIR"/Sources/*.swift

echo "[3/4] Signing AuraPilot.app..."
SIGN_ID="${AURAPILOT_SIGN_IDENTITY:--}"
codesign --force --deep --sign "$SIGN_ID" --identifier "com.aurapilot.agent" "$APP_BUNDLE"
if [ "$SIGN_ID" = "-" ]; then
  echo "  (Note: ad-hoc signed. Set AURAPILOT_SIGN_IDENTITY='Your Cert' to preserve macOS TCC permissions across rebuilds.)"
fi

echo "[4/4] Setting executable permissions..."
chmod +x "$ROOT_DIR/bin/aurapilot" "$ROOT_DIR/mcp/aurapilot_mcp.py" "$ROOT_DIR/scripts/connect_antigravity.py" "$ROOT_DIR/tests/journal_demo.py" "$ROOT_DIR/tests/smoke_test.py"

echo "Build complete: $APP_BUNDLE"
