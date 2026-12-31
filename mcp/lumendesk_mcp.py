#!/usr/bin/env python3
"""Zero-dependency stdio MCP server exposing all 50 LumenDesk 7.1.0 tools (macOS & Windows, Bank-Safe locked)."""
from __future__ import annotations

import json
import os
import pathlib
import sys
import urllib.request
from typing import Any, Dict, List, Optional

TOKEN_PATH = pathlib.Path.home() / ".lumendesk" / "token"
SERVER_INFO_PATH = pathlib.Path.home() / ".lumendesk" / "server.json"


def _clean_token(raw: str) -> str:
    t = (raw or "").replace("\ufeff", "").replace("\u200b", "").strip()
    t = t.strip('"').strip("'").strip()
    if t.lower().startswith("bearer "):
        t = t[7:].strip().strip('"').strip("'").strip()
    return t


def _base_url() -> str:
    preferred = int(os.environ.get("LUMENDESK_PORT", "47921"))
    if SERVER_INFO_PATH.exists():
        try:
            info = json.loads(SERVER_INFO_PATH.read_text(encoding="utf-8-sig"))
            preferred = int(info.get("port", preferred))
        except Exception:
            pass
    for p in [preferred] + [x for x in range(47921, 47927) if x != preferred]:
        try:
            with urllib.request.urlopen(f"http://127.0.0.1:{p}/health", timeout=0.6) as r:
                body = r.read().decode("utf-8", errors="ignore")
                if r.status == 200 and "lumen" in body.lower():
                    return f"http://127.0.0.1:{p}"
        except Exception:
            continue
    return f"http://127.0.0.1:{preferred}"


def _api(method: str, path: str, payload: Optional[Dict[str, Any]] = None) -> Dict[str, Any]:
    if not TOKEN_PATH.exists():
        raise RuntimeError(f"LumenDesk token not found at {TOKEN_PATH}. Launch LumenDesk first.")
    token = _clean_token(TOKEN_PATH.read_text(encoding="utf-8-sig", errors="ignore"))
    headers = {"Authorization": f"Bearer {token}"}
    data = None
    if payload is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(_base_url() + path, data=data, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=180.0) as resp:
        return json.loads(resp.read().decode("utf-8"))


