#!/usr/bin/env python3
"""Zero-dependency stdio MCP server exposing AuraPilot tools to AI agents."""
from __future__ import annotations

import json
import os
import pathlib
import sys
import urllib.request
from typing import Any, Dict, List, Optional

TOKEN_PATH = pathlib.Path.home() / ".aurapilot" / "token"
SERVER_INFO_PATH = pathlib.Path.home() / ".aurapilot" / "server.json"


def _base_url() -> str:
    port = int(os.environ.get("AURAPILOT_PORT", "47921"))
    if SERVER_INFO_PATH.exists():
        try:
            info = json.loads(SERVER_INFO_PATH.read_text(encoding="utf-8"))
            port = int(info.get("port", port))
        except Exception:
            pass
    return f"http://127.0.0.1:{port}"


def _api(method: str, path: str, payload: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
    if not TOKEN_PATH.exists():
        raise RuntimeError(
            f"AuraPilot token not found at {TOKEN_PATH}. Launch AuraPilot.app first."
        )
    token = TOKEN_PATH.read_text(encoding="utf-8").strip()
    headers = {"Authorization": f"Bearer {token}"}
    data = None
    if payload is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(_base_url() + path, data=data, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=180.0) as resp:
        return json.loads(resp.read().decode("utf-8"))


TOOLS: List[Dict[str, Any]] = [
    {
        "name": "aurapilot_status",
        "description": "Get AuraPilot status, display geometry, cursor position, blue aura glow state, frontmost app, and macOS permissions.",
        "inputSchema": {"type": "object", "properties": {}},
    },
    {
        "name": "aurapilot_active_app",
        "description": "Get the frontmost macOS application name, bundle identifier, and PID.",
        "inputSchema": {"type": "object", "properties": {}},
    },
    {
        "name": "aurapilot_screenshot",
        "description": "Capture the live screen and return an image plus exact Quartz coordinate mapping.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "maxWidth": {"type": "integer", "default": 1280},
                "quality": {"type": "number", "default": 0.78},
                "includeOverlay": {"type": "boolean", "default": False},
            },
        },
    },
    {
        "name": "aurapilot_move",
        "description": "Smoothly move the mouse cursor with electric-blue screen border glow and fading cursor trail.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "x": {"type": "number"},
                "y": {"type": "number"},
                "nx": {"type": "number", "description": "Normalized 0..1 X coordinate"},
                "ny": {"type": "number", "description": "Normalized 0..1 Y coordinate"},
                "imgX": {"type": "number", "description": "Last screenshot pixel X"},
                "imgY": {"type": "number", "description": "Last screenshot pixel Y"},
                "duration": {"type": "number", "default": 0.35},
                "label": {"type": "string"},
            },
        },
    },
    {
        "name": "aurapilot_click",
        "description": "Click mouse at optional coordinates (shows expanding blue click ripple on screen).",
        "inputSchema": {
            "type": "object",
            "properties": {
                "x": {"type": "number"},
                "y": {"type": "number"},
                "nx": {"type": "number"},
                "ny": {"type": "number"},
                "imgX": {"type": "number"},
                "imgY": {"type": "number"},
                "button": {"type": "string", "enum": ["left", "right", "middle"], "default": "left"},
                "clicks": {"type": "integer", "default": 1},
            },
        },
    },
    {
        "name": "aurapilot_drag",
        "description": "Drag mouse smoothly between two Quartz coordinate points.",
        "inputSchema": {
            "type": "object",
            "required": ["from", "to"],
            "properties": {
                "from": {"type": "object", "properties": {"x": {"type": "number"}, "y": {"type": "number"}}},
                "to": {"type": "object", "properties": {"x": {"type": "number"}, "y": {"type": "number"}}},
                "duration": {"type": "number", "default": 0.55},
            },
        },
    },
    {
        "name": "aurapilot_scroll",
        "description": "Scroll smoothly vertically or horizontally.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "dx": {"type": "integer", "default": 0},
                "dy": {"type": "integer", "default": -120},
                "x": {"type": "number"},
                "y": {"type": "number"},
            },
        },
    },
    {
        "name": "aurapilot_type",
        "description": "Type Unicode text with humanized cadence while the blue border aura glows.",
        "inputSchema": {
            "type": "object",
            "required": ["text"],
            "properties": {
                "text": {"type": "string"},
                "delayMs": {"type": "number", "default": 20},
                "humanize": {"type": "boolean", "default": True},
            },
        },
    },
    {
        "name": "aurapilot_key",
        "description": "Press a key or hotkey chord (e.g., key='n', modifiers=['cmd']).",
        "inputSchema": {
            "type": "object",
            "required": ["key"],
            "properties": {
                "key": {"type": "string"},
                "modifiers": {"type": "array", "items": {"type": "string"}},
                "repeat": {"type": "integer", "default": 1},
            },
        },
    },
    {
        "name": "aurapilot_open_app",
        "description": "Launch or focus a macOS application by name.",
        "inputSchema": {
            "type": "object",
            "required": ["name"],
            "properties": {"name": {"type": "string"}},
        },
    },
    {
        "name": "aurapilot_session",
        "description": "Hold the electric-blue border aura active across a multi-step task.",
        "inputSchema": {
            "type": "object",
            "required": ["active"],
            "properties": {
                "active": {"type": "boolean"},
                "durationSeconds": {"type": "number"},
                "label": {"type": "string"},
            },
        },
    },
    {
        "name": "aurapilot_glow",
        "description": "Toggle blue screen border aura preview or configure badge, trail, ripples, and intensity.",
        "inputSchema": {
            "type": "object",
            "properties": {
                "on": {"type": "boolean"},
                "badge": {"type": "boolean"},
                "trail": {"type": "boolean"},
                "ripples": {"type": "boolean"},
                "intensity": {"type": "number"},
            },
        },
    },
    {
        "name": "aurapilot_pause",
        "description": "Emergency stop all mouse/keyboard control immediately.",
        "inputSchema": {"type": "object", "properties": {}},
    },
    {
        "name": "aurapilot_resume",
        "description": "Resume mouse/keyboard control after pause.",
        "inputSchema": {"type": "object", "properties": {}},
    },
]


