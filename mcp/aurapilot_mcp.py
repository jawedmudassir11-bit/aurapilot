#!/usr/bin/env python3
"""Zero-dependency stdio MCP server exposing all 24 AuraPilot 2.0 tools."""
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
        raise RuntimeError(f"AuraPilot token not found at {TOKEN_PATH}. Launch AuraPilot.app first.")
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
    {"name": "aurapilot_status", "description": "Get AuraPilot 2.0 status, displays, cursor, aura theme, held game keys, voice/audio levels, and permissions.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "aurapilot_active_app", "description": "Get the frontmost macOS app name, bundle ID, and PID.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "aurapilot_apps", "description": "List all running macOS applications.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "aurapilot_windows", "description": "List all visible on-screen macOS windows with titles and exact screen bounds.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "aurapilot_app_action", "description": "Manage apps: launch, focus, hide, unhide, quit, or open_url.", "inputSchema": {"type": "object", "required": ["action", "target"], "properties": {"action": {"type": "string", "enum": ["launch", "focus", "hide", "unhide", "quit", "open_url"]}, "target": {"type": "string"}}}},
    {"name": "aurapilot_clipboard", "description": "Read or write the macOS clipboard.", "inputSchema": {"type": "object", "properties": {"text": {"type": "string", "description": "Omit to read clipboard; provide to set clipboard."}}}},
    {"name": "aurapilot_screenshot", "description": "Capture the live screen (supports multi-display ID + motion diff % + Retina coordinate mapping).", "inputSchema": {"type": "object", "properties": {"maxWidth": {"type": "integer", "default": 1280}, "quality": {"type": "number", "default": 0.78}, "includeOverlay": {"type": "boolean", "default": False}, "displayId": {"type": "integer"}}}},
    {"name": "aurapilot_move", "description": "Smoothly move the mouse cursor with glowing aura border and fading cursor trail.", "inputSchema": {"type": "object", "properties": {"x": {"type": "number"}, "y": {"type": "number"}, "nx": {"type": "number"}, "ny": {"type": "number"}, "imgX": {"type": "number"}, "imgY": {"type": "number"}, "duration": {"type": "number", "default": 0.35}, "label": {"type": "string"}}}},
    {"name": "aurapilot_click", "description": "Click mouse with expanding aura ripple.", "inputSchema": {"type": "object", "properties": {"x": {"type": "number"}, "y": {"type": "number"}, "nx": {"type": "number"}, "ny": {"type": "number"}, "imgX": {"type": "number"}, "imgY": {"type": "number"}, "button": {"type": "string", "enum": ["left", "right", "middle"], "default": "left"}, "clicks": {"type": "integer", "default": 1}}}},
    {"name": "aurapilot_drag", "description": "Drag mouse smoothly between two Quartz points.", "inputSchema": {"type": "object", "required": ["from", "to"], "properties": {"from": {"type": "object"}, "to": {"type": "object"}, "duration": {"type": "number", "default": 0.55}}}},
    {"name": "aurapilot_scroll", "description": "Scroll horizontally or vertically.", "inputSchema": {"type": "object", "properties": {"dx": {"type": "integer", "default": 0}, "dy": {"type": "integer", "default": -120}, "x": {"type": "number"}, "y": {"type": "number"}}}},
    {"name": "aurapilot_type", "description": "Type Unicode text with humanized cadence.", "inputSchema": {"type": "object", "required": ["text"], "properties": {"text": {"type": "string"}, "delayMs": {"type": "number", "default": 18}, "humanize": {"type": "boolean", "default": True}}}},
    {"name": "aurapilot_key", "description": "Press a key or hotkey chord.", "inputSchema": {"type": "object", "required": ["key"], "properties": {"key": {"type": "string"}, "modifiers": {"type": "array", "items": {"type": "string"}}, "repeat": {"type": "integer", "default": 1}}}},
    {"name": "aurapilot_open_app", "description": "Launch or focus a macOS application by name.", "inputSchema": {"type": "object", "required": ["name"], "properties": {"name": {"type": "string"}}}},
    {"name": "aurapilot_game_key_hold", "description": "Game Mode: hold a key down for exact milliseconds (WASD, arrows, space, shift, etc.).", "inputSchema": {"type": "object", "required": ["key"], "properties": {"key": {"type": "string"}, "durationMs": {"type": "number", "default": 300}, "modifiers": {"type": "array", "items": {"type": "string"}}}}},
    {"name": "aurapilot_game_combo", "description": "Game Mode: hold multiple keys simultaneously (e.g., ['w', 'd', 'shift']).", "inputSchema": {"type": "object", "required": ["keys"], "properties": {"keys": {"type": "array", "items": {"type": "string"}}, "durationMs": {"type": "number", "default": 280}}}},
    {"name": "aurapilot_game_mouse_rel", "description": "Game Mode: relative mouse delta movement for FPS / 3D camera look.", "inputSchema": {"type": "object", "required": ["dx", "dy"], "properties": {"dx": {"type": "number"}, "dy": {"type": "number"}, "steps": {"type": "integer", "default": 6}, "durationMs": {"type": "number", "default": 80}}}},
    {"name": "aurapilot_game_rapid_click", "description": "Game Mode: high-speed rapid burst clicking at current cursor or target coordinates.", "inputSchema": {"type": "object", "properties": {"x": {"type": "number"}, "y": {"type": "number"}, "imgX": {"type": "number"}, "imgY": {"type": "number"}, "button": {"type": "string", "default": "left"}, "count": {"type": "integer", "default": 5}, "intervalMs": {"type": "number", "default": 55}}}},
    {"name": "aurapilot_game_sequence", "description": "Game Mode: execute a fast multi-step gameplay/macro sequence (move, click, key_hold, key_combo, mouse_rel, wait, type).", "inputSchema": {"type": "object", "required": ["steps"], "properties": {"steps": {"type": "array", "items": {"type": "object"}}}}},
    {"name": "aurapilot_game_release_all", "description": "Game Mode safety: release all currently held keys immediately.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "aurapilot_voice_speak", "description": "Speak text aloud using macOS text-to-speech.", "inputSchema": {"type": "object", "required": ["text"], "properties": {"text": {"type": "string"}, "rate": {"type": "number", "default": 0.5}}}},
    {"name": "aurapilot_voice_latest", "description": "Read latest microphone voice transcript and queued spoken commands for the AI agent.", "inputSchema": {"type": "object", "properties": {"pop": {"type": "boolean", "default": False}}}},
    {"name": "aurapilot_config", "description": "Customize AuraPilot theme (electric_blue, cyber_cyan, aurora_violet, stealth_emerald, solar_amber, crimson_turbo, or custom hex), border sliders, gameMode, audioReactive, or open Studio UI.", "inputSchema": {"type": "object", "properties": {"themeID": {"type": "string"}, "primaryHex": {"type": "string"}, "secondaryHex": {"type": "string"}, "accentHex": {"type": "string"}, "glowIntensity": {"type": "number"}, "borderThickness": {"type": "number"}, "edgeGlowDepth": {"type": "number"}, "orbitSpeed": {"type": "number"}, "cornerRadius": {"type": "number"}, "gameMode": {"type": "boolean"}, "audioReactive": {"type": "boolean"}, "openStudio": {"type": "boolean"}}}},
    {"name": "aurapilot_reflex", "description": "Execute a natural-language command locally on-device in <10ms (walk, stop walking, turn left/right, jump, mine, place, open/close app, copy/paste/undo/save, type <text>, theme switches, Minecraft day/weather).", "inputSchema": {"type": "object", "required": ["command"], "properties": {"command": {"type": "string"}}}},
    {"name": "aurapilot_voice_mode", "description": "Set Voice Control mode: 'reflex' (<10ms instant local commands), 'dictation' (live keystroke typing), or 'hybrid' (reflex + AI queue).", "inputSchema": {"type": "object", "required": ["mode"], "properties": {"mode": {"type": "string", "enum": ["reflex", "dictation", "hybrid"]}}}},
    {"name": "aurapilot_session", "description": "Hold the aura border active across a multi-step task.", "inputSchema": {"type": "object", "required": ["active"], "properties": {"active": {"type": "boolean"}, "durationSeconds": {"type": "number"}, "label": {"type": "string"}}}},
]