TOOLS: List[Dict[str, Any]] = [
    {"name": "lumendesk_status", "description": "Get LumenDesk 2.0 status, displays, cursor, aura theme, held game keys, voice/audio levels, and permissions.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "lumendesk_active_app", "description": "Get the frontmost macOS app name, bundle ID, and PID.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "lumendesk_apps", "description": "List all running macOS applications.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "lumendesk_windows", "description": "List all visible on-screen macOS windows with titles and exact screen bounds.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "lumendesk_app_action", "description": "Manage apps: launch, focus, hide, unhide, quit, or open_url.", "inputSchema": {"type": "object", "required": ["action", "target"], "properties": {"action": {"type": "string", "enum": ["launch", "focus", "hide", "unhide", "quit", "open_url"]}, "target": {"type": "string"}}}},
    {"name": "lumendesk_clipboard", "description": "Read or write the macOS clipboard.", "inputSchema": {"type": "object", "properties": {"text": {"type": "string", "description": "Omit to read clipboard; provide to set clipboard."}}}},
    {"name": "lumendesk_screenshot", "description": "Capture the live screen (supports multi-display ID + motion diff % + Retina coordinate mapping).", "inputSchema": {"type": "object", "properties": {"maxWidth": {"type": "integer", "default": 1280}, "quality": {"type": "number", "default": 0.78}, "includeOverlay": {"type": "boolean", "default": False}, "displayId": {"type": "integer"}}}},
    {"name": "lumendesk_move", "description": "Smoothly move the mouse cursor with glowing aura border and fading cursor trail.", "inputSchema": {"type": "object", "properties": {"x": {"type": "number"}, "y": {"type": "number"}, "nx": {"type": "number"}, "ny": {"type": "number"}, "imgX": {"type": "number"}, "imgY": {"type": "number"}, "duration": {"type": "number", "default": 0.35}, "label": {"type": "string"}}}},
    {"name": "lumendesk_click", "description": "Click mouse with expanding aura ripple.", "inputSchema": {"type": "object", "properties": {"x": {"type": "number"}, "y": {"type": "number"}, "nx": {"type": "number"}, "ny": {"type": "number"}, "imgX": {"type": "number"}, "imgY": {"type": "number"}, "button": {"type": "string", "enum": ["left", "right", "middle"], "default": "left"}, "clicks": {"type": "integer", "default": 1}}}},
    {"name": "lumendesk_drag", "description": "Drag mouse smoothly between two Quartz points.", "inputSchema": {"type": "object", "required": ["from", "to"], "properties": {"from": {"type": "object"}, "to": {"type": "object"}, "duration": {"type": "number", "default": 0.55}}}},
    {"name": "lumendesk_scroll", "description": "Scroll horizontally or vertically.", "inputSchema": {"type": "object", "properties": {"dx": {"type": "integer", "default": 0}, "dy": {"type": "integer", "default": -120}, "x": {"type": "number"}, "y": {"type": "number"}}}},
    {"name": "lumendesk_type", "description": "Type Unicode text with humanized cadence.", "inputSchema": {"type": "object", "required": ["text"], "properties": {"text": {"type": "string"}, "delayMs": {"type": "number", "default": 18}, "humanize": {"type": "boolean", "default": True}}}},
    {"name": "lumendesk_key", "description": "Press a key or hotkey chord.", "inputSchema": {"type": "object", "required": ["key"], "properties": {"key": {"type": "string"}, "modifiers": {"type": "array", "items": {"type": "string"}}, "repeat": {"type": "integer", "default": 1}}}},
    {"name": "lumendesk_open_app", "description": "Launch or focus a macOS application by name.", "inputSchema": {"type": "object", "required": ["name"], "properties": {"name": {"type": "string"}}}},
    {"name": "lumendesk_game_key_hold", "description": "Game Mode: hold a key down for exact milliseconds (WASD, arrows, space, shift, etc.).", "inputSchema": {"type": "object", "required": ["key"], "properties": {"key": {"type": "string"}, "durationMs": {"type": "number", "default": 300}, "modifiers": {"type": "array", "items": {"type": "string"}}}}},
    {"name": "lumendesk_game_combo", "description": "Game Mode: hold multiple keys simultaneously (e.g., ['w', 'd', 'shift']).", "inputSchema": {"type": "object", "required": ["keys"], "properties": {"keys": {"type": "array", "items": {"type": "string"}}, "durationMs": {"type": "number", "default": 280}}}},
    {"name": "lumendesk_game_mouse_rel", "description": "Game Mode: relative mouse delta movement for FPS / 3D camera look.", "inputSchema": {"type": "object", "required": ["dx", "dy"], "properties": {"dx": {"type": "number"}, "dy": {"type": "number"}, "steps": {"type": "integer", "default": 6}, "durationMs": {"type": "number", "default": 80}}}},
    {"name": "lumendesk_game_rapid_click", "description": "Game Mode: high-speed rapid burst clicking at current cursor or target coordinates.", "inputSchema": {"type": "object", "properties": {"x": {"type": "number"}, "y": {"type": "number"}, "imgX": {"type": "number"}, "imgY": {"type": "number"}, "button": {"type": "string", "default": "left"}, "count": {"type": "integer", "default": 5}, "intervalMs": {"type": "number", "default": 55}}}},
    {"name": "lumendesk_game_sequence", "description": "Game Mode: execute a fast multi-step gameplay/macro sequence (move, click, key_hold, key_combo, mouse_rel, wait, type).", "inputSchema": {"type": "object", "required": ["steps"], "properties": {"steps": {"type": "array", "items": {"type": "object"}}}}},
    {"name": "lumendesk_game_release_all", "description": "Game Mode safety: release all currently held keys immediately.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "lumendesk_voice_speak", "description": "Speak text aloud using macOS text-to-speech.", "inputSchema": {"type": "object", "required": ["text"], "properties": {"text": {"type": "string"}, "rate": {"type": "number", "default": 0.5}}}},
    {"name": "lumendesk_voice_latest", "description": "Read latest microphone voice transcript and queued spoken commands for the AI agent.", "inputSchema": {"type": "object", "properties": {"pop": {"type": "boolean", "default": False}}}},
    {"name": "lumendesk_config", "description": "Customize LumenDesk theme (electric_blue, cyber_cyan, aurora_violet, stealth_emerald, solar_amber, crimson_turbo, or custom hex), border sliders, gameMode, audioReactive, or open Studio UI.", "inputSchema": {"type": "object", "properties": {"themeID": {"type": "string"}, "primaryHex": {"type": "string"}, "secondaryHex": {"type": "string"}, "accentHex": {"type": "string"}, "glowIntensity": {"type": "number"}, "borderThickness": {"type": "number"}, "edgeGlowDepth": {"type": "number"}, "orbitSpeed": {"type": "number"}, "cornerRadius": {"type": "number"}, "gameMode": {"type": "boolean"}, "audioReactive": {"type": "boolean"}, "openStudio": {"type": "boolean"}}}},
    {"name": "lumendesk_reflex", "description": "Execute a natural-language command locally on-device in <10ms (walk, stop walking, turn left/right, jump, mine, place, open/close app, copy/paste/undo/save, type <text>, theme switches, Minecraft day/weather).", "inputSchema": {"type": "object", "required": ["command"], "properties": {"command": {"type": "string"}}}},
    {"name": "lumendesk_voice_mode", "description": "Set Voice Control mode: 'reflex' (<10ms instant local commands), 'dictation' (live keystroke typing), or 'hybrid' (reflex + AI queue).", "inputSchema": {"type": "object", "required": ["mode"], "properties": {"mode": {"type": "string", "enum": ["reflex", "dictation", "hybrid"]}}}},
    {"name": "lumendesk_session", "description": "Hold the aura border active across a multi-step task.", "inputSchema": {"type": "object", "required": ["active"], "properties": {"active": {"type": "boolean"}, "durationSeconds": {"type": "number"}, "label": {"type": "string"}}}},
    {"name": "lumendesk_diagnostics", "description": "Run LumenDesk 6.0 self-test diagnostics (DPI, monitors, capture backend, CORS, port, held keys, uptime).", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "lumendesk_zoom_crop", "description": "Capture a 560x560 3x magnified reticle crop with 0.01/0.02 precision ruler ticks around (nx, ny).", "inputSchema": {"type": "object", "required": ["nx", "ny"], "properties": {"nx": {"type": "number"}, "ny": {"type": "number"}, "cropFraction": {"type": "number", "default": 0.22}, "displayId": {"type": "integer"}}}},
    {"name": "lumendesk_game_burst", "description": "Execute a fast 18ms-paced sequence of game inputs (key_hold, combo, click, mouse_rel, wait) in one round-trip.", "inputSchema": {"type": "object", "required": ["steps"], "properties": {"steps": {"type": "array", "items": {"type": "object"}}}}},
    {"name": "lumendesk_macros_list", "description": "List saved persistent local desktop macros.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "lumendesk_macro_save", "description": "Save a named multi-step local macro on disk for zero-API replay.", "inputSchema": {"type": "object", "required": ["name", "steps"], "properties": {"name": {"type": "string"}, "steps": {"type": "array", "items": {"type": "object"}}}}},
    {"name": "lumendesk_macro_run", "description": "Replay a saved local macro by name.", "inputSchema": {"type": "object", "required": ["name"], "properties": {"name": {"type": "string"}}}},
    {"name": "lumendesk_ui_tree", "description": "Read foreground OS UI element tree (IDs, labels, exact nx/ny). Hard-blocked on banking windows!", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "lumendesk_click_element", "description": "Click an element from ui_tree directly by ID or label.", "inputSchema": {"type": "object", "properties": {"id": {"type": "integer"}, "query": {"type": "string"}}}},
    {"name": "lumendesk_window_action", "description": "Minimize, maximize, restore, snap_left, snap_right, move_resize, or close foreground window.", "inputSchema": {"type": "object", "required": ["action"], "properties": {"action": {"type": "string"}, "x": {"type": "integer"}, "y": {"type": "integer"}, "width": {"type": "integer"}, "height": {"type": "integer"}}}},
    {"name": "lumendesk_system_info", "description": "Read OS, Python, disk free GB, available RAM MB, uptime, and front window.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "lumendesk_system_volume", "description": "Adjust system volume (up, down, mute).", "inputSchema": {"type": "object", "required": ["action"], "properties": {"action": {"type": "string"}, "steps": {"type": "integer"}}}},
    {"name": "lumendesk_fs_list", "description": "List files inside sandboxed Downloads/Desktop/Documents only.", "inputSchema": {"type": "object", "properties": {"path": {"type": "string"}}}},
    {"name": "lumendesk_fs_read", "description": "Read a text file inside sandboxed Downloads/Desktop/Documents only.", "inputSchema": {"type": "object", "required": ["path"], "properties": {"path": {"type": "string"}}}},
    {"name": "lumendesk_fs_write", "description": "Write a text file (<=200KB) inside sandboxed Downloads/Desktop/Documents only.", "inputSchema": {"type": "object", "required": ["path", "content"], "properties": {"path": {"type": "string"}, "content": {"type": "string"}}}},
    {"name": "lumendesk_bank_safe", "description": "Emergency Bank Safe: pause control, release held keys, hide overlays, wipe RAM thumbnail & timeline.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "lumendesk_packs_list", "description": "List all 45 modular LumenDesk 7.1 tool packs (1,350 real tools: 1,000 System-Level, 100 base, 100 Mac-native, 50 Excel, 30 Minecraft/Gaming, 25 Precision, 25 PowerPoint, 20 Word).", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "lumendesk_pack_run", "description": "Run any of the 1,350 modular LumenDesk 7.1 pack tools by name and args object (Bank-Safe + FS sandboxed).", "inputSchema": {"type": "object", "required": ["tool"], "properties": {"tool": {"type": "string"}, "args": {"type": "object"}}}},
    {"name": "lumendesk_workflow_run", "description": "Chain unlimited sequences of any of the 1,350 real pack tools into one multi-step pipeline (supports $prev.field passing & dryRun).", "inputSchema": {"type": "object", "required": ["steps"], "properties": {"steps": {"type": "array", "items": {"type": "object"}}, "dryRun": {"type": "boolean"}}}},
    {"name": "lumendesk_som", "description": "Collect OS Set-of-Mark #1..#48 interactive elements (AXUIElement on macOS, EnumChildWindows on Windows) with exact pixel centers.", "inputSchema": {"type": "object", "properties": {"image": {"type": "boolean"}}}},
    {"name": "lumendesk_click_mark", "description": "0-pixel-error exact click on numbered Set-of-Mark element #id from lumendesk_som with pixel changedPct verification.", "inputSchema": {"type": "object", "required": ["id"], "properties": {"id": {"type": "integer"}}}},
    {"name": "lumendesk_smart_click", "description": "Closed-loop 5-layer click: resolves markId/query/coords, measures changedPct, and auto-returns 3x 560x560 zoom crop if uiChanged is false.", "inputSchema": {"type": "object", "properties": {"markId": {"type": "integer"}, "query": {"type": "string"}, "nx": {"type": "number"}, "ny": {"type": "number"}, "gridCell": {"type": "string"}, "button": {"type": "string"}, "clicks": {"type": "integer"}}}},
    {"name": "lumendesk_mc_worlds", "description": "List local Minecraft Java worlds and whether the LumenDesk instant datapack (lumendesk_mc_pack) is installed.", "inputSchema": {"type": "object", "properties": {}}},
    {"name": "lumendesk_mc_install_datapack", "description": "Install drop-in lumendesk_mc_pack (1.20 + 1.21+) directly into saves/<world>/datapacks/ for instant /function lumendesk:* actions.", "inputSchema": {"type": "object", "required": ["world"], "properties": {"world": {"type": "string"}}}},
    {"name": "lumendesk_mc_command", "description": "Send an instant <5ms TCP command to local Minecraft RCON (127.0.0.1:25575; own singleplayer/server only).", "inputSchema": {"type": "object", "required": ["command"], "properties": {"command": {"type": "string"}}}},
]


def _call_tool(name: str, args: Dict[str, Any]) -> Dict[str, Any]:
    if name == "lumendesk_status":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/status"), indent=2)}]}
    if name == "lumendesk_diagnostics":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/diagnostics"), indent=2)}]}
    if name == "lumendesk_ui_tree":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/ui_tree"), indent=2)}]}
    if name == "lumendesk_system_info":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/system_info"), indent=2)}]}
    if name == "lumendesk_macros_list":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/macros"), indent=2)}]}
    if name == "lumendesk_packs_list":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/packs"), indent=2)}]}
    if name == "lumendesk_mc_worlds":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/mc/worlds"), indent=2)}]}
    if name == "lumendesk_som":
        img_q = "?image=1" if args.get("image") else ""
        res = _api("GET", f"/api/som{img_q}")
        b64 = res.pop("imageBase64", None)
        content: List[Dict[str, Any]] = []
        if b64: content.append({"type": "image", "data": b64, "mimeType": "image/jpeg"})
        content.append({"type": "text", "text": json.dumps(res)})
        return {"content": content}
    if name == "lumendesk_zoom_crop":
        res = _api("POST", "/api/zoom_crop", args)
        b64 = res.pop("imageBase64", None)
        content: List[Dict[str, Any]] = []
        if b64:
            content.append({"type": "image", "data": b64, "mimeType": "image/jpeg"})
        content.append({"type": "text", "text": json.dumps(res)})
        return {"content": content}
    if name == "lumendesk_active_app":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/active_app"), indent=2)}]}
    if name == "lumendesk_apps":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/apps"), indent=2)}]}
    if name == "lumendesk_windows":
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/windows"), indent=2)}]}
    if name == "lumendesk_clipboard":
        if "text" in args:
            return {"content": [{"type": "text", "text": json.dumps(_api("POST", "/api/clipboard", {"text": args["text"]}), indent=2)}]}
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", "/api/clipboard"), indent=2)}]}
    if name == "lumendesk_voice_latest":
        pop = "true" if args.get("pop", False) else "false"
        return {"content": [{"type": "text", "text": json.dumps(_api("GET", f"/api/voice/latest?pop={pop}"), indent=2)}]}
    if name == "lumendesk_screenshot":
        mw = int(args.get("maxWidth", 1280))
        q = float(args.get("quality", 0.78))
        inc = "true" if args.get("includeOverlay", False) else "false"
        did = f"&displayId={int(args['displayId'])}" if "displayId" in args else ""
        res = _api("GET", f"/api/screenshot?format=jpeg&maxWidth={mw}&quality={q}&includeOverlay={inc}{did}")
        b64 = res.pop("imageBase64")
        return {"content": [{"type": "image", "data": b64, "mimeType": "image/jpeg"}, {"type": "text", "text": json.dumps(res)}]}
    if name == "lumendesk_config":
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
        "lumendesk_app_action": "/api/app_action",
        "lumendesk_move": "/api/move",
        "lumendesk_click": "/api/click",
        "lumendesk_drag": "/api/drag",
        "lumendesk_scroll": "/api/scroll",
        "lumendesk_type": "/api/type",
        "lumendesk_key": "/api/key",
        "lumendesk_open_app": "/api/open_app",
        "lumendesk_game_key_hold": "/api/game/key_hold",
        "lumendesk_game_combo": "/api/game/combo",
        "lumendesk_game_mouse_rel": "/api/game/mouse_rel",
        "lumendesk_game_rapid_click": "/api/game/rapid_click",
        "lumendesk_game_sequence": "/api/game/sequence",
        "lumendesk_game_release_all": "/api/game/release_all",
        "lumendesk_voice_speak": "/api/voice/speak",
        "lumendesk_reflex": "/api/reflex",
        "lumendesk_voice_mode": "/api/voice/mode",
        "lumendesk_session": "/api/session",
        "lumendesk_game_burst": "/api/game/burst",
        "lumendesk_macro_save": "/api/macros",
        "lumendesk_macro_run": "/api/macros/run",
        "lumendesk_click_element": "/api/click_element",
        "lumendesk_window_action": "/api/window_action",
        "lumendesk_system_volume": "/api/system_volume",
        "lumendesk_fs_list": "/api/fs/list",
        "lumendesk_fs_read": "/api/fs/read",
        "lumendesk_fs_write": "/api/fs/write",
        "lumendesk_bank_safe": "/api/bank_safe",
        "lumendesk_pack_run": "/api/packs/run",
        "lumendesk_workflow_run": "/api/packs/workflow",
        "lumendesk_click_mark": "/api/click_mark",
        "lumendesk_smart_click": "/api/smart_click",
        "lumendesk_mc_install_datapack": "/api/mc/install_datapack",
        "lumendesk_mc_command": "/api/mc/command",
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
                "serverInfo": {"name": "lumendesk", "version": "7.1.0"},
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
