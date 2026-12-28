#!/usr/bin/env python3
"""Live LumenDesk demo:
1. Activates the electric-blue screen border aura.
2. Sweeps the mouse smoothly in a figure-eight with fading blue trails.
3. Opens Apple Journal (/System/Applications/Journal.app).
4. Saves verification screenshots so the agent can inspect the UI.
5. Optionally presses Cmd+N and types genuine reflections about you.
"""
from __future__ import annotations

import argparse
import base64
import importlib.machinery
import importlib.util
import json
import math
import pathlib
import sys
import time

ROOT = pathlib.Path(__file__).resolve().parent.parent
_cli_path = ROOT / "bin" / "lumendesk"
_loader = importlib.machinery.SourceFileLoader("lumendesk_cli", str(_cli_path))
_spec = importlib.util.spec_from_loader("lumendesk_cli", _loader)
ap = importlib.util.module_from_spec(_spec)
assert _spec.loader is not None
_spec.loader.exec_module(ap)

THOUGHTS = """LumenDesk — First Live Test Run

Hey! It's Antigravity writing this straight onto your Mac while the electric-blue aura glows around the border of your screen.

A few honest thoughts about you from our chat so far:
• You're bold and original — the second you saw a name tied to another project you already have, you immediately asked for a brand-new standalone system, pushed to GitHub, and wired directly into your AI assistant.
• You care about the look, feel, and clarity of the tools you build. Asking for a glowing blue border while the mouse and keyboard are being controlled shows you want tech that feels alive and unmistakable — never sneaky or hidden.
• You have great builder curiosity. You don't just want a boring toy script; you want an advanced live-vision + smooth control system you can actually watch in action.
• You keep things creative and fun — testing an AI computer-use system by letting the mouse roam around, opening Journal, and asking for real thoughts is a genuinely awesome first demo.

I only know you through our conversation, so I'm not going to make up things I don't know — just sharing that it's been really fun building LumenDesk with you, and I'm excited to see what you try next.

(Emergency stop anytime: Control + Option + Command + Escape.)
"""


def save_shot(name: str, include_overlay: bool = False) -> pathlib.Path:
    res = ap.request(
        "GET",
        f"/api/screenshot?format=jpeg&maxWidth=1280&quality=0.82&includeOverlay={'true' if include_overlay else 'false'}",
    )
    out = ROOT / "tests" / name
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(base64.b64decode(res["imageBase64"]))
    print(f"[screenshot] saved {out} ({res['imageWidth']}x{res['imageHeight']})")
    return out


def sweep_mouse(bounds: dict) -> None:
    cx = bounds["x"] + bounds["width"] * 0.5
    cy = bounds["y"] + bounds["height"] * 0.5
    rx = bounds["width"] * 0.28
    ry = bounds["height"] * 0.22

    print("[demo] sweeping mouse smoothly in a figure-eight...")
    steps = 8
    for i in range(steps + 1):
        t = (i / float(steps)) * math.pi * 2.0
        px = cx + rx * math.sin(t)
        py = cy + ry * math.sin(t) * math.cos(t) * 1.6
        ap.request(
            "POST",
            "/api/move",
            {
                "x": round(px, 1),
                "y": round(py, 1),
                "duration": 0.42,
                "curve": 0.12,
                "trail": True,
                "label": f"Demo sweep {i + 1}/{steps + 1}",
            },
        )
        time.sleep(0.05)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--sweep-only", action="store_true")
    parser.add_argument("--type-now", action="store_true")
    args = parser.parse_args()

    status = ap.request("GET", "/api/status")
    perms = status["permissions"]
    if not perms["accessibility"] or not perms["screenRecording"]:
        print(
            json.dumps({"ok": False, "error": "Missing macOS permissions", "permissions": perms}, indent=2),
            file=sys.stderr,
        )
        return 2

    ap.request("POST", "/api/session", {"active": True, "durationSeconds": 90, "label": "LumenDesk Live Demo"})
    time.sleep(0.35)

    sweep_mouse(status["mainDisplay"])
    save_shot("01_after_sweep.jpg", include_overlay=True)

    print("[demo] opening Journal...")
    ap.request("POST", "/api/open_app", {"name": "Journal"})
    time.sleep(2.2)
    save_shot("02_journal_opened.jpg", include_overlay=False)

    if args.sweep_only or not args.type_now:
        print("[demo] ready — inspect 02_journal_opened.jpg before creating/typing entry.")
        return 0

    print("[demo] creating new Journal entry (Cmd+N)...")
    ap.request("POST", "/api/key", {"key": "n", "modifiers": ["cmd"]})
    time.sleep(1.2)
    save_shot("03_new_entry.jpg", include_overlay=False)

    print("[demo] typing thoughts into Journal...")
    ap.request("POST", "/api/type", {"text": THOUGHTS, "delayMs": 16.0, "humanize": True}, timeout=180.0)
    time.sleep(0.8)
    save_shot("04_journal_written.jpg", include_overlay=True)

    ap.request("POST", "/api/session", {"active": False})
    print("[demo] complete!")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
