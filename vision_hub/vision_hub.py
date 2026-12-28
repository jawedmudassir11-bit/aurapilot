#!/usr/bin/env python3
"""AuraPilot Vision Hub — Zero-dependency multi-backend Live Vision & Control Engine.

Switch cleanly between 7+ live vision/control modes without touching AuraPilot.app:
  - reflex      : Instant <10ms on-device natural-language commands (no AI needed)
  - ollama      : 100% local offline vision model (Ollama at 127.0.0.1:11434)
  - lmstudio    : 100% local offline vision model (LM Studio at 127.0.0.1:1234)
  - gemini      : Fast Gemini REST vision loop (GEMINI_API_KEY, works on free tier)
  - openai      : OpenAI-compatible vision loop (OPENAI_API_KEY)
  - openrouter  : OpenRouter multi-model vision loop (OPENROUTER_API_KEY)
  - groq        : Ultra-fast Groq vision loop (GROQ_API_KEY)
  - hybrid      : Tries <10ms local reflex first, then auto-picks Ollama -> Gemini -> OpenAI-compat

Note: Uses only Python 3 standard library. Press Ctrl+C or Cmd+Opt+Ctrl+Esc anytime to stop.
"""
from __future__ import annotations

import argparse
import base64
import json
import os
import pathlib
import sys
import time
import urllib.error
import urllib.request
from typing import Any, Dict, List, Optional, Tuple

TOKEN_PATH = pathlib.Path.home() / ".aurapilot" / "token"
SERVER_INFO_PATH = pathlib.Path.home() / ".aurapilot" / "server.json"

SYSTEM_PROMPT = """You are AuraPilot Vision Hub controlling a live macOS desktop.
Look closely at the attached screen frame and the user's goal.
Return ONLY a single strict JSON object representing the next action (no markdown fences, no extra prose):
{
  "thought": "short reason",
  "tool": "reflex|click|move|drag|scroll|type|key|open_app|game_key_hold|game_combo|game_mouse_rel|game_rapid_click|done",
  "args": { ... }
}
Important: Minecraft launcher on this Mac is called "FastClient" (use open_app name="FastClient").
Use normalized coords (nx, ny in 0..1) for click/move/drag when possible.
Emit {"tool":"done","args":{"summary":"..."}} when the goal is visibly complete."""

PRESETS: Dict[str, Dict[str, str]] = {
    "ollama": {
        "kind": "openai_compat",
        "base_url": "http://127.0.0.1:11434/v1",
        "model": "qwen2.5vl:7b",
        "env_key": "",
        "desc": "100% local offline vision via Ollama (no API key)",
    },
    "lmstudio": {
        "kind": "openai_compat",
        "base_url": "http://127.0.0.1:1234/v1",
        "model": "local-model",
        "env_key": "",
        "desc": "100% local offline vision via LM Studio (no API key)",
    },
    "gemini": {
        "kind": "gemini",
        "base_url": "https://generativelanguage.googleapis.com/v1beta",
        "model": "gemini-2.5-flash",
        "env_key": "GEMINI_API_KEY",
        "desc": "Fast Google Gemini REST vision loop (free tier friendly)",
    },
    "openai": {
        "kind": "openai_compat",
        "base_url": "https://api.openai.com/v1",
        "model": "gpt-4o-mini",
        "env_key": "OPENAI_API_KEY",
        "desc": "OpenAI GPT-4o / GPT-4o-mini vision loop",
    },
    "openrouter": {
        "kind": "openai_compat",
        "base_url": "https://openrouter.ai/api/v1",
        "model": "google/gemini-2.5-flash",
        "env_key": "OPENROUTER_API_KEY",
        "desc": "OpenRouter multi-model switcher (Gemini, Claude, GPT, Qwen, DeepSeek)",
    },
    "groq": {
        "kind": "openai_compat",
        "base_url": "https://api.groq.com/openai/v1",
        "model": "meta-llama/llama-4-scout-17b-16e-instruct",
        "env_key": "GROQ_API_KEY",
        "desc": "Ultra-fast Groq vision inference",
    },
    "reflex": {
        "kind": "reflex",
        "base_url": "",
        "model": "",
        "env_key": "",
        "desc": "Instant <10ms local commands (no AI model needed)",
    },
    "hybrid": {
        "kind": "hybrid",
        "base_url": "",
        "model": "",
        "env_key": "",
        "desc": "Local <10ms reflex first, auto-fallback to Ollama -> Gemini -> Groq -> OpenRouter -> OpenAI",
    },
}