def _call_tool(name: str, args: Dict[str, Any]) -> Dict[str, Any]:
    if name == "aurapilot_status":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/status"), indent=2)}]}
    if name == "aurapilot_active_app":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/active_app"), indent=2)}]}
    if name == "aurapilot_screenshot":
        mw = int(args.get("maxWidth", 1280))
        q = float(args.get("quality", 0.78))
        inc = "true" if args.get("includeOverlay", False) else "false"
        res = _api("GET", f"/api/screenshot?format=jpeg&maxWidth={mw}&quality={q}&includeOverlay={inc}")
        b64 = res.pop("imageBase64")
        return {
            "content": [
                {"type": "image", "data": b64, "mimeType": "image/jpeg"},
                {"type": "text", "text": json.dumps(res)},
            ]
        }
    route_map = {
        "aurapilot_move": "/api/move",
        "aurapilot_click": "/api/click",
        "aurapilot_drag": "/api/drag",
        "aurapilot_scroll": "/api/scroll",
        "aurapilot_type": "/api/type",
        "aurapilot_key": "/api/key",
        "aurapilot_open_app": "/api/open_app",
        "aurapilot_session": "/api/session",
        "aurapilot_glow": "/api/glow",
        "aurapilot_pause": "/api/pause",
        "aurapilot_resume": "/api/resume",
    }
    if name not in route_map:
        return {"isError": True, "content": [{"type": "text", "text": f"Unknown tool: {name}"}]}
    return {"content": [{"type": "text", "text": json.dumps(_api("POST", route_map[name], args), indent=2)}]}


def _reply(msg_id: Any, result: Optional[Dict[str, Any]] = None, error: Optional[Dict[str, Any]] = None) -> None:
    out: Dict[str, Any] = {"jsonrpc": "2.0", "id": msg_id}
    if error is not None:
        out["error"] = error
    else:
        out["result"] = result or {}
    sys.stdout.write(json.dumps(out) + "\n")
    sys.stdout.flush()


def main() -> None:
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            msg = json.loads(line)
        except json.JSONDecodeError:
            continue
        method = msg.get("method")
        msg_id = msg.get("id")
        params = msg.get("params") or {}

        if method == "initialize":
            _reply(msg_id, {
                "protocolVersion": params.get("protocolVersion", "2024-11-05"),
                "capabilities": {"tools": {}},
                "serverInfo": {"name": "aurapilot", "version": "1.0.0"},
            })
        elif method == "notifications/initialized":
            continue
        elif method == "tools/list":
            _reply(msg_id, {"tools": TOOLS})
        elif method == "tools/call":
            try:
                _reply(msg_id, _call_tool(params.get("name", ""), params.get("arguments") or {}))
            except Exception as exc:
                _reply(msg_id, {"isError": True, "content": [{"type": "text", "text": str(exc)}]})
        elif method == "ping":
            _reply(msg_id, {})
        elif msg_id is not None:
            _reply(msg_id, error={"code": -32601, "message": f"Method not found: {method}"})


if __name__ == "__main__":
    main()