def _call_tool(name: str, args: Dict[str, Any]) -> Dict[str, Any]:
    if name == "aurapilot_status":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/status"), indent=2)}]}
    if name == "aurapilot_active_app":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/active_app"), indent=2)}]}
    if name == "aurapilot_apps":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/apps"), indent=2)}]}
    if name == "aurapilot_windows":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/windows"), indent=2)}]}
    if name == "aurapilot_clipboard":
        if "text" in args:
            return {"content": [{"type": "text", "text": json.dumps(_api("POST", "/api/clipboard", {"text": args["text"]}), indent=2)}]}
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/clipboard"), indent=2)}]}
    if name == "aurapilot_voice_latest":
        pop = "true" if args.get("pop", False) else "false"
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", f"/api/voice/latest?pop={pop}"), indent=2)}]}
    if name == "aurapilot_screenshot":
        mw = int(args.get("maxWidth", 1280))
        q = float(args.get("quality", 0.78))
        inc = "true" if args.get("includeOverlay", False) else "false"
        did = f"&displayId={int(args['displayId'])}" if "displayId" in args else ""
        res = _api("GET", f"/api/screenshot?format=jpeg&maxWidth={mw}&quality={q}&includeOverlay={inc}{did}")
        b64 = res.pop("imageBase64")
        return {"content": [{"type": "image", "data": b64, "mimeType": "image/jpeg"}, {"type": "text", "text": json.dumps(res)}]}
    if name == "aurapilot_config":
        open_studio = args.pop("openStudio", False)
        out = {}
        if args:
            out["config"] = _api("POST", "/api/config", args)
        if open_studio:
            out["studio"] = _api("POST", "/api/studio", {})
        if not args and not open_studio:
            out = _api("GET", "/api/config")
        return {"content": [{"type": "text", "text": json.dumps(out, indent=2)}]}

    route_map = {
        "aurapilot_app_action": "/api/app_action",
        "aurapilot_move": "/api/move",
        "aurapilot_click": "/api/click",
        "aurapilot_drag": "/api/drag",
        "aurapilot_scroll": "/api/scroll",
        "aurapilot_type": "/api/type",
        "aurapilot_key": "/api/key",
        "aurapilot_open_app": "/api/open_app",
        "aurapilot_game_key_hold": "/api/game/key_hold",
        "aurapilot_game_combo": "/api/game/combo",
        "aurapilot_game_mouse_rel": "/api/game/mouse_rel",
        "aurapilot_game_rapid_click": "/api/game/rapid_click",
        "aurapilot_game_sequence": "/api/game/sequence",
        "aurapilot_game_release_all": "/api/game/release_all",
        "aurapilot_voice_speak": "/api/voice/speak",
        "aurapilot_reflex": "/api/reflex",
        "aurapilot_voice_mode": "/api/voice/mode",
        "aurapilot_session": "/api/session",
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
                "serverInfo": {"name": "aurapilot", "version": "3.0.0"},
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
