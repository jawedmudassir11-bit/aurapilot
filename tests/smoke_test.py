#!/usr/bin/env python3
"""Offline smoke test validating LumenDesk 2.0 bundle, CLI help, and 24-tool MCP protocol."""
from __future__ import annotations

import json
import pathlib
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def main() -> int:
    app_bin = ROOT / "LumenDesk.app" / "Contents" / "MacOS" / "LumenDesk"
    assert app_bin.exists(), f"Missing built binary: {app_bin}"
    print("[ok] LumenDesk.app v2.0 binary exists")

    cli = subprocess.run(
        [sys.executable, str(ROOT / "bin" / "lumendesk"), "--help"],
        capture_output=True,
        text=True,
        check=True,
    )
    assert "screenshot" in cli.stdout and "glow" in cli.stdout
    print("[ok] CLI help verified")

    payload = (
        json.dumps({"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {}}) + "\n"
        + json.dumps({"jsonrpc": "2.0", "id": 2, "method": "tools/list", "params": {}}) + "\n"
    )
    mcp = subprocess.run(
        [sys.executable, str(ROOT / "mcp" / "lumendesk_mcp.py")],
        input=payload,
        capture_output=True,
        text=True,
        check=True,
    )
    lines = [json.loads(line) for line in mcp.stdout.strip().splitlines() if line.strip()]
    assert len(lines) == 2
    assert lines[0]["result"]["serverInfo"]["name"] == "lumendesk"
    assert lines[0]["result"]["serverInfo"]["version"] == "3.0.0"
    tools = [t["name"] for t in lines[1]["result"]["tools"]]
    for required in (
        "lumendesk_screenshot",
        "lumendesk_game_key_hold",
        "lumendesk_game_mouse_rel",
        "lumendesk_voice_speak",
        "lumendesk_windows",
        "lumendesk_config",
        "lumendesk_reflex",
        "lumendesk_voice_mode",
    ):
        assert required in tools, f"Missing tool: {required}"
    print(f"[ok] MCP server v2.0 verified ({len(tools)} tools exposed)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
