#!/usr/bin/env bash
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
echo "Starting AuraPilot 4.0 Universal Setup for macOS..."
if [ -f "$SCRIPT_DIR/install.py" ]; then
  python3 "$SCRIPT_DIR/install.py"
else
  TMP="$(mktemp /tmp/aurapilot_install.XXXXXX.py)"
  curl -fsSL "https://raw.githubusercontent.com/jawedmudassir11-bit/aurapilot/main/install.py" -o "$TMP"
  python3 "$TMP"
  rm -f "$TMP"
fi
echo ""
read -r -p "Press Enter to close this window..." _
