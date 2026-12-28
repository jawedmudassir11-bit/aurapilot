#!/usr/bin/env bash
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
echo "Starting LumenDesk Setup for macOS..."
if [ -f "$SCRIPT_DIR/install.py" ]; then
  python3 "$SCRIPT_DIR/install.py"
else
  TMP="$(mktemp /tmp/lumendesk_install.XXXXXX.py)"
  curl -fsSL "https://raw.githubusercontent.com/jawedmudassir11-bit/aurapilot/main/install.py" -o "$TMP"
  python3 "$TMP"
  rm -f "$TMP"
fi
echo ""
read -r -p "Press Enter to close..." _