def ap_base() -> str:
    port = int(os.environ.get("AURAPILOT_PORT", "47921"))
    if SERVER_INFO_PATH.exists():
        try:
            port = int(json.loads(SERVER_INFO_PATH.read_text(encoding="utf-8")).get("port", port))
        except Exception:
            pass
    return f"http://127.0.0.1:{port}"


def ap_req(method: str, path: str, body: Optional[Dict[str, Any]] = None, timeout: float = 20.0) -> Dict[str, Any]:
    token = TOKEN_PATH.read_text(encoding="utf-8").strip()
    headers = {"Authorization": f"Bearer {token}"}
    data = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode("utf-8")
    req = urllib.request.Request(ap_base() + path, data=data, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def http_json(url: str, body: Dict[str, Any], headers: Dict[str, str], timeout: float = 45.0) -> Dict[str, Any]:
    hdr = {"Content-Type": "application/json", **headers}
    req = urllib.request.Request(url, data=json.dumps(body).encode("utf-8"), headers=hdr, method="POST")
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        return json.loads(resp.read().decode("utf-8"))


def extract_json_obj(text: str) -> Dict[str, Any]:
    raw = text.strip()
    if raw.startswith("```"):
        lines = raw.splitlines()
        raw = "\n".join(line for line in lines if not line.strip().startswith("```")).strip()
    start = raw.find("{")
    end = raw.rfind("}")
    if start == -1 or end == -1 or end <= start:
        raise ValueError(f"Model did not return JSON: {text[:180]}")
    return json.loads(raw[start : end + 1])


def ask_gemini(img_b64: str, goal: str, last_action: str, model: str, api_key: str, base_url: str) -> Dict[str, Any]:
    url = f"{base_url.rstrip('/')}/models/{model}:generateContent?key={api_key}"
    payload = {
        "system_instruction": {"parts": [{"text": SYSTEM_PROMPT}]},
        "contents": [
            {
                "role": "user",
                "parts": [
                    {"text": f"Goal: {goal}\nLast action: {last_action}\nReturn next JSON action."},
                    {"inline_data": {"mime_type": "image/jpeg", "data": img_b64}},
                ],
            }
        ],
        "generationConfig": {"temperature": 0.1, "responseMimeType": "application/json"},
    }
    res = http_json(url, payload, {})
    text = res["candidates"][0]["content"]["parts"][0]["text"]
    return extract_json_obj(text)


def ask_openai_compat(img_b64: str, goal: str, last_action: str, model: str, api_key: str, base_url: str) -> Dict[str, Any]:
    url = f"{base_url.rstrip('/')}/chat/completions"
    headers = {"Authorization": f"Bearer {api_key}"} if api_key else {}
    payload = {
        "model": model,
        "temperature": 0.1,
        "max_tokens": 220,
        "messages": [
            {"role": "system", "content": SYSTEM_PROMPT},
            {
                "role": "user",
                "content": [
                    {"type": "text", "text": f"Goal: {goal}\nLast action: {last_action}\nReturn ONLY JSON."},
                    {"type": "image_url", "image_url": {"url": f"data:image/jpeg;base64,{img_b64}"}},
                ],
            },
        ],
    }
    res = http_json(url, payload, headers)
    text = res["choices"][0]["message"]["content"]
    return extract_json_obj(text)


def execute_action(tool: str, args: Dict[str, Any]) -> str:
    route_map = {
        "reflex": "/api/reflex",
        "click": "/api/click",
        "move": "/api/move",
        "drag": "/api/drag",
        "scroll": "/api/scroll",
        "type": "/api/type",
        "key": "/api/key",
        "open_app": "/api/open_app",
        "app_action": "/api/app_action",
        "game_key_hold": "/api/game/key_hold",
        "game_combo": "/api/game/combo",
        "game_mouse_rel": "/api/game/mouse_rel",
        "game_rapid_click": "/api/game/rapid_click",
        "game_release_all": "/api/game/release_all",
    }
    if tool not in route_map:
        return f"ignored unknown tool: {tool}"
    res = ap_req("POST", route_map[tool], args)
    return json.dumps(res)


def ollama_alive() -> bool:
    try:
        with urllib.request.urlopen("http://127.0.0.1:11434/api/tags", timeout=1.0) as r:
            return r.status == 200
    except Exception:
        return False


def pick_hybrid_mode() -> Tuple[str, str]:
    if ollama_alive():
        return "ollama", "detected local Ollama"
    for name in ("gemini", "groq", "openrouter", "openai"):
        env = PRESETS[name]["env_key"]
        if env and os.environ.get(env):
            return name, f"found {env}"
    return "reflex", "no vision backend key/Ollama detected — using <10ms local reflex"


def list_modes() -> None:
    print("Available AuraPilot Vision Hub Modes:")
    for name, cfg in PRESETS.items():
        env = f" [env: {cfg['env_key']}]" if cfg["env_key"] else " [no API key]"
        print(f"  - {name:11s} : {cfg['desc']}{env}")


def main() -> int:
    ap = argparse.ArgumentParser(description="AuraPilot Vision Hub — multi-backend live vision controller")
    ap.add_argument("--list", action="store_true", help="List all supported vision backends")
    ap.add_argument("--mode", choices=list(PRESETS.keys()), default="hybrid")
    ap.add_argument("--goal", default="", help="Goal for continuous vision loop (omit for interactive prompt)")
    ap.add_argument("--model", default="", help="Override model ID")
    ap.add_argument("--base-url", default="", help="Override API base URL (OpenAI-compatible)")
    ap.add_argument("--api-key", default="", help="Override API key (defaults to env var)")
    ap.add_argument("--interval", type=float, default=1.4, help="Seconds between frames")
    ap.add_argument("--min-diff", type=float, default=0.5, help="Skip frame if motion diff % below threshold (first step always runs)")
    ap.add_argument("--max-steps", type=int, default=20)
    ap.add_argument("--max-width", type=int, default=1024)
    args = ap.parse_args()

    if args.list:
        list_modes()
        return 0

    mode = args.mode
    if mode == "hybrid" and args.goal:
        # Try sub-10ms local reflex first before touching any vision model!
        ref = ap_req("POST", "/api/reflex", {"command": args.goal})
        if ref.get("executed"):
            print(f"[reflex] {ref['detail']} ({ref['latencyMs']}ms)")
            return 0
        mode, reason = pick_hybrid_mode()
        print(f"[hybrid] routing to '{mode}' ({reason})")

    if mode == "reflex":
        if args.goal:
            print(json.dumps(ap_req("POST", "/api/reflex", {"command": args.goal}), indent=2))
            return 0
        print("AuraPilot Reflex Console (<10ms). Type commands or 'quit':")
        while True:
            try:
                cmd = input("reflex> ").strip()
            except (EOFError, KeyboardInterrupt):
                return 0
            if cmd.lower() in ("quit", "exit"):
                return 0
            if not cmd:
                continue
            print(json.dumps(ap_req("POST", "/api/reflex", {"command": cmd})))

    preset = PRESETS[mode]
    base_url = args.base_url or preset["base_url"]
    model = args.model or preset["model"]
    api_key = args.api_key or (os.environ.get(preset["env_key"], "") if preset["env_key"] else "")

    if preset["env_key"] and not api_key:
        print(f"Missing API key: export {preset['env_key']}=... (or switch to --mode ollama / --mode reflex)", file=sys.stderr)
        return 2

    goal = args.goal or input("Goal for live vision loop> ").strip()
    if not goal:
        return 0

    print(f"[hub] mode={mode} model={model} interval={args.interval}s (Ctrl+C or ⌃⌥⌘⎋ to stop)")
    ap_req("POST", "/api/session", {"active": True, "durationSeconds": 180, "label": f"Vision Hub · {mode}"})
    last_action = "none"
    try:
        for step in range(1, args.max_steps + 1):
            st = ap_req("GET", "/api/status")
            if st.get("paused"):
                print("[hub] AuraPilot paused — stopping loop cleanly.")
                break
            shot = ap_req("GET", f"/api/screenshot?format=jpeg&maxWidth={args.max_width}&quality=0.68")
            diff = float(shot.get("frameDiffPct", 0.0))
            if step > 1 and diff < args.min_diff:
                time.sleep(args.interval)
                continue

            t0 = time.time()
            if preset["kind"] == "gemini":
                decision = ask_gemini(shot["imageBase64"], goal, last_action, model, api_key, base_url)
            else:
                decision = ask_openai_compat(shot["imageBase64"], goal, last_action, model, api_key, base_url)
            ai_ms = round((time.time() - t0) * 1000.0)

            tool = str(decision.get("tool", "")).lower()
            dargs = decision.get("args") or {}
            thought = decision.get("thought", "")
            print(f"[step {step} · {ai_ms}ms · Δ{diff}%] {tool} {dargs} — {thought}")
            if tool == "done":
                print("[hub] goal complete!")
                break
            last_action = execute_action(tool, dargs)
            time.sleep(args.interval)
    except KeyboardInterrupt:
        print("\n[hub] interrupted by user.")
    finally:
        ap_req("POST", "/api/session", {"active": False})
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
