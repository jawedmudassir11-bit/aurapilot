#!/usr/bin/env python3
"""Offline smoke test validating AuraPilot bundle, CLI help, and MCP protocol."""
from __future__ import annotations

import json
import pathlib
import subprocess
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent


def main() -> int:
    # 1. Check built app bundle
    app_bin = ROOT / "AuraPilot.app" / "Contents" / "MacOS" / "AuraPilot"
    assert app_bin.exists(), f"Missing built binary: {app_bin}"
    print("[ok] AuraPilot.app binary exists")

    # 2. Check CLI --help
    cli = subprocess.run(
        [sys.executable, str(ROOT / "bin" / "aurapilot"), "--help"],
        capture_output=True,
        text=True,
        check=True,
    )
    assert "screenshot" in cli.stdout and "glow" in cli.stdout
    print("[ok] CLI help verified")

    # 3. Check MCP stdio initialize + tools/list
    payload = (
        json.dumps({"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {}}) + "\n"
        + json.dumps({"jsonrpc": "2.0", "id": 2, "method": "tools/list", "params": {}}) + "\n"
    )
    mcp = subprocess.run(
        [sys.executable, str(ROOT / "mcp" / "aurapilot_mcp.py")],
        input=payload,
        capture_output=True,
        text=True,
        check=True,
    )
    lines = [json.loads(line) for line in mcp.stdout.strip().splitlines() if line.strip()]
    assert len(lines) == 2, f"Expected 2 MCP responses, got {len(lines)}"
    assert lines[0]["result"]["serverInfo"]["name"] == "aurapilot"
    tools = [t["name"] for t in lines[1]["result"]["tools"]]
    assert "aurapilot_screenshot" in tools and "aurapilot_glow" in tools and "aurapilot_type" in tools
    print(f"[ok] MCP server verified ({len(tools)} tools exposed)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
