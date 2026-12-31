#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "$0")" && pwd)"
APP_BUNDLE="$ROOT_DIR/LumenDesk.app"
MACOS_DIR="$APP_BUNDLE/Contents/MacOS"
RES_DIR="$APP_BUNDLE/Contents/Resources"
VERSION="${LUMENDESK_VERSION:-7.2.0}"
UNIVERSAL="${UNIVERSAL:-0}"
BUILD_DMG="${BUILD_DMG:-0}"

echo "[1/5] Preparing LumenDesk.app bundle (v${VERSION})..."
rm -rf "$APP_BUNDLE" "$ROOT_DIR/AuraPilot.app"
mkdir -p "$MACOS_DIR" "$RES_DIR" "$RES_DIR/packs"
cp "$ROOT_DIR/Info.plist" "$APP_BUNDLE/Contents/Info.plist"
cp "$ROOT_DIR/windows/tool_packs.py" "$ROOT_DIR/windows/excel_pack.py" "$ROOT_DIR/windows/office_minecraft_packs.py" "$ROOT_DIR/windows/mac_native_packs.py" "$ROOT_DIR/windows/system_catalog_1000.py" "$ROOT_DIR/windows/mc_rcon.py" "$RES_DIR/packs/"
if [ -f "$ROOT_DIR/assets/AppIcon.icns" ]; then
  cp "$ROOT_DIR/assets/AppIcon.icns" "$RES_DIR/AppIcon.icns"
fi

echo "[2/5] Compiling Swift sources..."
SDK_PATH="$(xcrun --show-sdk-path)"
MODULE_CACHE="${LUMENDESK_MODULE_CACHE:-/tmp/lumendesk-module-cache}"
mkdir -p "$MODULE_CACHE"

FRAMEWORKS=(
  -framework AppKit
  -framework ApplicationServices
  -framework AVFAudio
  -framework AVFoundation
  -framework Carbon
  -framework Combine
  -framework CoreAudio
  -framework CoreGraphics
  -framework CoreImage
  -framework CoreMedia
  -framework CoreVideo
  -framework CryptoKit
  -framework Foundation
  -framework ImageIO
  -framework Network
  -framework QuartzCore
  -framework ScreenCaptureKit
  -framework Speech
  -framework SwiftUI
  -framework UniformTypeIdentifiers
  -framework Vision
)

compile_arch() {
  local arch="$1"
  local out="$2"
  echo "  -> Compiling ${arch}..."
  swiftc \
    -swift-version 5 \
    -O \
    -sdk "$SDK_PATH" \
    -module-cache-path "$MODULE_CACHE" \
    -target "${arch}-apple-macosx14.0" \
    "${FRAMEWORKS[@]}" \
    -o "$out" \
    "$ROOT_DIR"/Sources/*.swift
}

if [ "$UNIVERSAL" = "1" ]; then
  TMP_ARM="/tmp/LumenDesk-arm64-$$"
  TMP_X64="/tmp/LumenDesk-x86_64-$$"
  compile_arch "arm64" "$TMP_ARM"
  compile_arch "x86_64" "$TMP_X64"
  echo "  -> Creating Universal Binary (arm64 + x86_64) via lipo..."
  lipo -create -output "$MACOS_DIR/LumenDesk" "$TMP_ARM" "$TMP_X64"
  rm -f "$TMP_ARM" "$TMP_X64"
  file "$MACOS_DIR/LumenDesk"
else
  compile_arch "$(uname -m)" "$MACOS_DIR/LumenDesk"
fi

echo "[3/5] Signing LumenDesk.app..."
SIGN_ID="${LUMENDESK_SIGN_IDENTITY:--}"
codesign --force --deep --sign "$SIGN_ID" --identifier "com.lumendesk.agent" "$APP_BUNDLE"
if [ "$SIGN_ID" = "-" ]; then
  echo "  (Note: ad-hoc signed. Set LUMENDESK_SIGN_IDENTITY='Your Cert' to preserve macOS TCC permissions across rebuilds.)"
fi

echo "[4/5] Setting executable permissions..."
chmod +x "$ROOT_DIR/bin/lumendesk" "$ROOT_DIR/mcp/lumendesk_mcp.py" "$ROOT_DIR/scripts/connect_antigravity.py" "$ROOT_DIR/windows/lumendesk_win.py" "$ROOT_DIR/install.py" "$ROOT_DIR/Setup-LumenDesk.command" 2>/dev/null || true

if [ "$BUILD_DMG" = "1" ]; then
  DMG_NAME="LumenDesk-macOS-v${VERSION}-Universal.dmg"
  DMG_STAGE="/tmp/lumendesk-dmg-stage-$$"
  echo "[5/5] Packaging ${DMG_NAME}..."
  rm -rf "$DMG_STAGE" "$ROOT_DIR/$DMG_NAME"
  mkdir -p "$DMG_STAGE"
  cp -R "$APP_BUNDLE" "$DMG_STAGE/"
  ln -s /Applications "$DMG_STAGE/Applications"
  hdiutil create -volname "LumenDesk" -srcfolder "$DMG_STAGE" -ov -format UDZO "$ROOT_DIR/$DMG_NAME"
  rm -rf "$DMG_STAGE"
  echo "DMG ready: $ROOT_DIR/$DMG_NAME"
else
  echo "[5/5] Skipping DMG (set BUILD_DMG=1 to package Universal .dmg)."
fi

echo "Build complete: $APP_BUNDLE"
