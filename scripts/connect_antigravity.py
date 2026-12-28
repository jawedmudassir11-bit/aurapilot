#!/usr/bin/env python3
"""Safely register AuraPilot MCP server in ~/.gemini/config/mcp_config.json."""
from __future__ import annotations

import json
import pathlib
import sys


def main() -> int:
    repo_root = pathlib.Path(__file__).resolve().parent.parent
    mcp_script = str(repo_root / "mcp" / "aurapilot_mcp.py")
    cfg_path = pathlib.Path.home() / ".gemini" / "config" / "mcp_config.json"
    cfg_path.parent.mkdir(parents=True, exist_ok=True)

    data = {}
    if cfg_path.exists():
        raw = cfg_path.read_text(encoding="utf-8").strip()
        if raw:
            data = json.loads(raw)

    servers = data.setdefault("mcpServers", {})
    servers["aurapilot"] = {
        "command": "/usr/bin/python3",
        "args": [mcp_script],
    }

    cfg_path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    print(f"Registered 'aurapilot' MCP server in {cfg_path}")
    print(json.dumps(servers["aurapilot"], indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
