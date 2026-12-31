#!/usr/bin/env python3
"""LumenDesk 4.0 — Windows Companion Engine (Liquid Glass + Precision Grounding).

Implements the exact same localhost HTTP API contract as macOS LumenDesk.app
on http://127.0.0.1:47921 with %USERPROFILE%\\.lumendesk\\token so the same
Chrome Extension (LumenDesk Bridge v2.0) and MCP server work identically on Windows 10/11.

Features:
  - Per-Monitor DPI Awareness V2 (fixes 125% / 150% / 200% scaling click offsets!)
  - Multi-display capture via mss + Pillow (with PIL.ImageGrab fallback)
  - Precision 10x10 Coordinate Grid overlay (?grid=1) & 3x Zoom-Crop (/api/zoom_crop)
  - Supports nx/ny, gridCell (A1..J10), gridX/gridY (0..100), imgX/imgY, and x/y
  - Unicode typing & key combinations via Win32 SendInput
  - Curved-corner translucent Liquid Blue overlay (click-through layered window)
  - <10ms local Reflex router + Game Mode holds/combos/rapid clicks
  - Global emergency kill switch: Ctrl + Alt + Shift + Esc
"""
from __future__ import annotations

import base64
import ctypes
import ctypes.wintypes as wt
import io
import json
import math
import os
import pathlib
import secrets
import subprocess
import sys
import threading
import time
import hashlib
import urllib.parse
import urllib.request
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any, Dict, List, Optional, Tuple

_WIN_DIR = str(pathlib.Path(__file__).resolve().parent)
if _WIN_DIR not in sys.path:
    sys.path.insert(0, _WIN_DIR)
try:
    import tool_packs  # type: ignore
except Exception:
    tool_packs = None
try:
    import mc_rcon  # type: ignore
except Exception:
    mc_rcon = None

IS_WIN = sys.platform == "win32"

try:
    import mss  # type: ignore
except Exception:
    mss = None

try:
    from PIL import Image, ImageDraw, ImageFont, ImageGrab  # type: ignore
except Exception:
    Image = ImageDraw = ImageFont = ImageGrab = None

PORT = int(os.environ.get("LUMENDESK_PORT", "47921"))
CONFIG_DIR = pathlib.Path.home() / ".lumendesk"
TOKEN_PATH = CONFIG_DIR / "token"
SERVER_INFO_PATH = CONFIG_DIR / "server.json"
MACROS_PATH = CONFIG_DIR / "macros.json"
STARTED_AT = time.time()


def _load_macros() -> List[Dict[str, Any]]:
    try:
        if MACROS_PATH.exists():
            data = json.loads(MACROS_PATH.read_text(encoding="utf-8-sig"))
            if isinstance(data, list):
                return data
    except Exception:
        pass
    return []


def _save_macros(items: List[Dict[str, Any]]) -> None:
    CONFIG_DIR.mkdir(parents=True, exist_ok=True)
    MACROS_PATH.write_text(json.dumps(items[:40], indent=2), encoding="utf-8")


def _rotate_token() -> str:
    global TOKEN
    new_tok = secrets.token_hex(24)
    CONFIG_DIR.mkdir(parents=True, exist_ok=True)
    TOKEN_PATH.write_text(new_tok, encoding="utf-8")
    try:
        os.chmod(TOKEN_PATH, 0o600)
    except Exception:
        pass
    TOKEN = new_tok
    return new_tok


def _clean_token(raw: str) -> str:
    t = (raw or "").replace("\ufeff", "").replace("\u200b", "").strip()
    t = t.strip('"').strip("'").strip()
    if t.lower().startswith("bearer "):
        t = t[7:].strip().strip('"').strip("'").strip()
    return t


def load_or_create_token() -> str:
    CONFIG_DIR.mkdir(parents=True, exist_ok=True)
    if TOKEN_PATH.exists():
        tok = _clean_token(TOKEN_PATH.read_text(encoding="utf-8-sig", errors="ignore"))
        if len(tok) >= 24:
            return tok
    legacy = pathlib.Path.home() / ".aurapilot" / "token"
    if legacy.exists():
        tok = _clean_token(legacy.read_text(encoding="utf-8-sig", errors="ignore"))
        if len(tok) >= 24:
            TOKEN_PATH.write_text(tok, encoding="utf-8")
            return tok
    tok = secrets.token_hex(24)
    TOKEN_PATH.write_text(tok, encoding="utf-8")
    try:
        os.chmod(TOKEN_PATH, 0o600)
    except Exception:
        pass
    return tok


TOKEN = load_or_create_token()

def _log(msg: str) -> None:
    """Safe crash-proof file logger (works even when PyInstaller --noconsole sets stdout/stderr to None!)."""
    try:
        CONFIG_DIR.mkdir(parents=True, exist_ok=True)
        line = f"[{time.strftime('%Y-%m-%d %H:%M:%S')}] {msg}\n"
        with open(CONFIG_DIR / "windows.log", "a", encoding="utf-8") as fh:
            fh.write(line)
        if sys.stdout is not None:
            sys.stdout.write(line)
            sys.stdout.flush()
    except Exception:
        pass


def _show_error_box(title: str, text: str) -> None:
    if IS_WIN:
        try:
            ctypes.windll.user32.MessageBoxW(None, text, title, 0x10)
        except Exception:
            pass


# Ensure stdout/stderr are NEVER None inside PyInstaller --noconsole builds
if sys.stdout is None:
    sys.stdout = open(os.devnull, "w")
if sys.stderr is None:
    sys.stderr = open(os.devnull, "w")

# Safe Per-Monitor DPI Awareness V2 on Windows so coordinates are ALWAYS exact 1:1
if IS_WIN:
    try:
        ctypes.windll.user32.SetProcessDpiAwarenessContext(ctypes.c_void_p(-4))
    except Exception:
        try:
            ctypes.windll.shcore.SetProcessDpiAwareness(2)
        except Exception:
            try:
                ctypes.windll.user32.SetProcessDPIAware()
            except Exception:
                pass


# ---------------- State & Config ----------------

class AuraState:
    def __init__(self) -> None:
        self.lock = threading.Lock()
        self.paused = False
        self.manual_glow = False
        self.session_active = False
        self.session_until = 0.0
        self.mode = "idle"
        self.status_text = "Ready"
        self.last_action_time = 0.0
        self.last_capture_time = 0.0
        self.hold_seconds = 2.0
        self.recent_actions: List[Dict[str, Any]] = []
        self.held_keys: set[str] = set()
        self.last_meta: Dict[str, Any] = {}
        self.last_ai_meta: Dict[str, Any] = {}
        self.meta_by_display: Dict[int, Dict[str, Any]] = {}
        self.last_thumb: Optional[bytes] = None
        self.last_diff_pct = 0.0
        self.theme_id = "lumen_blue"
        self.primary_hex = "#1894F5"
        self.corner_radius = 26
        self.permission_scope = "full"  # full | read_only | no_terminal | chrome_only
        self.voice_style = "balanced"   # balanced | gaming | study
        self.privacy_enabled = True
        self.safety_gate_enabled = True
        self.audit_log: List[Dict[str, Any]] = []
        self.timeline: List[Dict[str, Any]] = []
        self.task_queue: List[Dict[str, Any]] = []
        self.cost_calls = 0
        self.est_usd = 0.0
        self.last_marks: List[Dict[str, Any]] = []

    def is_banking_title(self, title: str) -> bool:
        t = (title or "").lower()
        return any(k in t for k in (
            "phonepe", "gpay", "google pay", "paytm", "bhim", "yono", "sbi",
            "hdfc", "icici", "axis bank", "kotak", "pnb", "canara", "idfc",
            "indusind", "yes bank", "cred", "netbanking", "mobile banking",
            "paypal", "venmo", "cashapp", "chase", "bank of america", "wells fargo",
            "citibank", "hsbc", "barclays", "revolut", "monzo", "upi", "bank"
        ))

    def is_frontmost_sensitive(self, title: str) -> bool:
        if self.is_banking_title(title):
            return True
        if not self.privacy_enabled:
            return False
        t = (title or "").lower()
        return any(k in t for k in ("1password", "bitwarden", "lastpass", "dashlane", "keepass", "wallet", "coinbase", "authenticator"))

    def check_risk(self, action: str, payload: Any) -> Optional[str]:
        if not self.safety_gate_enabled:
            return None
        s = f"{action} {payload}".lower()
        for kw in ("rm -rf", "format ", "uninstall", "delete all", "pay ", "upi", "transfer", "send money"):
            if kw in s:
                return f"Blocked by Safety Gate ('{kw.strip()}') — pass confirmed:true to override."
        return None

    def record_audit(self, action: str, allowed: bool, detail: str) -> None:
        with self.lock:
            self.cost_calls += 1
            self.est_usd += 0.00004
            entry = {"ts": time.strftime("%H:%M:%S"), "action": action, "allowed": allowed, "detail": str(detail)[:100]}
            self.audit_log.insert(0, entry)
            self.audit_log = self.audit_log[:100]
            self.timeline.insert(0, entry)
            self.timeline = self.timeline[:25]

    def log(self, action: str, detail: str, mode: str = "active") -> None:
        with self.lock:
            self.last_action_time = time.time()
            self.mode = mode
            self.status_text = detail
            self.recent_actions.append({
                "id": len(self.recent_actions) + 1,
                "timestamp": time.strftime("%H:%M:%S"),
                "action": action,
                "detail": detail,
                "mode": mode,
            })
            if len(self.recent_actions) > 120:
                self.recent_actions = self.recent_actions[-120:]

    def touch_capture(self, label: str = "Viewing Screen") -> None:
        with self.lock:
            if self.paused:
                return
            self.last_capture_time = time.time()
            if self.mode == "idle":
                self.mode = "capturing"
                self.status_text = label

    def glow_visible(self) -> bool:
        with self.lock:
            if self.paused:
                return False
            if self.manual_glow:
                return True
            if self.session_active:
                if self.session_until and time.time() > self.session_until:
                    self.session_active = False
                    return False
                return True
            now = time.time()
            return (now - self.last_action_time) <= self.hold_seconds or (now - self.last_capture_time) <= max(2.2, self.hold_seconds)


STATE = AuraState()


# ---------------- Win32 Input Primitives ----------------

VK_MAP: Dict[str, int] = {
    "backspace": 0x08, "delete": 0x08, "tab": 0x09, "return": 0x0D, "enter": 0x0D,
    "shift": 0x10, "ctrl": 0x11, "control": 0x11, "alt": 0x12, "opt": 0x12, "option": 0x12,
    "esc": 0x1B, "escape": 0x1B, "space": 0x20, " ": 0x20,
    "pageup": 0x21, "pagedown": 0x22, "end": 0x23, "home": 0x24,
    "left": 0x25, "up": 0x26, "right": 0x27, "down": 0x28,
    "forwarddelete": 0x2E, "cmd": 0x5B, "command": 0x5B, "meta": 0x5B, "super": 0x5B, "win": 0x5B,
    "f1": 0x70, "f2": 0x71, "f3": 0x72, "f4": 0x73, "f5": 0x74, "f6": 0x75,
    "f7": 0x76, "f8": 0x77, "f9": 0x78, "f10": 0x79, "f11": 0x7A, "f12": 0x7B,
    ";": 0xBA, "=": 0xBB, ",": 0xBC, "-": 0xBD, ".": 0xBE, "/": 0xBF, "`": 0xC0,
    "[": 0xDB, "\\": 0xDC, "]": 0xDD, "'": 0xDE,
}
for _c in "abcdefghijklmnopqrstuvwxyz":
    VK_MAP[_c] = ord(_c.upper())
for _d in "0123456789":
    VK_MAP[_d] = ord(_d)

INPUT_MOUSE = 0
INPUT_KEYBOARD = 1
KEYEVENTF_KEYUP = 0x0002
KEYEVENTF_UNICODE = 0x0004
MOUSEEVENTF_MOVE = 0x0001
MOUSEEVENTF_LEFTDOWN = 0x0002
MOUSEEVENTF_LEFTUP = 0x0004
MOUSEEVENTF_RIGHTDOWN = 0x0008
MOUSEEVENTF_RIGHTUP = 0x0010
MOUSEEVENTF_MIDDLEDOWN = 0x0020
MOUSEEVENTF_MIDDLEUP = 0x0040
MOUSEEVENTF_WHEEL = 0x0800
MOUSEEVENTF_HWHEEL = 0x01000
MOUSEEVENTF_ABSOLUTE = 0x8000
MOUSEEVENTF_VIRTUALDESK = 0x4000

if IS_WIN:
    ULONG_PTR = ctypes.c_uint64 if ctypes.sizeof(ctypes.c_void_p) == 8 else ctypes.c_uint32

    class MOUSEINPUT(ctypes.Structure):
        _fields_ = [("dx", wt.LONG), ("dy", wt.LONG), ("mouseData", wt.DWORD),
                    ("dwFlags", wt.DWORD), ("time", wt.DWORD), ("dwExtraInfo", ULONG_PTR)]

    class KEYBDINPUT(ctypes.Structure):
        _fields_ = [("wVk", wt.WORD), ("wScan", wt.WORD), ("dwFlags", wt.DWORD),
                    ("time", wt.DWORD), ("dwExtraInfo", ULONG_PTR)]

    class _INPUT_UNION(ctypes.Union):
        _fields_ = [("mi", MOUSEINPUT), ("ki", KEYBDINPUT)]

    class INPUT(ctypes.Structure):
        _fields_ = [("type", wt.DWORD), ("u", _INPUT_UNION)]

    user32 = ctypes.windll.user32
    gdi32 = ctypes.windll.gdi32
else:
    user32 = gdi32 = None


def send_vk(vk: int, up: bool = False) -> None:
    if not IS_WIN:
        return
    inp = INPUT(type=INPUT_KEYBOARD)
    inp.u.ki = KEYBDINPUT(wVk=vk, wScan=0, dwFlags=KEYEVENTF_KEYUP if up else 0, time=0, dwExtraInfo=0)
    user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(INPUT))


def send_unicode_char(ch: str) -> None:
    if not IS_WIN:
        return
    code = ord(ch)
    for flags in (KEYEVENTF_UNICODE, KEYEVENTF_UNICODE | KEYEVENTF_KEYUP):
        inp = INPUT(type=INPUT_KEYBOARD)
        inp.u.ki = KEYBDINPUT(wVk=0, wScan=code, dwFlags=flags, time=0, dwExtraInfo=0)
        user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(INPUT))


def get_cursor() -> Tuple[int, int]:
    if not IS_WIN:
        return (0, 0)
    pt = wt.POINT()
    user32.GetCursorPos(ctypes.byref(pt))
    return (int(pt.x), int(pt.y))


def list_displays() -> List[Dict[str, Any]]:
    if mss is not None:
        with mss.mss() as sct:
            out = []
            for idx, mon in enumerate(sct.monitors[1:], start=1):
                out.append({
                    "id": idx,
                    "isMain": mon["left"] == 0 and mon["top"] == 0 or idx == 1,
                    "x": mon["left"], "y": mon["top"],
                    "width": mon["width"], "height": mon["height"],
                    "pixelsWide": mon["width"], "pixelsHigh": mon["height"],
                })
            if out:
                return out
    if IS_WIN:
        w = int(user32.GetSystemMetrics(0))
        h = int(user32.GetSystemMetrics(1))
        return [{"id": 1, "isMain": True, "x": 0, "y": 0, "width": w, "height": h, "pixelsWide": w, "pixelsHigh": h}]
    return [{"id": 1, "isMain": True, "x": 0, "y": 0, "width": 1920, "height": 1080, "pixelsWide": 1920, "pixelsHigh": 1080}]


def set_cursor_abs(x: float, y: float) -> None:
    if not IS_WIN:
        return
    ix, iy = int(round(x)), int(round(y))
    user32.SetCursorPos(ix, iy)
    cx, cy = get_cursor()
    # Mixed-DPI / multi-monitor fallback: exact normalized virtual-desktop SendInput!
    if abs(cx - ix) > 1 or abs(cy - iy) > 1:
        vx = int(user32.GetSystemMetrics(76))  # SM_XVIRTUALSCREEN
        vy = int(user32.GetSystemMetrics(77))  # SM_YVIRTUALSCREEN
        vw = max(1, int(user32.GetSystemMetrics(78)) - 1)  # SM_CXVIRTUALSCREEN
        vh = max(1, int(user32.GetSystemMetrics(79)) - 1)  # SM_CYVIRTUALSCREEN
        ax = int(round((ix - vx) * 65535.0 / vw))
        ay = int(round((iy - vy) * 65535.0 / vh))
        inp = INPUT(type=INPUT_MOUSE)
        inp.u.mi = MOUSEINPUT(dx=ax, dy=ay, mouseData=0, dwFlags=MOUSEEVENTF_MOVE | MOUSEEVENTF_ABSOLUTE | MOUSEEVENTF_VIRTUALDESK, time=0, dwExtraInfo=0)
        user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(INPUT))


def mouse_button_event(button: str, down: bool) -> None:
    if not IS_WIN:
        return
    b = button.lower()
    if b == "right":
        flag = MOUSEEVENTF_RIGHTDOWN if down else MOUSEEVENTF_RIGHTUP
    elif b in ("middle", "center"):
        flag = MOUSEEVENTF_MIDDLEDOWN if down else MOUSEEVENTF_MIDDLEUP
    else:
        flag = MOUSEEVENTF_LEFTDOWN if down else MOUSEEVENTF_LEFTUP
    inp = INPUT(type=INPUT_MOUSE)
    inp.u.mi = MOUSEINPUT(dx=0, dy=0, mouseData=0, dwFlags=flag, time=0, dwExtraInfo=0)
    user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(INPUT))


def mouse_move_rel(dx: float, dy: float) -> None:
    if not IS_WIN:
        return
    inp = INPUT(type=INPUT_MOUSE)
    inp.u.mi = MOUSEINPUT(dx=int(round(dx)), dy=int(round(dy)), mouseData=0, dwFlags=MOUSEEVENTF_MOVE, time=0, dwExtraInfo=0)
    user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(INPUT))


def mouse_scroll(dx: int, dy: int, steps: int = 3) -> None:
    if not IS_WIN:
        return
    n = max(1, min(20, steps))
    for _ in range(n):
        if dy:
            inp = INPUT(type=INPUT_MOUSE)
            inp.u.mi = MOUSEINPUT(dx=0, dy=0, mouseData=int(dy / n), dwFlags=MOUSEEVENTF_WHEEL, time=0, dwExtraInfo=0)
            user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(INPUT))
        if dx:
            inp = INPUT(type=INPUT_MOUSE)
            inp.u.mi = MOUSEINPUT(dx=0, dy=0, mouseData=int(dx / n), dwFlags=MOUSEEVENTF_HWHEEL, time=0, dwExtraInfo=0)
            user32.SendInput(1, ctypes.byref(inp), ctypes.sizeof(INPUT))
        time.sleep(0.015)


# ---------------- Precision Coordinate Resolver ----------------

def resolve_point(data: Dict[str, Any]) -> Tuple[int, int, int]:
    displays = list_displays()
    explicit_id = data.get("displayId") or data.get("displayID")
    target = None
    if explicit_id is not None:
        try:
            tid = int(explicit_id)
            target = next((d for d in displays if int(d["id"]) == tid), None)
        except Exception:
            target = None
    if target is None and STATE.last_ai_meta.get("bounds"):
        b = STATE.last_ai_meta["bounds"]
        target = {"id": STATE.last_ai_meta.get("displayID", 1), "x": b["x"], "y": b["y"], "width": b["width"], "height": b["height"]}
    if target is None and STATE.last_meta.get("bounds"):
        b = STATE.last_meta["bounds"]
        target = {"id": STATE.last_meta.get("displayID", 1), "x": b["x"], "y": b["y"], "width": b["width"], "height": b["height"]}
    if target is None:
        target = displays[0]

    def _clamp(px: float, py: float) -> Tuple[int, int, int]:
        mx = target["x"] + max(0, target["width"] - 1)
        my = target["y"] + max(0, target["height"] - 1)
        return (int(round(max(target["x"], min(mx, px)))), int(round(max(target["y"], min(my, py)))), int(target["id"]))

    # Grid cell A1..J10
    cell = str(data.get("gridCell") or "").strip().upper()
    if len(cell) >= 2 and "A" <= cell[0] <= "J" and cell[1:].isdigit():
        row = int(cell[1:])
        if 1 <= row <= 10:
            col_i = (ord(cell[0]) - 65) + 0.5
            row_i = (row - 1) + 0.5
            return _clamp(target["x"] + col_i / 10.0 * target["width"], target["y"] + row_i / 10.0 * target["height"])

    if "gridX" in data and "gridY" in data:
        cx = max(0.0, min(1.0, float(data["gridX"]) / 100.0))
        cy = max(0.0, min(1.0, float(data["gridY"]) / 100.0))
        return _clamp(target["x"] + cx * target["width"], target["y"] + cy * target["height"])

    if "nx" in data and "ny" in data:
        nx = max(0.0, min(1.0, float(data["nx"])))
        ny = max(0.0, min(1.0, float(data["ny"])))
        return _clamp(target["x"] + nx * target["width"], target["y"] + ny * target["height"])

    if "imgX" in data and "imgY" in data:
        meta = STATE.meta_by_display.get(int(target["id"])) or STATE.last_ai_meta or STATE.last_meta
        if meta:
            iw = max(1, int(meta.get("imageWidth", 1)))
            ih = max(1, int(meta.get("imageHeight", 1)))
            return _clamp(target["x"] + float(data["imgX"]) / iw * target["width"], target["y"] + float(data["imgY"]) / ih * target["height"])

    if "x" in data and "y" in data:
        return (int(round(float(data["x"]))), int(round(float(data["y"]))), int(target["id"]))

    raise ValueError("Provide (nx, ny), gridCell ('E5'), (gridX, gridY), (imgX, imgY), or (x, y).")


def smooth_move(tx: int, ty: int, duration: float = 0.18) -> None:
    sx, sy = get_cursor()
    dist = math.hypot(tx - sx, ty - sy)
    if duration <= 0.01 or dist < 4:
        set_cursor_abs(tx, ty)
        return
    steps = max(8, min(50, int(duration * 65)))
    for i in range(1, steps + 1):
        if STATE.paused:
            raise RuntimeError("LumenDesk is paused.")
        t = i / steps
        e = t * t * (3 - 2 * t)
        set_cursor_abs(sx + (tx - sx) * e, sy + (ty - sy) * e)
        time.sleep(duration / steps)
    set_cursor_abs(tx, ty)


# ---------------- Screen Capture + Precision Grid + Zoom Crop ----------------

def _draw_precision_grid(img: "Image.Image", bounds: Dict[str, Any], display_id: int, draw_grid: bool = True, marker: Optional[Tuple[float, float]] = None) -> "Image.Image":
    rgba = img.convert("RGBA")
    overlay = Image.new("RGBA", rgba.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(overlay)
    w, h = rgba.size
    if draw_grid:
        # 20x20 Precision Graph: subtle 0.05 minor sub-grid lines + bold 0.1 major lines + 0.50 center crosshair
        for i in range(1, 20):
            x = int(i * w / 20)
            y = int(i * h / 20)
            if i % 2 == 1:
                draw.line([(x, 0), (x, h)], fill=(33, 216, 247, 36), width=1)
                draw.line([(0, y), (w, y)], fill=(33, 216, 247, 36), width=1)
            else:
                major = i // 2
                alpha = 185 if major == 5 else 82
                col = (33, 216, 247, alpha) if major == 5 else (56, 148, 245, alpha)
                lw = 2 if major == 5 else 1
                draw.line([(x, 0), (x, h)], fill=col, width=lw)
                draw.line([(0, y), (w, y)], fill=col, width=lw)
                div = f"{major/10:.1f}"
                draw.rounded_rectangle([x - 11, h - 38, x + 11, h - 25], radius=2, fill=(23, 27, 36, 195))
                draw.text((x - 9, h - 37), div, fill=(33, 216, 247, 250))
                draw.rounded_rectangle([w - 26, y - 7, w - 3, y + 7], radius=2, fill=(23, 27, 36, 195))
                draw.text((w - 24, y - 6), div, fill=(33, 216, 247, 250))

        cols = "ABCDEFGHIJ"
        for i in range(10):
            cv = (i + 0.5) / 10.0
            cx = int(cv * w)
            lbl = f"{cols[i]}·{cv:.2f}"
            draw.rounded_rectangle([cx - 22, 3, cx + 22, 17], radius=3, fill=(23, 27, 36, 185))
            draw.text((cx - 19, 4), lbl, fill=(255, 255, 255, 245))
            cy = int(cv * h)
            rlbl = f"{i+1}·{cv:.2f}"
            draw.rounded_rectangle([3, cy - 7, 46, cy + 7], radius=3, fill=(23, 27, 36, 185))
            draw.text((6, cy - 6), rlbl, fill=(255, 255, 255, 245))

        info = f"D:{display_id} {bounds['width']}x{bounds['height']}"
        draw.rounded_rectangle([w - 118, h - 22, w - 6, h - 6], radius=4, fill=(23, 27, 36, 185))
        draw.text((w - 112, h - 20), info, fill=(255, 255, 255, 245))

    if marker is not None:
        mx = int(max(0.0, min(1.0, marker[0])) * w)
        my = int(max(0.0, min(1.0, marker[1])) * h)
        col = (255, 62, 115, 245)
        draw.ellipse([mx - 18, my - 18, mx + 18, my + 18], outline=col, width=3)
        draw.line([(mx - 28, my), (mx - 6, my)], fill=col, width=3)
        draw.line([(mx + 6, my), (mx + 28, my)], fill=col, width=3)
        draw.line([(mx, my - 28), (mx, my - 6)], fill=col, width=3)
        draw.line([(mx, my + 6), (mx, my + 28)], fill=col, width=3)
        draw.ellipse([mx - 3, my - 3, mx + 3, my + 3], fill=(255, 255, 255, 255))
    return Image.alpha_composite(rgba, overlay).convert("RGB")


def collect_som_marks(max_count: int = 48) -> Tuple[str, bool, List[Dict[str, Any]]]:
    """Collect deduped Win32 interactive controls with exact hardware pixel centers for Set-of-Mark (#1..#48)."""
    fg = active_window_title()
    if STATE.is_banking_title(fg):
        STATE.last_marks = []
        return fg, True, []
    items: List[Dict[str, Any]] = []
    if IS_WIN:
        try:
            u32 = ctypes.windll.user32
            hwnd = u32.GetForegroundWindow()
            displays = list_displays(); mw = max(1, displays[0]["width"]); mh = max(1, displays[0]["height"])
            ox, oy = displays[0]["x"], displays[0]["y"]
            EnumProc = ctypes.WINFUNCTYPE(ctypes.c_bool, wt.HWND, wt.LPARAM)
            def _cb(ch, _):
                if len(items) >= max_count: return False
                if not u32.IsWindowVisible(ch): return True
                ln = u32.GetWindowTextLengthW(ch)
                buf_t = ctypes.create_unicode_buffer(max(2, ln + 1))
                if ln > 0: u32.GetWindowTextW(ch, buf_t, ln + 1)
                cls_b = ctypes.create_unicode_buffer(64)
                u32.GetClassNameW(ch, cls_b, 64)
                rc = wt.RECT(); u32.GetWindowRect(ch, ctypes.byref(rc))
                rw, rh = rc.right - rc.left, rc.bottom - rc.top
                if rw >= 12 and rh >= 12:
                    cx, cy = (rc.left + rc.right) / 2.0, (rc.top + rc.bottom) / 2.0
                    nx = round(max(0.0, min(1.0, (cx - ox) / mw)), 3)
                    ny = round(max(0.0, min(1.0, (cy - oy) / mh)), 3)
                    if not any(abs(x["nx"] - nx) < 0.008 and abs(x["ny"] - ny) < 0.008 for x in items):
                        items.append({"id": len(items) + 1, "label": buf_t.value.strip()[:48] or cls_b.value, "class": cls_b.value, "nx": nx, "ny": ny, "x": int(cx), "y": int(cy), "w": rw, "h": rh})
                return True
            u32.EnumChildWindows(hwnd, EnumProc(_cb), 0)
        except Exception:
            pass
    STATE.last_marks = items
    return fg, False, items


def _draw_som_overlay(img: Any, marks: List[Dict[str, Any]]) -> Any:
    if Image is None or not marks:
        return img
    rgba = img.convert("RGBA")
    ov = Image.new("RGBA", rgba.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(ov)
    w, h = rgba.size
    for m in marks:
        mid = int(m.get("id", 0))
        px = int(float(m.get("nx", 0.5)) * w)
        py = int(float(m.get("ny", 0.5)) * h)
        bw, bh = (26 if mid >= 10 else 20), 16
        x0, y0 = max(1, min(w - bw - 1, px - bw // 2)), max(1, min(h - bh - 1, py - bh // 2))
        draw.rounded_rectangle([x0, y0, x0 + bw, y0 + bh], radius=4, fill=(10, 22, 46, 225), outline=(33, 216, 247, 245), width=2)
        draw.text((x0 + 3, y0 + 2), f"#{mid}", fill=(255, 255, 255, 255))
    return Image.alpha_composite(rgba, ov).convert("RGB")


def capture_frame(fmt: str = "jpeg", max_w: int = 1280, quality: float = 0.70, display_id: Optional[int] = None, grid: bool = False, marker: Optional[Tuple[float, float]] = None, silent: bool = False, som: bool = False) -> Tuple[bytes, Dict[str, Any]]:
    if Image is None:
        raise RuntimeError("Pillow is required for screen capture on Windows. Run Setup-LumenDesk.bat or: pip install mss pillow")

    displays = list_displays()
    mon = next((d for d in displays if int(d["id"]) == int(display_id)), displays[0]) if display_id else displays[0]

    if mss is not None:
        with mss.mss() as sct:
            idx = max(1, min(len(sct.monitors) - 1, int(mon["id"])))
            raw = sct.grab(sct.monitors[idx])
            img = Image.frombytes("RGB", raw.size, raw.bgra, "raw", "BGRX")
            mon_bounds = {"x": sct.monitors[idx]["left"], "y": sct.monitors[idx]["top"],
                          "width": sct.monitors[idx]["width"], "height": sct.monitors[idx]["height"]}
    else:
        img = ImageGrab.grab(all_screens=False).convert("RGB")
        mon_bounds = {"x": 0, "y": 0, "width": img.width, "height": img.height}

    if max_w > 0 and img.width > max_w:
        nh = max(1, int(round(img.height * max_w / img.width)))
        img = img.resize((max_w, nh), Image.LANCZOS)

    # Tiny 32x18 motion diff
    thumb = img.resize((32, 18)).convert("L").tobytes()
    diff_pct = 0.0
    if STATE.last_thumb and len(STATE.last_thumb) == len(thumb):
        diff_pct = round(sum(abs(a - b) for a, b in zip(thumb, STATE.last_thumb)) / (len(thumb) * 255) * 100.0, 2)
    STATE.last_thumb = thumb
    STATE.last_diff_pct = diff_pct

    if grid or marker is not None:
        img = _draw_precision_grid(img, mon_bounds, int(mon["id"]), draw_grid=grid, marker=marker)
    if som:
        _, blk, som_marks = collect_som_marks()
        if not blk and som_marks:
            img = _draw_som_overlay(img, som_marks)

    buf = io.BytesIO()
    if fmt.lower() == "png":
        img.save(buf, format="PNG")
    else:
        img.save(buf, format="JPEG", quality=int(max(10, min(95, quality * 100))))

    meta = {
        "displayID": int(mon["id"]),
        "bounds": mon_bounds,
        "imageWidth": img.width,
        "imageHeight": img.height,
        "frameDiffPct": diff_pct,
    }
    STATE.last_meta = meta
    STATE.meta_by_display[int(mon["id"])] = meta
    if not silent:
        STATE.last_ai_meta = meta
    return buf.getvalue(), meta


def capture_zoom_crop(nx: float, ny: float, display_id: Optional[int] = None, crop_fraction: float = 0.22, out_size: int = 560) -> Tuple[bytes, Dict[str, Any]]:
    raw_png, meta = capture_frame("png", max_w=0, quality=0.95, display_id=display_id, grid=False)
    full = Image.open(io.BytesIO(raw_png)).convert("RGB")
    fw, fh = full.size
    cnx, cny = max(0.0, min(1.0, nx)), max(0.0, min(1.0, ny))
    half = max(60, int(fw * max(0.08, min(0.5, crop_fraction)) * 0.5))
    cx, cy = int(cnx * fw), int(cny * fh)
    left = max(0, min(fw - half * 2, cx - half))
    top = max(0, min(fh - half * 2, cy - half))
    cw = min(fw, left + half * 2) - left
    ch = min(fh, top + half * 2) - top
    crop = full.crop((left, top, left + cw, top + ch)).resize((out_size, out_size), Image.LANCZOS).convert("RGBA")
    ov = Image.new("RGBA", crop.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(ov)
    # 0.01 micro-lines + 0.02 bold labeled ruler ticks
    x0, x1 = left / max(1, fw), (left + cw) / max(1, fw)
    y0, y1 = top / max(1, fh), (top + ch) / max(1, fh)
    k = int(math.ceil(x0 * 100))
    while k <= int(x1 * 100):
        vx = k / 100.0
        px = int((vx - x0) / max(1e-6, x1 - x0) * out_size)
        is_major = (k % 2 == 0)
        draw.line([(px, 0), (px, out_size)], fill=(33, 216, 247, 105 if is_major else 42), width=1)
        if is_major and 18 < px < out_size - 28:
            draw.rounded_rectangle([px - 14, 2, px + 14, 15], radius=2, fill=(18, 22, 32, 200))
            draw.text((px - 12, 3), f"{vx:.2f}", fill=(33, 216, 247, 255))
        k += 1
    ky = int(math.ceil(y0 * 100))
    while ky <= int(y1 * 100):
        vy = ky / 100.0
        py = int((vy - y0) / max(1e-6, y1 - y0) * out_size)
        is_major = (ky % 2 == 0)
        draw.line([(0, py), (out_size, py)], fill=(33, 216, 247, 105 if is_major else 42), width=1)
        if is_major and 18 < py < out_size - 16:
            draw.rounded_rectangle([2, py - 6, 30, py + 7], radius=2, fill=(18, 22, 32, 200))
            draw.text((4, py - 5), f"{vy:.2f}", fill=(33, 216, 247, 255))
        ky += 1
    rx = int((cx - left) / max(1, cw) * out_size)
    ry = int((cy - top) / max(1, ch) * out_size)
    draw.ellipse([rx - 18, ry - 18, rx + 18, ry + 18], outline=(255, 62, 115, 250), width=2)
    draw.line([(rx - 30, ry), (rx - 6, ry)], fill=(255, 62, 115, 250), width=2)
    draw.line([(rx + 6, ry), (rx + 30, ry)], fill=(255, 62, 115, 250), width=2)
    draw.line([(rx, ry - 30), (rx, ry - 6)], fill=(255, 62, 115, 250), width=2)
    draw.line([(rx, ry + 6), (rx, ry + 30)], fill=(255, 62, 115, 250), width=2)
    draw.ellipse([rx - 2, ry - 2, rx + 2, ry + 2], fill=(255, 255, 255, 255))
    out_img = Image.alpha_composite(crop, ov).convert("RGB")
    buf = io.BytesIO()
    out_img.save(buf, format="JPEG", quality=88)
    b = meta["bounds"]
    return buf.getvalue(), {
        "ok": True,
        "displayID": meta["displayID"],
        "nx": cnx, "ny": cny,
        "x": round(b["x"] + cnx * b["width"]),
        "y": round(b["y"] + cny * b["height"]),
        "format": "jpeg",
        "imageBase64": base64.b64encode(buf.getvalue()).decode("ascii"),
    }


# ---------------- App / Window / Clipboard / Reflex ----------------

def active_window_title() -> str:
    if not IS_WIN:
        return "Simulated"
    hwnd = user32.GetForegroundWindow()
    buf = ctypes.create_unicode_buffer(256)
    user32.GetWindowTextW(hwnd, buf, 256)
    return buf.value or "Desktop"


def read_clipboard() -> str:
    if not IS_WIN:
        return ""
    try:
        r = subprocess.run(["powershell", "-NoProfile", "-Command", "Get-Clipboard -Raw"], capture_output=True, text=True, timeout=3)
        return r.stdout
    except Exception:
        return ""


def write_clipboard(text: str) -> None:
    if not IS_WIN:
        return
    subprocess.run(["clip"], input=text.encode("utf-16le"), timeout=3, check=False)


def press_key_combo(key: str, mods: List[str], repeat: int = 1) -> None:
    vk = VK_MAP.get(key.lower().strip())
    if vk is None:
        raise ValueError(f"Unknown key: {key}")
    mod_vks = [VK_MAP[m.lower()] for m in mods if m.lower() in VK_MAP]
    for _ in range(max(1, min(30, repeat))):
        for mv in mod_vks:
            send_vk(mv, False)
        send_vk(vk, False)
        time.sleep(0.018)
        send_vk(vk, True)
        for mv in reversed(mod_vks):
            send_vk(mv, True)
        time.sleep(0.025)


def run_reflex(command: str) -> Dict[str, Any]:
    t0 = time.perf_counter()
    c = command.lower().strip()
    executed = True
    action = "none"
    detail = ""
    if c in ("copy",):
        press_key_combo("c", ["ctrl"]); action, detail = "key", "Copied (Ctrl+C)"
    elif c in ("paste",):
        press_key_combo("v", ["ctrl"]); action, detail = "key", "Pasted (Ctrl+V)"
    elif c in ("undo",):
        press_key_combo("z", ["ctrl"]); action, detail = "key", "Undo (Ctrl+Z)"
    elif c in ("redo",):
        press_key_combo("y", ["ctrl"]); action, detail = "key", "Redo (Ctrl+Y)"
    elif c in ("save",):
        press_key_combo("s", ["ctrl"]); action, detail = "key", "Save (Ctrl+S)"
    elif c in ("new tab",):
        press_key_combo("t", ["ctrl"]); action, detail = "key", "New Tab"
    elif c in ("close tab",):
        press_key_combo("w", ["ctrl"]); action, detail = "key", "Close Tab"
    elif c in ("escape", "esc", "pause menu"):
        press_key_combo("escape", []); action, detail = "key", "Escape"
    elif c in ("jump",):
        press_key_combo("space", []); action, detail = "key", "Jump"
    elif c in ("scroll down",):
        mouse_scroll(0, -360); action, detail = "scroll", "Scrolled down"
    elif c in ("scroll up",):
        mouse_scroll(0, 360); action, detail = "scroll", "Scrolled up"
    elif c in ("click",):
        mouse_button_event("left", True); time.sleep(0.03); mouse_button_event("left", False); action, detail = "click", "Clicked"
    elif c in ("aura on",):
        STATE.manual_glow = True; action, detail = "glow", "Liquid Blue Aura ON"
    elif c in ("aura off",):
        STATE.manual_glow = False; action, detail = "glow", "Aura OFF"
    elif c.startswith("type "):
        txt = command[5:]
        for ch in txt:
            send_unicode_char(ch)
            time.sleep(0.012)
        action, detail = "type", f"Typed {len(txt)} chars"
    elif c.startswith("open "):
        app = command[5:].strip()
        if IS_WIN:
            subprocess.Popen(["cmd", "/c", "start", "", app], shell=False)
        action, detail = "open_app", f"Opening {app}"
    else:
        executed = False
        detail = f"No local reflex for: {command}"
    ms = round((time.perf_counter() - t0) * 1000, 2)
    if executed:
        STATE.log("reflex", detail, "active")
    return {"ok": True, "executed": executed, "action": action, "detail": detail, "latencyMs": ms}


# ---------------- Curved Liquid Glass Overlay (Windows) ----------------

def start_overlay_thread() -> None:
    # Opt-in safe 64-bit overlay (--overlay flag) — prevents Win32 HWND handle truncation / Explorer glitches!
    if not IS_WIN or "--overlay" not in sys.argv:
        return
    try:
        import tkinter as tk
    except Exception as e:
        _log(f"Overlay unavailable: {e}")
        return

    def _run() -> None:
        try:
            root = tk.Tk()
            root.overrideredirect(True)
            root.attributes("-topmost", True)
            root.attributes("-transparentcolor", "#010203")
            root.configure(bg="#010203")
            sw = int(user32.GetSystemMetrics(0))
            sh = int(user32.GetSystemMetrics(1))
            root.geometry(f"{sw}x{sh}+0+0")
            canvas = tk.Canvas(root, width=sw, height=sh, bg="#010203", highlightthickness=0)
            canvas.pack()

            # Use 64-bit-safe GetWindowLongPtrW / SetWindowLongPtrW with proper argtypes/restype!
            hwnd = wt.HWND(int(user32.GetParent(root.winfo_id()) or root.winfo_id()))
            GWL_EXSTYLE = -20
            WS_EX_LAYERED = 0x80000
            WS_EX_TRANSPARENT = 0x20
            WS_EX_TOOLWINDOW = 0x80
            is_64 = ctypes.sizeof(ctypes.c_void_p) == 8
            get_wl = user32.GetWindowLongPtrW if (is_64 and hasattr(user32, "GetWindowLongPtrW")) else user32.GetWindowLongW
            set_wl = user32.SetWindowLongPtrW if (is_64 and hasattr(user32, "SetWindowLongPtrW")) else user32.SetWindowLongW
            get_wl.argtypes = [wt.HWND, ctypes.c_int]
            get_wl.restype = ctypes.c_ssize_t
            set_wl.argtypes = [wt.HWND, ctypes.c_int, ctypes.c_ssize_t]
            set_wl.restype = ctypes.c_ssize_t
            cur = get_wl(hwnd, GWL_EXSTYLE)
            set_wl(hwnd, GWL_EXSTYLE, cur | WS_EX_LAYERED | WS_EX_TRANSPARENT | WS_EX_TOOLWINDOW)

            def draw_rounded_ring(on: bool) -> None:
                canvas.delete("all")
                if not on:
                    return
                r, pad, col = 26, 3, STATE.primary_hex
                canvas.create_arc(pad, pad, pad + 2*r, pad + 2*r, start=90, extent=90, style="arc", outline=col, width=3)
                canvas.create_arc(sw - pad - 2*r, pad, sw - pad, pad + 2*r, start=0, extent=90, style="arc", outline=col, width=3)
                canvas.create_arc(sw - pad - 2*r, sh - pad - 2*r, sw - pad, sh - pad, start=270, extent=90, style="arc", outline=col, width=3)
                canvas.create_arc(pad, sh - pad - 2*r, pad + 2*r, sh - pad, start=180, extent=90, style="arc", outline=col, width=3)
                canvas.create_line(pad + r, pad, sw - pad - r, pad, fill=col, width=3)
                canvas.create_line(pad + r, sh - pad, sw - pad - r, sh - pad, fill=col, width=3)
                canvas.create_line(pad, pad + r, pad, sh - pad - r, fill=col, width=3)
                canvas.create_line(sw - pad, pad + r, sw - pad, sh - pad - r, fill=col, width=3)

            last_on = False

            def tick() -> None:
                nonlocal last_on
                on = STATE.glow_visible()
                if on != last_on:
                    draw_rounded_ring(on)
                    last_on = on
                root.after(180, tick)

            tick()
            root.mainloop()
        except Exception as e:
            _log(f"Overlay error (non-fatal): {e}")

    threading.Thread(target=_run, daemon=True).start()


def start_kill_switch_thread() -> None:
    if not IS_WIN:
        return

    def _watch() -> None:
        while True:
            # Ctrl + Alt + Shift + Esc
            if (user32.GetAsyncKeyState(0x11) & 0x8000) and (user32.GetAsyncKeyState(0x12) & 0x8000) and (user32.GetAsyncKeyState(0x10) & 0x8000) and (user32.GetAsyncKeyState(0x1B) & 0x8000):
                STATE.paused = True
                for k in list(STATE.held_keys):
                    vk = VK_MAP.get(k)
                    if vk:
                        send_vk(vk, True)
                STATE.held_keys.clear()
                STATE.log("pause", "Emergency Stop (Ctrl+Alt+Shift+Esc)", "paused")
                time.sleep(0.5)
            time.sleep(0.06)

    threading.Thread(target=_watch, daemon=True).start()


# ---------------- HTTP Server ----------------

class AuraHandler(BaseHTTPRequestHandler):
    def log_message(self, format: str, *args: Any) -> None:
        return

    def _add_cors(self) -> None:
        origin = self.headers.get("Origin", "*")
        self.send_header("Access-Control-Allow-Origin", origin if origin else "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Authorization, Content-Type, Cache-Control, Pragma")
        self.send_header("Access-Control-Expose-Headers", "X-LumenDesk-Display-Id, X-LumenDesk-Bounds, X-LumenDesk-Width, X-LumenDesk-Height, X-LumenDesk-Diff, X-LumenDesk-Source")
        self.send_header("Access-Control-Allow-Private-Network", "true")
        self.send_header("Vary", "Origin")

    def do_OPTIONS(self) -> None:
        self.send_response(204)
        self._add_cors()
        self.send_header("Content-Length", "0")
        self.end_headers()

    def _send_json(self, obj: Dict[str, Any], code: int = 200) -> None:
        body = json.dumps(obj).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self._add_cors()
        self.end_headers()
        self.wfile.write(body)

    def _auth_ok(self, query: Dict[str, List[str]]) -> bool:
        auth = self.headers.get("Authorization", "")
        if auth.lower().startswith("bearer "):
            if secrets.compare_digest(_clean_token(auth[7:]), TOKEN):
                return True
        qtok = _clean_token((query.get("token") or [""])[0])
        if qtok and secrets.compare_digest(qtok, TOKEN):
            return True
        return False

    def do_GET(self) -> None:
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        qs = urllib.parse.parse_qs(parsed.query)
        if path == "/health":
            self._send_json({"ok": True, "name": "LumenDesk", "version": "7.1.0", "platform": "windows", "port": PORT})
            return
        if not self._auth_ok(qs):
            self._send_json({"ok": False, "error": "Unauthorized. Supply Bearer token from ~/.lumendesk/token."}, 401)
            return

        if path in ("/", "/live", "/studio"):
            tq = urllib.parse.quote(TOKEN)
            html = """<!doctype html><html lang='en'><head><meta charset='utf-8'/><meta name='viewport' content='width=device-width,initial-scale=1'/><title>LumenDesk 7.1.0 Studio</title>
<style>
:root{--bg:#0d111a;--sky:#89c9f8;--blue:#1894f5;--cyan:#21d8f7;--red:#d9384e;--green:#39d98a;--glass:rgba(255,255,255,.06);--border:rgba(137,201,248,.24)}
*{box-sizing:border-box;margin:0;padding:0;font-family:-apple-system,'Segoe UI',system-ui,sans-serif}
body{background:radial-gradient(circle at 12% 0%,rgba(56,97,232,.30),transparent 42%),radial-gradient(circle at 88% 18%,rgba(33,216,247,.18),transparent 42%),var(--bg);color:#fff;min-height:100vh;padding:14px}
.wrap{max-width:1240px;margin:0 auto;display:grid;gap:12px}
.glass{background:linear-gradient(155deg,rgba(255,255,255,.10),rgba(255,255,255,.03));border:1px solid var(--border);border-radius:20px;padding:14px;backdrop-filter:blur(26px) saturate(160%);box-shadow:0 18px 46px rgba(0,0,0,.38),inset 0 1px 0 rgba(255,255,255,.20)}
.row{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap}
.brand{font-size:19px;font-weight:700}.brand span{color:var(--sky)}
.pill{padding:6px 13px;border-radius:999px;background:linear-gradient(135deg,#3861e8,#1894f5,#21d8f7);color:#fff;text-decoration:none;font-size:12px;font-weight:600;border:none;cursor:pointer}
.pill.ghost{background:rgba(255,255,255,.08);border:1px solid rgba(255,255,255,.16)}
.pill.danger{background:var(--red)}.pill.live{background:linear-gradient(135deg,#1f9d63,#39d98a);color:#061a10}
.main{display:grid;grid-template-columns:1.5fr 1fr;gap:12px}
@media(max-width:920px){.main{grid-template-columns:1fr}}
img{width:100%;border-radius:14px;border:1px solid var(--border);margin-top:8px;background:#070a10;cursor:crosshair;display:block}
input,select,textarea{background:rgba(8,12,20,.72);color:#fff;border:1px solid var(--border);border-radius:11px;padding:7px 10px;font-size:12px}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(170px,1fr));gap:8px;margin-top:8px}
.chip{padding:9px 11px;border-radius:12px;background:rgba(10,14,22,.65);border:1px solid rgba(255,255,255,.10);font-size:11.5px;color:rgba(235,244,255,.88)}
.log{max-height:150px;overflow:auto;font-family:Consolas,monospace;font-size:11px;color:#bde3ff;background:rgba(7,10,16,.65);border-radius:12px;padding:8px;margin-top:8px}
.badge{font-size:11px;color:var(--sky);padding:3px 9px;border-radius:999px;background:rgba(24,148,245,.16);border:1px solid var(--border)}
.muted{font-size:11px;color:rgba(220,235,255,.68)}
</style></head><body><div class='wrap'>
<div class='glass row'>
  <div class='brand'>Lumen<span>Desk</span> 7.1.0 · Dual-Brain Studio <span class='badge' id='st'>Ready</span> <span class='badge' id='fpsBadge'>60 FPS local · 1–2 FPS AI</span></div>
  <div class='row'>
    <select id='previewFpsSel' title='Local Viewport Preview Rate (auto-sleeps when minimized)'>
      <option value='16' selected>60 FPS Local</option>
      <option value='33'>30 FPS Local</option>
      <option value='66'>15 FPS Eco</option>
      <option value='950'>1 FPS Idle</option>
    </select>
    <button class='pill ghost' id='autoBtn' onclick='toggleAuto()'>Live Auto: ON</button>
    <button class='pill ghost' onclick='openChessArena()'>♟ Chess</button>
    <button class='pill ghost' onclick='motionStrip()'>2×2 Motion Strip</button>
    <button class='pill ghost' onclick='checkUpd()'>Check Updates</button>
    <button class='pill danger' onclick="post('/api/pause',{})">Stop</button>
  </div>
</div>
<div class='main'>
  <div class='glass'>
    <div class='row'><strong>Interactive Live Viewport (20×20 Graph)</strong><span class='muted'>Click anywhere to control · Kill: Ctrl+Alt+Shift+Esc</span></div>
    <img id='view' alt='Live Screen' onclick='clickView(event)'/>
    <div class='row' style='margin-top:10px'>
      <input id='reflexIn' placeholder='Instant <10ms reflex (copy, paste, new tab, scroll down, open notepad)...' style='flex:1' onkeydown="if(event.key==='Enter')runReflex()"/>
      <button class='pill' onclick='runReflex()'>Run Reflex</button>
    </div>
    <div id='rMsg' style='font-size:11px;color:var(--cyan);margin-top:6px'></div>
  </div>
  <div style='display:grid;gap:12px'>
    <div class='glass'>
      <div class='row'><strong>Built-In Gemini Live Stream (Zero Extension!)</strong><span class='badge' id='streamSt'>Idle</span></div>
      <div class='muted' style='margin-top:4px'>60 FPS local preview · smart motion-gated 1–2 FPS frames to Gemini Live (cloud limit). Multi-key failover supported.</div>
      <div class='row' style='margin-top:8px'>
        <input id='liveKeys' type='password' placeholder='AI Studio API key(s), comma/newline separated' style='flex:1'/>
        <select id='liveModel'><option value='models/gemini-live-1' selected>gemini-live-1</option><option value='models/gemini-4-live'>gemini-4-live</option></select>
      </div>
      <div class='row' style='margin-top:8px'>
        <select id='liveFps'><option value='1'>1 FPS AI</option><option value='2' selected>2 FPS AI</option></select>
        <select id='plannerModel' title='Deep Reasoning Brain paired with Live Voice'>
          <option value='gemini-4-carbon' selected>Brain: gemini-4-carbon</option>
          <option value='gemini-2.5-pro'>Brain: gemini-2.5-pro</option>
          <option value='gemini-2.5-flash'>Brain: gemini-2.5-flash</option>
        </select>
        <select id='domainMode' title='Domain Mastery Playbook'>
          <option value='precision' selected>Mode: 5-Layer Precision</option>
          <option value='excel'>Mode: Excel Pro</option>
          <option value='minecraft'>Mode: Minecraft Pro</option>
          <option value='office'>Mode: Word / PPT Pro</option>
        </select>
        <label class='muted'><input type='checkbox' id='liveMicChk' checked/> Mic</label>
        <label class='muted'><input type='checkbox' id='liveModChk'/> Text only</label>
        <button class='pill' id='streamBtn' onclick='toggleStream()'>Start Stream</button>
      </div>
      <div class='row' style='margin-top:8px'>
        <input id='liveTxt' placeholder='Send text to live stream…' style='flex:1' onkeydown="if(event.key==='Enter')sendLiveText()"/>
        <button class='pill ghost' onclick='sendLiveText()'>Send</button>
      </div>
      <div class='log' id='liveLog' style='max-height:110px'>Ready — paste an AI Studio key and click Start Stream.</div>
    </div>
    <div class='glass'>
      <div class='row'><strong>1,350 Modular Tools (45 Packs + Pipeline · Bank-Safe)</strong><span class='badge' id='packBadge' style='cursor:pointer' onclick='openToolsModal()' title='Click to browse &amp; search all 1,350 tools!'>Loading…</span></div>
      <div class='row' style='margin-top:8px'>
        <select id='packSel' onchange='renderPackTools()' style='flex:1'></select>
        <select id='packToolSel' style='flex:1'></select>
      </div>
      <div class='row' style='margin-top:8px'>
        <input id='packArgs' value='{}' placeholder='JSON args e.g. {"item":"iron pickaxe"}' style='flex:1;font-family:Consolas,monospace'/>
        <button class='pill' onclick='runPackTool()'>Run Tool</button>
      </div>
      <div id='packOut' class='muted' style='margin-top:6px;word-break:break-word'></div>
    </div>
    <div class='glass'>
      <div class='row'><strong>Minecraft Direct Bridge (Zero Slow Clicking)</strong><span class='badge' id='mcBridgeBadge'>Datapack + RCON</span></div>
      <div class='row' style='margin-top:8px'>
        <select id='mcWorldSel' style='flex:1'><option value=''>Click Scan Worlds…</option></select>
        <button class='pill ghost' onclick='mcScanWorlds()'>Scan Worlds</button>
        <button class='pill' onclick='mcInstallPack()'>Install Datapack</button>
      </div>
      <div class='row' style='margin-top:8px'>
        <input id='mcRconIn' placeholder='RCON cmd (e.g. time set day)' style='flex:1;font-family:Consolas,monospace' onkeydown="if(event.key==='Enter')mcSendRcon()"/>
        <button class='pill ghost' onclick='mcSendRcon()'>Run RCON</button>
      </div>
      <div id='mcBridgeOut' class='muted' style='margin-top:6px;word-break:break-word'>Singleplayer/own local server only · RCON pass lives in ~/.lumendesk/mc_rcon.json</div>
    </div>
    <div class='glass'>
      <strong>Security &amp; Smart Controls</strong>
      <div class='row' style='margin-top:8px'>
        <label style='font-size:12px'><input type='checkbox' id='privChk' checked onchange='saveScopes()'/> Privacy Shield</label>
        <label style='font-size:12px'><input type='checkbox' id='safeChk' checked onchange='saveScopes()'/> Safety Gate</label>
      </div>
      <div class='row' style='margin-top:8px'>
        <select id='scopeSel' onchange='saveScopes()' style='flex:1'><option value='full'>Scope: Full Control</option><option value='read_only'>Scope: Read-Only Coach</option><option value='chrome_only'>Scope: Chrome Only</option></select>
        <select id='voiceSel' onchange='saveScopes()' style='flex:1'><option value='balanced'>Voice: Balanced</option><option value='gaming'>Voice: Gaming Callouts</option><option value='study'>Voice: Study Detail</option></select>
      </div>
      <div class='row' style='margin-top:8px'>
        <button class='pill' onclick='copyTok()'>Copy Extension Token</button>
        <button class='pill danger' onclick='bankSafe()'>Bank Safe (OFF ALL)</button>
        <button class='pill ghost' onclick='rotateTok()'>Rotate Token</button>
        <button class='pill ghost' onclick='runDiag()'>Diagnostics</button>
        <button class='pill ghost' onclick='showPair()'>Pairing Info</button>
        <button class='pill ghost' id='updBtn' onclick='installUpd()' style='display:none'>Download Update</button>
      </div>
      <div class='row' style='margin-top:8px'>
        <input id='macroName' placeholder='Quick Macro name...' style='flex:1'/>
        <button class='pill ghost' onclick='saveMacro()'>Save</button>
        <button class='pill ghost' onclick='listMacros()'>List</button>
      </div>
      <div id='hubOut' style='font-size:11px;color:var(--sky);margin-top:6px'></div>
    </div>
  </div>
</div>
<div class='glass'>
  <div class='row'><strong>Live Timeline &amp; Audit Log</strong><button class='pill ghost' style='padding:4px 10px' onclick='refreshLog()'>Refresh</button></div>
  <div class='log' id='logBox'>Waiting for actions…</div>
</div>
<div id='chessModal' style='display:none;position:fixed;inset:0;z-index:9998;background:rgba(5,9,18,.8);backdrop-filter:blur(12px);align-items:center;justify-content:center;padding:14px'>
  <div class='glass' style='width:min(860px,96vw);max-height:92vh;overflow:auto;display:grid;grid-template-columns:minmax(260px,430px) 1fr;gap:14px'>
    <div style='display:flex;flex-direction:column;gap:8px'>
      <div class='row'><span id='chessClkB' class='badge'>♚ 10:00</span><span id='chessStatus' class='muted'>White to move</span><span id='chessClkW' class='badge'>♔ 10:00</span></div>
      <div style='height:6px;border-radius:999px;background:#1e293b;overflow:hidden'><div id='chessEvalFill' style='height:100%;width:50%;background:linear-gradient(90deg,#fff,#89c9f8)'></div></div>
      <div id='chessBoard' style='display:grid;grid-template-columns:repeat(8,1fr);border-radius:12px;overflow:hidden;border:2px solid var(--border)'></div>
    </div>
    <div style='display:flex;flex-direction:column;gap:8px'>
      <div class='row'><strong>♟ FIDE Chess Arena (E.I.01)</strong><button class='pill ghost' onclick='LumenChess.close()'>Close ✕</button></div>
      <div class='row'><select id='chessDiffSel'><option value='1'>Casual D1</option><option value='2'>Club D2</option><option value='3' selected>Strong D3</option><option value='4'>Master D4</option></select><select id='chessSideSel'><option value='b' selected>Play White</option><option value='w'>Play Black</option></select><select id='chessTcSel'><option value='180,2'>Blitz 3+2</option><option value='600,5' selected>Rapid 10+5</option><option value='900,10'>Rapid 15+10</option></select></div>
      <div class='row'><button class='pill' onclick='LumenChess.newGame(false)'>New Game</button><button class='pill ghost' onclick='LumenChess.newGame(true)'>Chess960</button><button class='pill ghost' onclick='LumenChess.hint()'>Hint</button><button class='pill ghost' onclick='LumenChess.undo()'>Undo</button><button class='pill ghost' onclick='LumenChess.flip()'>Flip</button><button class='pill ghost' onclick='LumenChess.offerDraw()'>Draw (=)</button><button class='pill danger' onclick='LumenChess.resign()'>Resign</button></div>
      <div id='chessMoves' class='log' style='flex:1;min-height:110px'>No moves yet!</div>
    </div>
  </div>
</div>
<div id='toolsModal' style='display:none;position:fixed;inset:0;z-index:9999;background:rgba(5,9,18,.78);backdrop-filter:blur(12px);align-items:center;justify-content:center;padding:16px'>
  <div class='glass' style='width:min(940px,96vw);max-height:86vh;display:flex;flex-direction:column;gap:10px'>
    <div class='row'><strong id='toolsModalTitle'>All LumenDesk Tools</strong><button class='pill ghost' onclick="document.getElementById('toolsModal').style.display='none'">Close ✕</button></div>
    <input id='toolsSearch' placeholder='Search all 1,350 tools (sys_cpu, xl_, mc_, word_, ppt_, finder_)…' oninput='renderModalTools()'/>
    <div id='toolsModalChips' class='row' style='justify-content:flex-start;max-height:92px;overflow:auto'></div>
    <div id='toolsModalList' class='grid' style='flex:1;overflow:auto;grid-template-columns:repeat(auto-fill,minmax(240px,1fr))'></div>
  </div>
</div>
</div>
<script src='/chess.js?token=__TOKEN__'></script>
<script>
function openChessArena(){if(window.LumenChess)LumenChess.open();}
let T='__TOKEN__';let autoOn=true;let prevTimer=null;let prevUrl=null;let latestBlob=null;let fpsArr=[];let packCatalog={};
let ws=null,liveReady=false,videoTmr=null,keyIdx=0,failovers=0,micStream=null,micCtx=null,micNode=null,playCtx=null,nextPlay=0;
try{const k=localStorage.getItem('ld_live_keys');if(k)document.getElementById('liveKeys').value=k;}catch(_){}
async function api(m,p,b){const o={method:m,headers:{Authorization:'Bearer '+T}};if(b!==undefined){o.headers['Content-Type']='application/json';o.body=JSON.stringify(b);}const r=await fetch(p,o);return r.json();}
function post(p,b){return api('POST',p,b).then(d=>{document.getElementById('rMsg').textContent=JSON.stringify(d).slice(0,220);refreshLog();});}
function logLive(m){const el=document.getElementById('liveLog');el.innerHTML+=('<br/>'+String(m).replace(/</g,'&lt;'));el.scrollTop=el.scrollHeight;}
function runReflex(){const el=document.getElementById('reflexIn');const c=el.value.trim();if(!c)return;el.value='';post('/api/reflex',{command:c});}
function clickView(e){const r=e.target.getBoundingClientRect();const nx=(e.clientX-r.left)/r.width;const ny=(e.clientY-r.top)/r.height;post('/api/click',{nx,ny,button:'left',clicks:1});}
function toggleAuto(){autoOn=!autoOn;document.getElementById('autoBtn').textContent='Live Auto: '+(autoOn?'ON':'OFF');if(autoOn)pumpPreview();}
async function pumpPreview(){
  clearTimeout(prevTimer);
  if(!autoOn)return;
  const delay=document.hidden?800:Math.max(16,Number(document.getElementById('previewFpsSel').value||16));
  try{
    const res=await fetch('/frame.jpg?grid=1&maxWidth=1280&quality=0.68&silent=1&token='+T+'&_='+Date.now(),{cache:'no-store'});
    if(res.ok){
      const blob=await res.blob();latestBlob=blob;
      const u=URL.createObjectURL(blob);
      const im=new Image();
      im.onload=()=>{
        if(prevUrl)URL.revokeObjectURL(prevUrl);
        prevUrl=u;document.getElementById('view').src=u;
        const now=performance.now();fpsArr.push(now);fpsArr=fpsArr.filter(t=>now-t<1500);
        const fps=(fpsArr.length/1.5).toFixed(0);
        document.getElementById('fpsBadge').textContent=fps+' FPS local · 1–2 FPS AI';
      };
      im.onerror=()=>URL.revokeObjectURL(u);
      im.src=u;
    }
  }catch(_){}
  if(autoOn)prevTimer=setTimeout(pumpPreview,delay);
}
async function motionStrip(){autoOn=false;document.getElementById('autoBtn').textContent='Live Auto: OFF';const d=await api('GET','/api/motion_strip');if(d.imageBase64)document.getElementById('view').src='data:image/jpeg;base64,'+d.imageBase64;}
async function saveScopes(){await api('POST','/api/scopes',{privacyEnabled:privChk.checked,safetyGate:safeChk.checked,scope:scopeSel.value,voiceStyle:voiceSel.value});document.getElementById('hubOut').textContent='Saved security & voice profile.';}
async function bankSafe(){stopStream();const d=await api('POST','/api/bank_safe',{});document.getElementById('hubOut').textContent=d.ok?'Bank Safe ON — control paused, held keys released, stream stopped & RAM cleared!':(d.error||'Failed');}
async function copyTok(){try{await navigator.clipboard.writeText(T);document.getElementById('hubOut').textContent='Token copied! Paste into Chrome Extension -> Save.';}catch(e){prompt('Copy this token:',T);}}
async function rotateTok(){if(!confirm('Generate a brand-new token and invalidate the old one?'))return;const d=await api('POST','/api/token/rotate',{});if(d.ok&&d.token){T=d.token;try{await navigator.clipboard.writeText(T);}catch(_){}document.getElementById('hubOut').textContent='Token rotated & copied! Re-paste into Chrome Extension -> Save.';}}
async function runDiag(){const d=await api('GET','/api/diagnostics');document.getElementById('hubOut').textContent='OK v'+d.version+' · port '+d.port+' · '+d.displayCount+' display(s) · packs='+d.packToolCount+' · capture='+d.captureBackend+' · CORS/PNA=ON · uptime='+d.uptimeSec+'s';}
async function saveMacro(){const n=(document.getElementById('macroName').value||'').trim()||'QuickMacro';const d=await api('POST','/api/macros',{name:n,steps:[{tool:'reflex',command:'copy'}]});document.getElementById('hubOut').textContent=d.ok?('Saved macro '+n+' ('+d.count+' total)'):(d.error||'Failed');}
async function listMacros(){const d=await api('GET','/api/macros');document.getElementById('hubOut').textContent='Macros: '+((d.macros||[]).map(m=>m.name).join(', ')||'none yet');}
async function showPair(){const d=await api('GET','/api/pair_info');document.getElementById('hubOut').textContent='Pair URI: '+d.scheme+' (use ~/.lumendesk/token)';}
async function checkUpd(){const d=await api('GET','/api/update_check');document.getElementById('hubOut').textContent=d.ok?(d.updateAvailable?('Update v'+d.latest+' ready!'):('Up to date (v'+d.current+')')):(d.error||'Update check failed');document.getElementById('updBtn').style.display=d.updateAvailable?'inline-flex':'none';}
async function installUpd(){document.getElementById('hubOut').textContent='Downloading update to Downloads…';const d=await api('POST','/api/update_install',{});document.getElementById('hubOut').textContent=d.ok?('Saved '+d.path+' — opened in Explorer!'):('Update error: '+(d.error||'failed'));}
async function refreshLog(){const d=await api('GET','/api/timeline');document.getElementById('logBox').innerHTML=(d.steps||[]).map(s=>s.ts+' · '+s.action+' — '+s.detail).join('<br/>')||'No actions yet';}
async function loadPacks(){
  try{
    const d=await api('GET','/api/packs');
    if(!d.ok){document.getElementById('packBadge').textContent='Unavailable';return;}
    packCatalog=d.packs||{};
    document.getElementById('packBadge').textContent=(d.packCount||0)+' packs · '+(d.toolCount||0)+' tools ▾';
    const sel=document.getElementById('packSel');
    sel.innerHTML=Object.keys(packCatalog).sort().map(k=>'<option value="'+k+'">'+k+' ('+(packCatalog[k].count||0)+')</option>').join('');
    renderPackTools();
  }catch(_){document.getElementById('packBadge').textContent='Error';}
}
let modalPack='__all__';
function openToolsModal(){document.getElementById('toolsModal').style.display='flex';renderModalTools();document.getElementById('toolsSearch').focus();}
function renderModalTools(){
  const q=(document.getElementById('toolsSearch').value||'').trim().toLowerCase();
  const keys=Object.keys(packCatalog).sort();
  let total=0;keys.forEach(k=>total+=(packCatalog[k].count||0));
  document.getElementById('toolsModalTitle').textContent='All LumenDesk Tools ('+LIVE_TOOLS.length+' live schemas + '+total.toLocaleString()+' modular tools · '+keys.length+' packs)';
  const chips=document.getElementById('toolsModalChips');
  chips.innerHTML='';
  ['__all__','__live__'].concat(keys).forEach(k=>{
    const lbl=k==='__all__'?'All ('+(total+LIVE_TOOLS.length)+')':(k==='__live__'?'Live ('+LIVE_TOOLS.length+')':k+' ('+(packCatalog[k].count||0)+')');
    const b=document.createElement('button');
    b.className='pill '+(modalPack===k?'':'ghost');
    b.style.cssText='padding:3px 9px;font-size:10.5px';
    b.textContent=lbl;
    b.onclick=()=>{modalPack=k;renderModalTools();};
    chips.appendChild(b);
  });
  const items=[];
  if(modalPack==='__all__'||modalPack==='__live__')LIVE_TOOLS.forEach(t=>{if(!q||t.name.toLowerCase().includes(q)||(t.description||'').toLowerCase().includes(q))items.push({name:t.name,pack:'live_schema'});});
  keys.forEach(k=>{if(modalPack!=='__all__'&&modalPack!==k)return;(packCatalog[k].tools||[]).forEach(t=>{if(!q||t.toLowerCase().includes(q)||k.toLowerCase().includes(q))items.push({name:t,pack:k});});});
  document.getElementById('toolsModalList').innerHTML=items.slice(0,400).map(it=>'<div class="chip"><b>'+it.name+'</b><br/><span class="muted">'+it.pack+'</span></div>').join('')+(items.length>400?'<div class="muted">Showing 400 of '+items.length+' — type to filter!</div>':'');
}
function renderPackTools(){
  const pk=document.getElementById('packSel').value;
  const tools=(packCatalog[pk]&&packCatalog[pk].tools)||[];
  document.getElementById('packToolSel').innerHTML=tools.map(t=>'<option value="'+t+'">'+t+'</option>').join('');
}
async function runPackTool(){
  const tool=document.getElementById('packToolSel').value;
  let args={};try{args=JSON.parse(document.getElementById('packArgs').value||'{}');}catch(e){document.getElementById('packOut').textContent='Invalid JSON args';return;}
  const d=await api('POST','/api/packs/run',{tool,args});
  document.getElementById('packOut').textContent=JSON.stringify(d).slice(0,320);
}
async function mcScanWorlds(){
  const d=await api('GET','/api/mc/worlds');
  const sel=document.getElementById('mcWorldSel');
  if(d.ok&&d.worlds&&d.worlds.length){
    sel.innerHTML=d.worlds.map(w=>'<option value="'+String(w.name).replace(/"/g,'&quot;')+'">'+w.name+(w.hasLumenDeskPack?' ✓':'')+'</option>').join('');
    document.getElementById('mcBridgeOut').textContent='Found '+d.worlds.length+' world(s). Select one & click Install Datapack!';
  }else{
    sel.innerHTML='<option value="">No Java worlds found</option>';
    document.getElementById('mcBridgeOut').textContent=d.error||'No Java saves found in .minecraft/saves.';
  }
}
async function mcInstallPack(){
  const world=document.getElementById('mcWorldSel').value;
  if(!world){document.getElementById('mcBridgeOut').textContent='Scan & select a world first.';return;}
  const d=await api('POST','/api/mc/install_datapack',{world});
  document.getElementById('mcBridgeOut').textContent=d.ok?('Installed lumendesk_mc_pack in '+d.world+'! Run /reload in-game, then /function lumendesk:safe_shelter'):(d.error||'Install failed');
}
async function mcSendRcon(){
  const cmd=document.getElementById('mcRconIn').value.trim();
  if(!cmd)return;
  const d=await api('POST','/api/mc/command',{command:cmd});
  document.getElementById('mcBridgeOut').textContent=d.ok?('RCON OK: '+(d.response||'(empty)')):(d.error||'RCON failed');
}
const LIVE_TOOLS=[
  {name:'click',description:'Click screen at normalized nx,ny (0..1) or gridCell A1..J10.',parameters:{type:'OBJECT',properties:{nx:{type:'NUMBER'},ny:{type:'NUMBER'},gridCell:{type:'STRING'},button:{type:'STRING'},clicks:{type:'INTEGER'}}}},
  {name:'move',description:'Move mouse to nx,ny (0..1).',parameters:{type:'OBJECT',properties:{nx:{type:'NUMBER'},ny:{type:'NUMBER'}},required:['nx','ny']}},
  {name:'drag',description:'Drag from (from_nx,from_ny) to (to_nx,to_ny).',parameters:{type:'OBJECT',properties:{from_nx:{type:'NUMBER'},from_ny:{type:'NUMBER'},to_nx:{type:'NUMBER'},to_ny:{type:'NUMBER'}},required:['from_nx','from_ny','to_nx','to_ny']}},
  {name:'scroll',description:'Scroll wheel delta (negative dy = down).',parameters:{type:'OBJECT',properties:{dx:{type:'INTEGER'},dy:{type:'INTEGER'}},required:['dy']}},
  {name:'type_text',description:'Type text into focused window.',parameters:{type:'OBJECT',properties:{text:{type:'STRING'}},required:['text']}},
  {name:'press_key',description:'Press key with optional modifiers.',parameters:{type:'OBJECT',properties:{key:{type:'STRING'},modifiers:{type:'ARRAY',items:{type:'STRING'}}},required:['key']}},
  {name:'open_app',description:'Launch or focus a Windows app.',parameters:{type:'OBJECT',properties:{name:{type:'STRING'}},required:['name']}},
  {name:'reflex',description:'Instant local <10ms command router.',parameters:{type:'OBJECT',properties:{command:{type:'STRING'}},required:['command']}},
  {name:'zoom_crop',description:'560x560 3x ruler zoom crop sent back into stream.',parameters:{type:'OBJECT',properties:{nx:{type:'NUMBER'},ny:{type:'NUMBER'}},required:['nx','ny']}},
  {name:'ui_tree',description:'Read foreground OS UI control tree.',parameters:{type:'OBJECT',properties:{}}},
  {name:'click_element',description:'Click element from ui_tree by id or query.',parameters:{type:'OBJECT',properties:{id:{type:'INTEGER'},query:{type:'STRING'}}}},
  {name:'window_action',description:'minimize, maximize, restore, snap_left, snap_right, move_resize, close.',parameters:{type:'OBJECT',properties:{action:{type:'STRING'}},required:['action']}},
  {name:'system_info',description:'Get OS, RAM, disk & active window.',parameters:{type:'OBJECT',properties:{}}},
  {name:'system_volume',description:'Adjust volume: up, down, mute.',parameters:{type:'OBJECT',properties:{action:{type:'STRING'}},required:['action']}},
  {name:'game_burst',description:'Fast 18ms-paced game action burst.',parameters:{type:'OBJECT',properties:{steps:{type:'ARRAY',items:{type:'OBJECT'}}},required:['steps']}},
  {name:'bank_safe',description:'Emergency zero-trace pause.',parameters:{type:'OBJECT',properties:{}}},
  {name:'list_tool_packs',description:'List all 45 modular tool packs (1,350 real tools: 1,000 System-Level, 100 core, 100 Mac-native, 50 Excel, 30 Minecraft/Gaming, 25 Precision, 25 PowerPoint, 20 Word).',parameters:{type:'OBJECT',properties:{}}},
  {name:'run_pack_tool',description:'Run any of the 1,350 modular pack tools by name and JSON args.',parameters:{type:'OBJECT',properties:{tool:{type:'STRING'},args:{type:'OBJECT'}},required:['tool']}},
  {name:'mc_list_worlds',description:'List local Minecraft Java worlds & whether lumendesk_mc_pack is installed.',parameters:{type:'OBJECT',properties:{}}},
  {name:'mc_install_datapack',description:'Install drop-in lumendesk_mc_pack (1.20 + 1.21+) into saves/<world>/datapacks/ for instant /function lumendesk:* actions.',parameters:{type:'OBJECT',properties:{world:{type:'STRING'}},required:['world']}},
  {name:'mc_rcon_cmd',description:'Send an instant <5ms TCP command to local Minecraft RCON (127.0.0.1:25575; own singleplayer/server only).',parameters:{type:'OBJECT',properties:{command:{type:'STRING'}},required:['command']}},
  {name:'get_som_marks',description:'Read OS Set-of-Mark #1..#48 interactive elements with exact hardware pixel centers.',parameters:{type:'OBJECT',properties:{}}},
  {name:'click_mark',description:'PIXEL-EXACT click on numbered Set-of-Mark element #id (zero visual guessing!).',parameters:{type:'OBJECT',properties:{id:{type:'INTEGER'}},required:['id']}},
  {name:'smart_click',description:'Closed-loop 5-layer click: clicks mark/element/coords, checks before/after pixel changedPct, and auto-returns 3x zoom crop if uiChanged is false!',parameters:{type:'OBJECT',properties:{markId:{type:'INTEGER'},query:{type:'STRING'},nx:{type:'NUMBER'},ny:{type:'NUMBER'},gridCell:{type:'STRING'},button:{type:'STRING'},clicks:{type:'INTEGER'}}}},
  {name:'deep_think_plan',description:'Hand complex Excel formulas, dashboards, Minecraft survival/crafting/redstone, Office layout, or tricky UI targets to the paired Frontier Reasoning Brain (full-res screenshot + Set-of-Mark table!).',parameters:{type:'OBJECT',properties:{goal:{type:'STRING'}},required:['goal']}},
  {name:'run_workflow',description:'Chain unlimited sequences of any of the 1,350 real pack tools into one multi-step pipeline (supports $prev.field passing & dryRun).',parameters:{type:'OBJECT',properties:{steps:{type:'ARRAY',items:{type:'OBJECT'}},dryRun:{type:'BOOLEAN'}},required:['steps']}}
];
function b64Bytes(bytes){let s='';for(let i=0;i<bytes.length;i+=0x8000)s+=String.fromCharCode.apply(null,bytes.subarray(i,i+0x8000));return btoa(s);}
function stopStream(){
  liveReady=false;clearTimeout(videoTmr);
  if(micNode){try{micNode.disconnect();}catch(_){}micNode=null;}
  if(micCtx){try{micCtx.close();}catch(_){}micCtx=null;}
  if(micStream){micStream.getTracks().forEach(t=>t.stop());micStream=null;}
  if(ws){const o=ws;ws=null;try{o.close(1000,'stop');}catch(_){}}
  document.getElementById('streamSt').textContent='Idle';
  document.getElementById('streamSt').className='badge';
  document.getElementById('streamBtn').textContent='Start Stream';
}
function playPcm24(b64){
  if(!playCtx)playCtx=new (window.AudioContext||window.webkitAudioContext)({sampleRate:24000});
  const bin=atob(b64),u=new Uint8Array(bin.length);for(let i=0;i<bin.length;i++)u[i]=bin.charCodeAt(i);
  const dv=new DataView(u.buffer),n=u.length>>1,buf=playCtx.createBuffer(1,n,24000),ch=buf.getChannelData(0);
  for(let i=0;i<n;i++)ch[i]=dv.getInt16(i*2,true)/32768;
  const s=playCtx.createBufferSource();s.buffer=buf;s.connect(playCtx.destination);
  const t=Math.max(playCtx.currentTime+0.02,nextPlay);s.start(t);nextPlay=t+buf.duration;
}
async function startLiveMic(){
  if(!document.getElementById('liveMicChk').checked||micStream)return;
  try{
    micStream=await navigator.mediaDevices.getUserMedia({audio:{echoCancellation:true,noiseSuppression:true,autoGainControl:true,channelCount:1}});
    micCtx=new (window.AudioContext||window.webkitAudioContext)();
    const src=micCtx.createMediaStreamSource(micStream);
    const workCode="class P extends AudioWorkletProcessor{constructor(){super();this.b=[];}process(i){const c=i[0]&&i[0][0];if(c){for(let k=0;k<c.length;k++)this.b.push(c[k]);if(this.b.length>=1600){this.port.postMessage(new Float32Array(this.b.splice(0,1600)));}}return true;}}registerProcessor('ld-p',P);";
    try{
      const burl=URL.createObjectURL(new Blob([workCode],{type:'application/javascript'}));
      await micCtx.audioWorklet.addModule(burl);URL.revokeObjectURL(burl);
      micNode=new AudioWorkletNode(micCtx,'ld-p');
      micNode.port.onmessage=ev=>sendMicFloat(ev.data,micCtx.sampleRate);
    }catch(_){
      micNode=micCtx.createScriptProcessor(4096,1,1);
      micNode.onaudioprocess=ev=>sendMicFloat(ev.inputBuffer.getChannelData(0),micCtx.sampleRate);
    }
    src.connect(micNode);micNode.connect(micCtx.destination);
  }catch(e){logLive('Mic unavailable: '+e.message);}
}
function sendMicFloat(f32,sr){
  if(!liveReady||!ws||ws.readyState!==1)return;
  const ratio=sr/16000,n=Math.round(f32.length/ratio),out=new Int16Array(n);
  for(let i=0;i<n;i++){const s=Math.max(-1,Math.min(1,f32[Math.min(f32.length-1,Math.floor(i*ratio))]||0));out[i]=s<0?s*0x8000:s*0x7fff;}
  ws.send(JSON.stringify({realtimeInput:{audio:{mimeType:'audio/pcm;rate=16000',data:b64Bytes(new Uint8Array(out.buffer))}}}));
}
function pushVideo(){
  clearTimeout(videoTmr);
  if(!liveReady||!ws||ws.readyState!==1)return;
  if(latestBlob){latestBlob.arrayBuffer().then(ab=>{if(liveReady&&ws&&ws.readyState===1)ws.send(JSON.stringify({realtimeInput:{video:{mimeType:'image/jpeg',data:b64Bytes(new Uint8Array(ab))}}}));}).catch(()=>{});}
  videoTmr=setTimeout(pushVideo,Math.round(1000/Math.max(0.5,Number(document.getElementById('liveFps').value||2))));
}
async function execLiveTool(name,args){
  if(name==='list_tool_packs')return api('GET','/api/packs');
  if(name==='run_pack_tool')return api('POST','/api/packs/run',{tool:args.tool,args:args.args||{}});
  if(name==='run_workflow')return api('POST','/api/packs/workflow',{steps:args.steps||[],dryRun:!!args.dryRun});
  if(name==='mc_list_worlds')return api('GET','/api/mc/worlds');
  if(name==='mc_install_datapack')return api('POST','/api/mc/install_datapack',{world:args.world||''});
  if(name==='mc_rcon_cmd')return api('POST','/api/mc/command',{command:args.command||''});
  if(name==='get_som_marks'){const s=await api('GET','/api/som?image=1');if(s.imageBase64&&ws&&ws.readyState===1){ws.send(JSON.stringify({realtimeInput:{video:{mimeType:'image/jpeg',data:s.imageBase64}}}));delete s.imageBase64;}return s;}
  if(name==='click_mark'||name==='smart_click'){const r=await api('POST',name==='click_mark'?'/api/click_mark':'/api/smart_click',args||{});if(r.verifyImageBase64&&ws&&ws.readyState===1){ws.send(JSON.stringify({realtimeInput:{video:{mimeType:'image/jpeg',data:r.verifyImageBase64}}}));delete r.verifyImageBase64;}if(r.zoomImageBase64&&ws&&ws.readyState===1){ws.send(JSON.stringify({realtimeInput:{video:{mimeType:'image/jpeg',data:r.zoomImageBase64}}}));delete r.zoomImageBase64;}return r;}
  if(name==='deep_think_plan'){
    const keys=(document.getElementById('liveKeys').value||'').split(/[\s,;]+/).map(k=>k.trim()).filter(k=>k.length>=16);
    const pm=document.getElementById('plannerModel').value||'gemini-4-carbon';
    const [shot,som]=await Promise.all([api('GET','/api/screenshot?format=jpeg&maxWidth=1600&quality=0.82&grid=1&som=1'),api('GET','/api/som')]);
    const prompt='Goal: '+String(args.goal||'')+'\\nActive Window: '+(som.window||'')+'\\nOS Set-of-Mark #IDs: '+JSON.stringify((som.marks||[]).slice(0,48))+'\\nReturn crisp ordered steps preferring click_mark(id), exact xl_*/mc_*/word_*/ppt_* tool calls, or exact 3-decimal (nx,ny).';
    for(let i=0;i<keys.length;i++){
      const k=keys[(keyIdx+i)%keys.length];
      try{
        const r=await fetch('https://generativelanguage.googleapis.com/v1beta/models/'+encodeURIComponent(pm)+':generateContent?key='+encodeURIComponent(k),{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({contents:[{parts:[{text:prompt},{inlineData:{mimeType:'image/jpeg',data:shot.imageBase64}}]}]})});
        const j=await r.json();
        if(r.ok&&j.candidates&&j.candidates[0]){return {ok:true,model:pm,plan:j.candidates[0].content.parts.map(p=>p.text||'').join('\\n')};}
      }catch(_){}
    }
    return {ok:false,error:'Planner unavailable on current keys/model — try gemini-2.5-flash or gemini-2.5-pro.'};
  }
  if(name==='zoom_crop'){const z=await api('POST','/api/zoom_crop',args);if(z.imageBase64&&ws&&ws.readyState===1)ws.send(JSON.stringify({realtimeInput:{video:{mimeType:'image/jpeg',data:z.imageBase64}}}));return {ok:true,x:z.x,y:z.y};}
  const map={click:'/api/click',move:'/api/move',scroll:'/api/scroll',type_text:'/api/type',press_key:'/api/key',open_app:'/api/open_app',reflex:'/api/reflex',click_element:'/api/click_element',window_action:'/api/window_action',system_volume:'/api/system_volume',game_burst:'/api/game/burst',bank_safe:'/api/bank_safe'};
  if(name==='drag')return api('POST','/api/drag',{from:{nx:args.from_nx,ny:args.from_ny},to:{nx:args.to_nx,ny:args.to_ny},duration:0.35});
  if(name==='ui_tree')return api('GET','/api/ui_tree');
  if(name==='system_info')return api('GET','/api/system_info');
  if(map[name])return api('POST',map[name],args||{});
  return {ok:false,error:'Unknown tool '+name};
}
function toggleStream(){
  if(ws){stopStream();return;}
  const raw=(document.getElementById('liveKeys').value||'').trim();
  const keys=raw.split(/[\s,;]+/).map(k=>k.trim()).filter(k=>k.length>=16);
  if(!keys.length){logLive('Paste an AI Studio API key first.');return;}
  try{localStorage.setItem('ld_live_keys',raw);}catch(_){}
  const key=keys[keyIdx%keys.length];
  const mod=document.getElementById('liveModChk').checked?'TEXT':'AUDIO';
  document.getElementById('streamSt').textContent='Connecting…';
  document.getElementById('streamBtn').textContent='Stop Stream';
  ws=new WebSocket('wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key='+encodeURIComponent(key));
  const mode=document.getElementById('domainMode').value||'precision';
  const modePrompt=mode==='excel'?' EXCEL PRO: For formulas/pivots/cleaning/charts use xl_* tools or jump cells cleanly with Ctrl+G (Name Box), NEVER eyeball cells blindly; call deep_think_plan for complex sheets!':(mode==='minecraft'?' MINECRAFT PRO (Fair-Play): Prefer mc_list_worlds + mc_install_datapack + mc_rcon_cmd (<5ms!) over slow clicking. Guide facts: HUD F1/F3/F3+H; Armor 10=80%; Hunger 18+ regens, <6 no sprint, milk cures poison; Durability Gold 33, Wood 60, Stone 132, Iron 251, Diamond 1562; Creeper 1.5s fuse/3-block reset; Spiders climb flat walls (add overhang); modern 1.18-1.21 ores Coal Y=95, Iron Y=16, Gold Y=-16, Diamond Y=-59, Debris Y=15 (note: PDF was v1.8). Controls: WASD, Space jump/fly, Shift crouch/edges, E inv, Q drop, T chat, / cmd, F5 cam, 1-9 hotbar, LMB mine/hit, RMB use/place (Mac 2-finger, Win bottom-right). Call game_release_all before menus!':(mode==='office'?' OFFICE PRO: Use word_* / ppt_* tools for structured docs/decks, verify contrast & word density!':''));
  ws.onopen=()=>ws.send(JSON.stringify({setup:{model:document.getElementById('liveModel').value,generationConfig:{responseModalities:[mod]},systemInstruction:{parts:[{text:'You are LumenDesk 7.1.0 Dual-Brain Studio (1,350 tools across 45 packs + Direct Minecraft Datapack/RCON + run_workflow). 5-LAYER PRECISION PROTOCOL: (1) Call get_som_marks + click_mark(id) for exact OS pixel centers! (2) Otherwise smart_click(query or nx,ny) which checks pixel changedPct and auto-returns a 3x zoom crop on miss! (3) For tricky Excel/Minecraft/UI problems call deep_think_plan(goal) FIRST! Never touch banking/UPI windows.'+modePrompt}]},tools:[{functionDeclarations:LIVE_TOOLS}]}}));
  ws.onmessage=async ev=>{
    const txt=typeof ev.data==='string'?ev.data:(ev.data instanceof Blob?await ev.data.text():'');
    let m;try{m=JSON.parse(txt);}catch(_){return;}
    if(m.setupComplete){liveReady=true;failovers=0;document.getElementById('streamSt').textContent='LIVE';document.getElementById('streamBtn').textContent='Stop Stream';logLive('Connected ('+LIVE_TOOLS.length+' schemas + 1,350 pack tools + MC Bridge!).');pushVideo();if(mod==='AUDIO')startLiveMic();return;}
    if(m.toolCall&&m.toolCall.functionCalls){
      const res=[];
      for(const fc of m.toolCall.functionCalls){
        try{const r=await execLiveTool(fc.name,fc.args||{});logLive('⚡ '+fc.name+' OK');res.push({id:fc.id,name:fc.name,response:{result:r}});}
        catch(e){logLive('✗ '+fc.name+': '+e.message);res.push({id:fc.id,name:fc.name,response:{error:String(e.message)}});}
      }
      if(ws&&ws.readyState===1)ws.send(JSON.stringify({toolResponse:{functionResponses:res}}));
    }
    const sc=m.serverContent;if(!sc)return;
    for(const p of (sc.modelTurn&&sc.modelTurn.parts)||[]){
      if(p.text)logLive('AI: '+p.text);
      if(p.inlineData&&p.inlineData.data&&String(p.inlineData.mimeType||'').startsWith('audio/pcm'))playPcm24(p.inlineData.data);
    }
  };
  ws.onclose=ev=>{
    const was=liveReady;stopStream();
    if(!was&&keys.length>1&&failovers<keys.length){failovers++;keyIdx=(keyIdx+1)%keys.length;logLive('Switching to backup key '+(keyIdx%keys.length+1)+'…');setTimeout(toggleStream,600);}
    else if(ev.code!==1000){logLive('Stream closed ('+ev.code+(ev.reason?': '+ev.reason:'')+')');}
  };
}
function sendLiveText(){const el=document.getElementById('liveTxt');const t=el.value.trim();if(!t||!liveReady||!ws)return;el.value='';logLive('You: '+t);ws.send(JSON.stringify({realtimeInput:{text:t}}));}
pumpPreview();loadPacks();refreshLog();
</script></body></html>""".replace("__TOKEN__", tq).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(html)))
            self.end_headers()
            self.wfile.write(html)
            return

        if path == "/api/genres":
            self._send_json({"ok": True, "genres": [
                {"id": "sandbox_survival", "title": "Sandbox & Survival"},
                {"id": "match3_puzzle", "title": "Match-3 & Puzzle"},
                {"id": "turn_based_board", "title": "Turn-Based & Strategy"},
                {"id": "obby_platformer", "title": "Obby & Platformer"},
                {"id": "tycoon_idle", "title": "Tycoon, Sim & Idle"},
                {"id": "action_arpg_sp", "title": "Single-Player Action"},
                {"id": "racing_coach", "title": "Racing Coach"},
                {"id": "rhythm_coach", "title": "Rhythm Coach"},
            ]})
            return

        if path == "/api/motion_strip":
            try:
                frames = []
                for _ in range(4):
                    d, _ = capture_frame("jpeg", 960, 0.72, None, grid=False)
                    if Image is not None:
                        frames.append(Image.open(io.BytesIO(d)).convert("RGB"))
                    time.sleep(0.08)
                if not frames:
                    raise RuntimeError("Pillow required for motion strip")
                cw, ch = 480, max(220, int(frames[0].height / max(1, frames[0].width) * 480))
                out = Image.new("RGB", (cw * 2, ch * 2), (12, 16, 24))
                for i, im in enumerate(frames[:4]):
                    im = im.resize((cw, ch))
                    out.paste(im, ((i % 2) * cw, (i // 2) * ch))
                buf = io.BytesIO()
                out.save(buf, format="JPEG", quality=78)
                self._send_json({"ok": True, "format": "jpeg", "imageBase64": base64.b64encode(buf.getvalue()).decode("ascii")})
            except Exception as e:
                self._send_json({"ok": False, "error": str(e)}, 500)
            return

        if path == "/api/update_check":
            try:
                url = f"https://jawedmudassir11-bit.github.io/aurapilot/desktop-version.json?t={int(time.time())}"
                req = urllib.request.Request(url, headers={"Cache-Control": "no-cache", "Pragma": "no-cache"})
                with urllib.request.urlopen(req, timeout=10) as r:
                    info = json.loads(r.read().decode("utf-8"))
                rem_code = int(info.get("winVersionCode") or info.get("versionCode") or 0)
                rem_name = str(info.get("winVersionName") or info.get("versionName") or "")
                dl_url = str(info.get("winPortableUrl") or info.get("winExeUrl") or "")
                self._send_json({"ok": True, "current": "7.1.0", "updateAvailable": rem_code > 710 and dl_url.startswith("https://"), "latest": rem_name, "winExeUrl": info.get("winExeUrl"), "winPortableUrl": info.get("winPortableUrl"), "notes": info.get("notes")})
            except Exception as e:
                self._send_json({"ok": False, "error": str(e)}, 502)
            return

        if path == "/api/privacy":
            t = active_window_title()
            self._send_json({"ok": True, "enabled": STATE.privacy_enabled, "blockedNow": STATE.is_frontmost_sensitive(t), "window": t}); return
        if path == "/api/scopes":
            self._send_json({"ok": True, "scope": STATE.permission_scope, "voiceStyle": STATE.voice_style, "safetyGate": STATE.safety_gate_enabled}); return
        if path == "/api/cost":
            self._send_json({"ok": True, "calls": STATE.cost_calls, "estUsd": f"{STATE.est_usd:.5f}", "scope": STATE.permission_scope}); return
        if path == "/api/audit":
            self._send_json({"ok": True, "entries": STATE.audit_log}); return
        if path == "/api/timeline":
            self._send_json({"ok": True, "steps": STATE.timeline}); return
        if path == "/api/tasks":
            self._send_json({"ok": True, "tasks": STATE.task_queue}); return
        if path == "/api/pair_info":
            fp = hashlib.sha256(TOKEN.encode("utf-8")).hexdigest()[:12]
            self._send_json({"ok": True, "scheme": f"lumendesk://pair?port={PORT}&host=127.0.0.1&fp={fp}", "port": PORT, "tokenFingerprint": fp}); return
        if path == "/api/ollama":
            try:
                with urllib.request.urlopen("http://127.0.0.1:11434/api/tags", timeout=3) as r:
                    d = json.loads(r.read().decode("utf-8"))
                self._send_json({"ok": True, "models": [m.get("name") for m in d.get("models", [])]})
            except Exception as e:
                self._send_json({"ok": False, "error": f"Ollama not running: {e}"}); return
            return

        if path in ("/frame.jpg", "/frame.png"):
            fmt = "png" if path.endswith(".png") else "jpeg"
            mw = int((qs.get("maxWidth") or ["1280"])[0])
            q = float((qs.get("quality") or ["0.70"])[0])
            did = int(qs["displayId"][0]) if qs.get("displayId") and qs["displayId"][0].isdigit() else None
            grid = (qs.get("grid") or ["0"])[0] in ("1", "true")
            is_silent = (qs.get("silent") or ["0"])[0] == "1"
            if not is_silent:
                STATE.touch_capture("Live Viewport Active")
            try:
                data, meta = capture_frame(fmt, mw, q, did, grid=grid, silent=is_silent)
                b = meta["bounds"]
                self.send_response(200)
                self.send_header("Content-Type", "image/png" if fmt == "png" else "image/jpeg")
                self.send_header("Content-Length", str(len(data)))
                self.send_header("Cache-Control", "no-store")
                self.send_header("X-LumenDesk-Display-Id", str(meta["displayID"]))
                self.send_header("X-LumenDesk-Bounds", f"{b['x']},{b['y']},{b['width']},{b['height']}")
                self.send_header("X-LumenDesk-Width", str(meta["imageWidth"]))
                self.send_header("X-LumenDesk-Height", str(meta["imageHeight"]))
                self.send_header("X-LumenDesk-Diff", str(meta["frameDiffPct"]))
                self.send_header("X-LumenDesk-Source", "mss" if mss is not None else "grab")
                self._add_cors()
                self.end_headers()
                self.wfile.write(data)
            except Exception as e:
                self._send_json({"ok": False, "error": str(e)}, 500)
            return

        if path == "/api/screenshot":
            fmt = (qs.get("format") or ["jpeg"])[0]
            mw = int((qs.get("maxWidth") or ["1280"])[0])
            q = float((qs.get("quality") or ["0.70"])[0])
            did = int(qs["displayId"][0]) if qs.get("displayId") and qs["displayId"][0].isdigit() else None
            grid = (qs.get("grid") or ["0"])[0] in ("1", "true")
            som = (qs.get("som") or ["0"])[0] in ("1", "true")
            if (qs.get("silent") or ["0"])[0] != "1":
                STATE.touch_capture("AI Viewing Screen")
            try:
                data, meta = capture_frame(fmt, mw, q, did, grid=grid, som=som)
                cx, cy = get_cursor()
                self._send_json({
                    "ok": True,
                    "format": fmt,
                    "imageBase64": base64.b64encode(data).decode("ascii"),
                    **meta,
                    "cursor": {"x": cx, "y": cy},
                })
            except Exception as e:
                self._send_json({"ok": False, "error": str(e)}, 500)
            return

        if path == "/api/diagnostics":
            dlist = list_displays()
            pinfo = tool_packs.catalog_summary() if tool_packs is not None else {"packCount": 0, "toolCount": 0}
            self._send_json({
                "ok": True,
                "name": "LumenDesk",
                "version": "7.1.0",
                "platform": "windows",
                "port": PORT,
                "displayCount": len(dlist),
                "displays": dlist,
                "captureBackend": "mss" if mss is not None else ("pillow_grab" if ImageGrab is not None else "unavailable"),
                "gridMode": "20x20",
                "zoomCropSize": 560,
                "localPreviewFps": 60,
                "aiStreamFpsNote": "Gemini Live cloud WebSocket accepts ~1-2 FPS; local viewport runs up to 60 FPS.",
                "packCount": pinfo.get("packCount", 0),
                "packToolCount": pinfo.get("toolCount", 0),
                "workflowEngine": True,
                "mcBridge": mc_rcon is not None,
                "corsPnaEnabled": True,
                "bankingLock": True,
                "tokenLength": len(TOKEN),
                "heldKeysCount": len(STATE.held_keys),
                "macroCount": len(_load_macros()),
                "uptimeSec": round(time.time() - STARTED_AT, 1),
            }); return
        if path == "/api/packs":
            if tool_packs is None:
                self._send_json({"ok": False, "error": "tool_packs module unavailable"}, 500); return
            self._send_json(tool_packs.catalog_summary()); return
        if path == "/api/mc/status":
            if mc_rcon is None:
                self._send_json({"ok": False, "error": "mc_rcon module unavailable"}, 500); return
            self._send_json(mc_rcon.rcon_status()); return
        if path == "/api/mc/worlds":
            if mc_rcon is None:
                self._send_json({"ok": False, "error": "mc_rcon module unavailable"}, 500); return
            ws = mc_rcon.list_worlds()
            self._send_json({"ok": True, "count": len(ws), "worlds": ws}); return
        if path == "/chess.js":
            candidates = [
                pathlib.Path(getattr(sys, "_MEIPASS", _WIN_DIR)) / "chess.js",
                pathlib.Path(_WIN_DIR) / "chess.js",
                pathlib.Path(_WIN_DIR).parent / "chrome-extension" / "chess.js",
            ]
            cpath = next((p for p in candidates if p.is_file()), None)
            if cpath is None:
                self._send_json({"ok": False, "error": "chess.js missing"}, 404); return
            js_data = cpath.read_bytes()
            self.send_response(200)
            self.send_header("Content-Type", "application/javascript; charset=utf-8")
            self.send_header("Content-Length", str(len(js_data)))
            self.end_headers()
            self.wfile.write(js_data)
            return

        if path == "/api/som":
            fg, blk, marks = collect_som_marks()
            if blk:
                self._send_json({"ok": False, "blockedBy": "BANKING_LOCK", "error": "Blocked on banking/UPI window."}, 403); return
            out: Dict[str, Any] = {"ok": True, "window": fg, "count": len(marks), "marks": marks}
            if (qs.get("image") or ["0"])[0] in ("1", "true"):
                try:
                    data, _ = capture_frame("jpeg", 1280, 0.78, None, grid=True, som=True, silent=True)
                    out["imageBase64"] = base64.b64encode(data).decode("ascii")
                    out["format"] = "jpeg"
                except Exception:
                    pass
            self._send_json(out); return
        if path == "/api/system_info":
            import platform, shutil
            home = pathlib.Path.home()
            du = shutil.disk_usage(str(home))
            ram_mb = 0
            if IS_WIN:
                class MEMORYSTATUSEX(ctypes.Structure):
                    _fields_ = [("dwLength", wt.DWORD), ("dwMemoryLoad", wt.DWORD), ("ullTotalPhys", ctypes.c_uint64), ("ullAvailPhys", ctypes.c_uint64), ("ullTotalPageFile", ctypes.c_uint64), ("ullAvailPageFile", ctypes.c_uint64), ("ullTotalVirtual", ctypes.c_uint64), ("ullAvailVirtual", ctypes.c_uint64), ("ullAvailExtendedVirtual", ctypes.c_uint64)]
                ms = MEMORYSTATUSEX(); ms.dwLength = ctypes.sizeof(MEMORYSTATUSEX)
                try:
                    ctypes.windll.kernel32.GlobalMemoryStatusEx(ctypes.byref(ms))
                    ram_mb = int(ms.ullAvailPhys // (1024 * 1024))
                except Exception:
                    pass
            self._send_json({"ok": True, "os": platform.platform(), "python": platform.python_version(), "diskFreeGb": round(du.free / (1024**3), 1), "ramAvailMb": ram_mb, "uptimeSec": round(time.time() - STARTED_AT, 1), "frontWindow": active_window_title()}); return
        if path == "/api/ui_tree":
            fg_title = active_window_title()
            if STATE.is_banking_title(fg_title):
                self._send_json({"ok": False, "blockedBy": "BANKING_LOCK", "error": "Blocked on banking/UPI window."}, 403); return
            items: List[Dict[str, Any]] = []
            if IS_WIN:
                try:
                    u32 = ctypes.windll.user32
                    hwnd = u32.GetForegroundWindow()
                    displays = list_displays(); mw = max(1, displays[0]["width"]); mh = max(1, displays[0]["height"])
                    EnumProc = ctypes.WINFUNCTYPE(ctypes.c_bool, wt.HWND, wt.LPARAM)
                    def _cb(ch, _):
                        if len(items) >= 60: return False
                        if not u32.IsWindowVisible(ch): return True
                        ln = u32.GetWindowTextLengthW(ch)
                        buf_t = ctypes.create_unicode_buffer(max(2, ln + 1))
                        if ln > 0: u32.GetWindowTextW(ch, buf_t, ln + 1)
                        cls_b = ctypes.create_unicode_buffer(64)
                        u32.GetClassNameW(ch, cls_b, 64)
                        rc = wt.RECT(); u32.GetWindowRect(ch, ctypes.byref(rc))
                        rw, rh = rc.right - rc.left, rc.bottom - rc.top
                        if rw >= 12 and rh >= 12:
                            cx, cy = (rc.left + rc.right) / 2.0, (rc.top + rc.bottom) / 2.0
                            items.append({"id": len(items) + 1, "label": buf_t.value.strip()[:48], "class": cls_b.value, "nx": round(cx / mw, 3), "ny": round(cy / mh, 3), "w": rw, "h": rh})
                        return True
                    u32.EnumChildWindows(hwnd, EnumProc(_cb), 0)
                except Exception:
                    pass
            self._send_json({"ok": True, "window": fg_title, "count": len(items), "elements": items}); return
        if path == "/api/macros":
            items = _load_macros()
            self._send_json({"ok": True, "count": len(items), "macros": items}); return
        if path == "/api/status":
            cx, cy = get_cursor()
            self._send_json({
                "ok": True,
                "name": "LumenDesk",
                "version": "7.1.0",
                "platform": "windows",
                "port": PORT,
                "mode": STATE.mode,
                "statusText": STATE.status_text,
                "paused": STATE.paused,
                "glowActive": STATE.glow_visible(),
                "manualGlow": STATE.manual_glow,
                "heldKeys": sorted(STATE.held_keys),
                "frameDiffPct": STATE.last_diff_pct,
                "displays": list_displays(),
                "cursor": {"x": cx, "y": cy},
                "frontmostApp": {"name": active_window_title(), "bundleId": ""},
                "permissions": {"accessibility": True, "screenRecording": Image is not None, "microphone": True, "speech": True},
                "recentActions": STATE.recent_actions[-20:],
                "killSwitch": "Ctrl + Alt + Shift + Esc",
            })
            return

        if path == "/api/active_app":
            self._send_json({"ok": True, "name": active_window_title(), "bundleId": ""})
            return
        if path == "/api/apps":
            self._send_json({"ok": True, "apps": [{"name": active_window_title()}]})
            return
        if path == "/api/windows":
            self._send_json({"ok": True, "windows": [{"ownerName": active_window_title(), "title": active_window_title()}]})
            return
        if path == "/api/clipboard":
            self._send_json({"ok": True, "text": read_clipboard()})
            return

        self._send_json({"ok": False, "error": f"Not found: GET {path}"}, 404)

    def do_POST(self) -> None:
        parsed = urllib.parse.urlparse(self.path)
        path = parsed.path
        qs = urllib.parse.parse_qs(parsed.query)
        if not self._auth_ok(qs):
            self._send_json({"ok": False, "error": "Unauthorized"}, 401)
            return
        length = int(self.headers.get("Content-Length") or "0")
        raw = self.rfile.read(length) if length > 0 else b"{}"
        try:
            body = json.loads(raw.decode("utf-8") or "{}")
        except Exception:
            self._send_json({"ok": False, "error": "Invalid JSON body"}, 400)
            return

        try:
            if path == "/api/pause":
                STATE.paused = True
                STATE.log("pause", "Paused", "paused")
                self._send_json({"ok": True, "paused": True}); return
            if path == "/api/resume":
                STATE.paused = False
                STATE.log("resume", "Ready", "idle")
                self._send_json({"ok": True, "paused": False}); return
            if path == "/api/glow":
                if "on" in body:
                    STATE.manual_glow = bool(body["on"])
                self._send_json({"ok": True, "glowActive": STATE.glow_visible(), "manualGlow": STATE.manual_glow}); return
            if path == "/api/session":
                STATE.session_active = bool(body.get("active", True))
                dur = body.get("durationSeconds")
                STATE.session_until = time.time() + float(dur) if dur else 0.0
                self._send_json({"ok": True, "sessionActive": STATE.session_active}); return
            if path == "/api/clipboard":
                write_clipboard(str(body.get("text", "")))
                self._send_json({"ok": True}); return
            if path == "/api/zoom_crop":
                did = int(body["displayId"]) if body.get("displayId") else None
                STATE.touch_capture("Zoom-Verifying Target")
                _, info = capture_zoom_crop(float(body["nx"]), float(body["ny"]), did, float(body.get("cropFraction", 0.22)))
                self._send_json(info); return

            if STATE.paused:
                self._send_json({"ok": False, "error": "LumenDesk is paused. Resume first."}, 400); return

            if STATE.permission_scope == "read_only" and path in ("/api/click", "/api/type", "/api/key", "/api/drag", "/api/open_app"):
                STATE.record_audit(path, False, "Blocked by read_only scope")
                self._send_json({"ok": False, "error": "Blocked by read_only permission scope"}, 403); return
            if not body.get("confirmed"):
                risk = STATE.check_risk(path, body)
                if risk:
                    STATE.record_audit(path, False, risk)
                    self._send_json({"ok": False, "needsConfirmation": True, "warning": risk}, 409); return
            STATE.record_audit(path, True, str(body)[:80])
            if path == "/api/scopes":
                if "scope" in body: STATE.permission_scope = str(body["scope"])
                if "voiceStyle" in body: STATE.voice_style = str(body["voiceStyle"])
                if "safetyGate" in body: STATE.safety_gate_enabled = bool(body["safetyGate"])
                if "privacyEnabled" in body: STATE.privacy_enabled = bool(body["privacyEnabled"])
                self._send_json({"ok": True, "scope": STATE.permission_scope, "voiceStyle": STATE.voice_style, "safetyGate": STATE.safety_gate_enabled, "privacyEnabled": STATE.privacy_enabled}); return
            if path == "/api/tasks":
                task = {"id": len(STATE.task_queue) + 1, "device": str(body.get("device", "windows")), "goal": str(body.get("goal", "")), "status": "queued"}
                STATE.task_queue.append(task)
                self._send_json({"ok": True, "task": task}); return
            if path == "/api/update_install":
                url = f"https://jawedmudassir11-bit.github.io/aurapilot/desktop-version.json?t={int(time.time())}"
                req = urllib.request.Request(url, headers={"Cache-Control": "no-cache"})
                with urllib.request.urlopen(req, timeout=10) as r:
                    info = json.loads(r.read().decode("utf-8"))
                dl_url = str(info.get("winPortableUrl") or info.get("winExeUrl") or "")
                if not dl_url.startswith("https://"):
                    raise ValueError("No valid Windows update URL found in desktop-version.json")
                dl_dir = pathlib.Path.home() / "Downloads"
                dl_dir.mkdir(parents=True, exist_ok=True)
                fname = dl_url.split("/")[-1].split("?")[0] or "LumenDesk-Windows-Update.zip"
                dest = dl_dir / fname
                part = dl_dir / (fname + ".part")
                if part.exists():
                    part.unlink()
                dl_req = urllib.request.Request(dl_url, headers={"Cache-Control": "no-cache"})
                with urllib.request.urlopen(dl_req, timeout=120) as r, open(part, "wb") as f:
                    while True:
                        chunk = r.read(65536)
                        if not chunk:
                            break
                        f.write(chunk)
                if part.stat().st_size < 500_000:
                    part.unlink(missing_ok=True)
                    raise RuntimeError("Downloaded update file is incomplete/too small")
                part.replace(dest)
                if IS_WIN:
                    subprocess.Popen(["explorer", "/select,", str(dest)])
                self._send_json({"ok": True, "path": str(dest), "size": dest.stat().st_size}); return
            if path == "/api/relay":
                target = str(body.get("targetUrl", "")).rstrip("/")
                subpath = str(body.get("path", "/api/action"))
                if not target.startswith("http"):
                    raise ValueError("Provide valid targetUrl")
                hdrs = {"Content-Type": "application/json"}
                tok = str(body.get("token", "")).strip()
                if tok:
                    hdrs["Authorization"] = f"Bearer {tok}"
                req = urllib.request.Request(f"{target}{subpath}", data=json.dumps(body.get("payload") or {}).encode("utf-8"), headers=hdrs)
                with urllib.request.urlopen(req, timeout=8) as r:
                    self._send_json({"ok": 200 <= r.status < 300, "statusCode": r.status, "response": r.read().decode("utf-8", errors="ignore")[:400]}); return
            if path == "/api/move":
                tx, ty, did = resolve_point(body)
                smooth_move(tx, ty, float(body.get("duration", 0.20)))
                STATE.log("move", f"Move -> ({tx}, {ty})", "moving")
                self._send_json({"ok": True, "x": tx, "y": ty, "displayID": did}); return
            if path == "/api/click_mark" or path == "/api/smart_click":
                fg = active_window_title()
                if STATE.is_banking_title(fg):
                    self._send_json({"ok": False, "blockedBy": "BANKING_LOCK", "error": "Blocked on banking/UPI window."}, 403); return
                tx = ty = None; did = 1; chosen = None; resolved_by = "coords"
                mid = int(body.get("id") or body.get("markId") or -1)
                q = str(body.get("query", "")).strip().lower()
                if mid > 0:
                    if not STATE.last_marks: collect_som_marks()
                    chosen = next((m for m in STATE.last_marks if m["id"] == mid), None)
                    if chosen: tx, ty, resolved_by = chosen["x"], chosen["y"], "som_mark"
                elif q:
                    _, _, ms = collect_som_marks()
                    chosen = next((m for m in ms if m["label"].lower() == q), None) or next((m for m in ms if q in m["label"].lower()), None)
                    if chosen: tx, ty, resolved_by = chosen["x"], chosen["y"], "win32_query"
                if tx is None and path == "/api/smart_click" and any(k in body for k in ("x", "nx", "imgX", "gridX", "gridCell")):
                    tx, ty, did = resolve_point(body); resolved_by = "coords"
                if tx is None:
                    self._send_json({"ok": False, "error": "Mark/element not found. Call GET /api/som first."}, 404); return
                before_thumb = STATE.last_thumb
                btn = str(body.get("button", "left")); clicks = max(1, min(3, int(body.get("clicks", 1))))
                smooth_move(tx, ty, float(body.get("moveDuration", 0.14)))
                time.sleep(0.025); set_cursor_abs(tx, ty); time.sleep(0.012)
                for i in range(clicks):
                    mouse_button_event(btn, True); time.sleep(0.030); mouse_button_event(btn, False)
                    if i + 1 < clicks: time.sleep(0.055)
                time.sleep(0.16)
                displays = list_displays(); mon = next((d for d in displays if int(d["id"]) == int(did)), displays[0])
                nx = round(max(0.0, min(1.0, (tx - mon["x"]) / max(1, mon["width"]))), 4)
                ny = round(max(0.0, min(1.0, (ty - mon["y"]) / max(1, mon["height"]))), 4)
                resp_sc: Dict[str, Any] = {"ok": True, "resolvedBy": resolved_by, "x": tx, "y": ty, "nx": nx, "ny": ny, "button": btn, "clicks": clicks}
                if chosen: resp_sc.update({"id": chosen["id"], "label": chosen["label"]})
                changed_pct = 0.0
                if Image is not None:
                    try:
                        vbytes, _ = capture_frame("jpeg", 1120, 0.72, int(did), grid=True, marker=(nx, ny))
                        after_thumb = STATE.last_thumb
                        if before_thumb and after_thumb and len(before_thumb) == len(after_thumb):
                            changed_pct = round(sum(abs(a - b) for a, b in zip(before_thumb, after_thumb)) / (len(before_thumb) * 255) * 100.0, 2)
                        resp_sc["verifyImageBase64"] = base64.b64encode(vbytes).decode("ascii")
                    except Exception:
                        pass
                ui_changed = changed_pct >= 0.8
                resp_sc.update({"changedPct": changed_pct, "uiChanged": ui_changed, "needsRetry": not ui_changed})
                if not ui_changed and Image is not None:
                    try:
                        _, zinfo = capture_zoom_crop(nx, ny, int(did), 0.20)
                        if zinfo.get("imageBase64"): resp_sc["zoomImageBase64"] = zinfo["imageBase64"]
                    except Exception:
                        pass
                self._send_json(resp_sc); return
            if path == "/api/click":
                if any(k in body for k in ("x", "nx", "imgX", "gridX", "gridCell")):
                    tx, ty, did = resolve_point(body)
                    smooth_move(tx, ty, float(body.get("moveDuration", 0.16)))
                    time.sleep(0.028)
                    set_cursor_abs(tx, ty)
                    time.sleep(0.012)
                else:
                    tx, ty = get_cursor()
                    did = 1
                btn = str(body.get("button", "left"))
                clicks = max(1, min(3, int(body.get("clicks", 1))))
                for i in range(clicks):
                    mouse_button_event(btn, True); time.sleep(0.032); mouse_button_event(btn, False)
                    if i + 1 < clicks:
                        time.sleep(0.055)
                STATE.log("click", f"Click ({btn}) at ({tx}, {ty})", "clicking")
                resp = {"ok": True, "x": tx, "y": ty, "displayID": did, "button": btn, "clicks": clicks}
                if body.get("verify") or (qs.get("verify") or ["0"])[0] == "1":
                    time.sleep(0.115)
                    displays = list_displays()
                    mon = next((d for d in displays if int(d["id"]) == int(did)), displays[0])
                    nx = max(0.0, min(1.0, (tx - mon["x"]) / max(1, mon["width"])))
                    ny = max(0.0, min(1.0, (ty - mon["y"]) / max(1, mon["height"])))
                    STATE.touch_capture("Verifying Click")
                    vbytes, vmeta = capture_frame("jpeg", 960, 0.68, int(did), grid=True, marker=(nx, ny))
                    resp.update({
                        "verifyImageBase64": base64.b64encode(vbytes).decode("ascii"),
                        "verifyWidth": vmeta["imageWidth"],
                        "verifyHeight": vmeta["imageHeight"],
                        "verifyDisplayID": vmeta["displayID"],
                        "verifyNx": nx,
                        "verifyNy": ny,
                    })
                self._send_json(resp); return
            if path == "/api/drag":
                sx, sy, _ = resolve_point(body["from"])
                ex, ey, _ = resolve_point(body["to"])
                smooth_move(sx, sy, 0.15)
                mouse_button_event("left", True); time.sleep(0.03)
                smooth_move(ex, ey, float(body.get("duration", 0.4)))
                mouse_button_event("left", False)
                STATE.log("drag", f"Drag -> ({ex}, {ey})", "clicking")
                self._send_json({"ok": True}); return
            if path == "/api/scroll":
                mouse_scroll(int(body.get("dx", 0)), int(body.get("dy", -240)), int(body.get("steps", 3)))
                STATE.log("scroll", "Scrolled", "moving")
                self._send_json({"ok": True}); return
            if path == "/api/type":
                txt = str(body.get("text", ""))
                delay = max(0.0, float(body.get("delayMs", 14)) / 1000.0)
                for ch in txt:
                    if ch == "\n":
                        press_key_combo("return", [])
                    else:
                        send_unicode_char(ch)
                    if delay:
                        time.sleep(delay)
                STATE.log("type", f"Typed {len(txt)} chars", "typing")
                self._send_json({"ok": True, "length": len(txt)}); return
            if path == "/api/key":
                press_key_combo(str(body["key"]), list(body.get("modifiers") or []), int(body.get("repeat", 1)))
                STATE.log("key", f"Key {body['key']}", "typing")
                self._send_json({"ok": True}); return
            if path == "/api/studio":
                if IS_WIN:
                    _open_studio_window(f"http://127.0.0.1:{PORT}/studio?token={urllib.parse.quote(TOKEN)}")
                self._send_json({"ok": True, "url": f"http://127.0.0.1:{PORT}/studio"}); return
            if path == "/api/config":
                if "manualGlow" in body:
                    STATE.manual_glow = bool(body["manualGlow"])
                if body.get("openStudio") and IS_WIN:
                    _open_studio_window(f"http://127.0.0.1:{PORT}/studio?token={urllib.parse.quote(TOKEN)}")
                self._send_json({"ok": True, "port": PORT, "platform": "windows"}); return
            if path == "/api/app_action":
                act = str(body.get("action", "")).lower()
                tgt = str(body.get("target", "")).strip()
                if act == "open_url" and tgt.startswith(("http://", "https://")):
                    webbrowser.open(tgt)
                elif act in ("launch", "focus") and IS_WIN and tgt:
                    try:
                        os.startfile(tgt)  # type: ignore[attr-defined]
                    except Exception:
                        if not any(ch in tgt for ch in '&|;<>^"`'):
                            subprocess.Popen(["cmd", "/c", "start", "", tgt], shell=False)
                self._send_json({"ok": True, "action": act, "target": tgt}); return
            if path == "/api/game/key_down":
                k = str(body["key"]).lower()
                vk = VK_MAP.get(k)
                if vk is None: raise ValueError("Unknown key")
                send_vk(vk, False); STATE.held_keys.add(k)
                self._send_json({"ok": True, "heldKeys": sorted(STATE.held_keys)}); return
            if path == "/api/game/key_up":
                k = str(body["key"]).lower()
                vk = VK_MAP.get(k)
                if vk is None: raise ValueError("Unknown key")
                send_vk(vk, True); STATE.held_keys.discard(k)
                self._send_json({"ok": True, "heldKeys": sorted(STATE.held_keys)}); return
            if path == "/api/game/combo":
                keys = [str(x).lower() for x in (body.get("keys") or [])]
                vks = [VK_MAP[k] for k in keys if k in VK_MAP]
                for vk in vks: send_vk(vk, False)
                time.sleep(float(body.get("durationMs", 300)) / 1000.0)
                for vk in reversed(vks): send_vk(vk, True)
                self._send_json({"ok": True, "keys": keys}); return
            if path == "/api/voice/listen":
                self._send_json({"ok": True, "note": "Voice mic supported in Chrome Bridge Live Stream."}); return
            if path == "/api/voice/speak":
                self._send_json({"ok": True, "text": str(body.get("text", ""))}); return
            if path == "/api/voice/latest":
                self._send_json({"ok": True, "text": ""}); return
            if path == "/api/open_app":
                name = str(body.get("name", "")).strip()
                if IS_WIN and name:
                    try:
                        os.startfile(name)  # type: ignore[attr-defined]
                    except Exception:
                        if not any(ch in name for ch in '&|;<>^"`'):
                            subprocess.Popen(["cmd", "/c", "start", "", name], shell=False)
                STATE.log("open_app", f"Opening {name}", "active")
                self._send_json({"ok": True, "name": name}); return
            if path == "/api/reflex":
                self._send_json(run_reflex(str(body.get("command", "")))); return
            if path == "/api/game/key_hold":
                vk = VK_MAP.get(str(body["key"]).lower())
                if vk is None:
                    raise ValueError("Unknown key")
                send_vk(vk, False); time.sleep(float(body.get("durationMs", 300)) / 1000.0); send_vk(vk, True)
                self._send_json({"ok": True}); return
            if path == "/api/game/mouse_rel":
                dx, dy = float(body.get("dx", 0)), float(body.get("dy", 0))
                steps = max(1, int(body.get("steps", 6)))
                dur = float(body.get("durationMs", 80)) / 1000.0
                for _ in range(steps):
                    mouse_move_rel(dx / steps, dy / steps); time.sleep(dur / steps)
                self._send_json({"ok": True}); return
            if path == "/api/game/rapid_click":
                cnt = max(1, min(30, int(body.get("count", 5))))
                iv = float(body.get("intervalMs", 55)) / 1000.0
                for _ in range(cnt):
                    mouse_button_event(str(body.get("button", "left")), True); time.sleep(0.02)
                    mouse_button_event(str(body.get("button", "left")), False); time.sleep(iv)
                self._send_json({"ok": True}); return
            if path == "/api/bank_safe":
                for k in list(STATE.held_keys):
                    vk = VK_MAP.get(k)
                    if vk: send_vk(vk, True)
                STATE.held_keys.clear()
                STATE.paused = True
                STATE.manual_glow = False
                STATE.session_active = False
                STATE.last_thumb = None
                STATE.timeline.clear()
                STATE.record_audit("BANK_LOCK", True, "Zero-trace Bank Safe pause")
                self._send_json({"ok": True, "paused": True, "bankingLock": True, "note": "Control paused, keys released, overlay off, RAM thumbnail & timeline cleared."}); return
            if path == "/api/window_action":
                act = str(body.get("action", "")).lower()
                if STATE.is_banking_title(active_window_title()):
                    self._send_json({"ok": False, "blockedBy": "BANKING_LOCK", "error": "Blocked on banking/UPI window."}, 403); return
                if IS_WIN:
                    u32 = ctypes.windll.user32
                    hwnd = u32.GetForegroundWindow()
                    if act == "minimize": u32.ShowWindow(hwnd, 6)
                    elif act == "maximize": u32.ShowWindow(hwnd, 3)
                    elif act == "restore": u32.ShowWindow(hwnd, 9)
                    elif act in ("snap_left", "snap_right"):
                        sw, sh = u32.GetSystemMetrics(0), u32.GetSystemMetrics(1)
                        x0 = 0 if act == "snap_left" else sw // 2
                        u32.ShowWindow(hwnd, 9)
                        u32.MoveWindow(hwnd, x0, 0, sw // 2, max(200, sh - 44), True)
                    elif act == "move_resize":
                        u32.ShowWindow(hwnd, 9)
                        u32.MoveWindow(hwnd, int(body.get("x", 80)), int(body.get("y", 80)), int(body.get("width", 1100)), int(body.get("height", 740)), True)
                    elif act == "close": u32.PostMessageW(hwnd, 0x0010, 0, 0)
                self._send_json({"ok": True, "action": act}); return
            if path == "/api/system_volume":
                act = str(body.get("action", "mute")).lower()
                vk_map = {"up": 0xAF, "down": 0xAE, "mute": 0xAD}
                if IS_WIN and act in vk_map:
                    steps = max(1, min(15, int(body.get("steps", 2)))) if act != "mute" else 1
                    for _ in range(steps):
                        send_vk(vk_map[act], False); send_vk(vk_map[act], True)
                self._send_json({"ok": True, "action": act}); return
            if path in ("/api/fs/list", "/api/fs/read", "/api/fs/write"):
                if STATE.is_banking_title(active_window_title()):
                    self._send_json({"ok": False, "blockedBy": "BANKING_LOCK", "error": "Blocked on banking/UPI window."}, 403); return
                roots = [(pathlib.Path.home() / d).resolve() for d in ("Downloads", "Desktop", "Documents")]
                def _safe_path(raw_p: str) -> pathlib.Path:
                    cand = pathlib.Path(raw_p).expanduser().resolve() if raw_p else roots[0]
                    if any(part.startswith(".") for part in cand.parts if part in (".ssh", ".lumendesk", ".aurapilot", ".gnupg", ".aws")):
                        raise ValueError("Path blocked by security sandbox")
                    if not any(cand == r or r in cand.parents for r in roots):
                        raise ValueError("File access is sandboxed to Downloads, Desktop, and Documents only")
                    return cand
                sp = _safe_path(str(body.get("path", "")))
                if path == "/api/fs/list":
                    entries = [{"name": e.name, "isDir": e.is_dir(), "size": e.stat().st_size if e.is_file() else 0} for e in sorted(sp.iterdir())[:80]]
                    self._send_json({"ok": True, "path": str(sp), "entries": entries}); return
                if path == "/api/fs/read":
                    if not sp.is_file(): raise ValueError("Not a file")
                    txt = sp.read_text(encoding="utf-8", errors="replace")[:16000]
                    self._send_json({"ok": True, "path": str(sp), "content": txt}); return
                if path == "/api/fs/write":
                    content = str(body.get("content", ""))
                    if len(content) > 200_000: raise ValueError("Content exceeds 200KB sandbox limit")
                    sp.parent.mkdir(parents=True, exist_ok=True)
                    sp.write_text(content, encoding="utf-8")
                    self._send_json({"ok": True, "path": str(sp), "bytes": len(content)}); return
            if path == "/api/click_element":
                if STATE.is_banking_title(active_window_title()):
                    self._send_json({"ok": False, "blockedBy": "BANKING_LOCK", "error": "Blocked on banking/UPI window."}, 403); return
                target_id = int(body.get("id", -1))
                query = str(body.get("query", "")).strip().lower()
                if not IS_WIN:
                    self._send_json({"ok": False, "error": "Element tree clicks run on Windows"}, 400); return
                u32 = ctypes.windll.user32
                hwnd = u32.GetForegroundWindow()
                found: List[Tuple[int, str, int, int]] = []
                EnumProc = ctypes.WINFUNCTYPE(ctypes.c_bool, wt.HWND, wt.LPARAM)
                def _cb2(ch, _):
                    if not u32.IsWindowVisible(ch): return True
                    ln = u32.GetWindowTextLengthW(ch)
                    buf_t = ctypes.create_unicode_buffer(max(2, ln + 1))
                    if ln > 0: u32.GetWindowTextW(ch, buf_t, ln + 1)
                    rc = wt.RECT(); u32.GetWindowRect(ch, ctypes.byref(rc))
                    if rc.right - rc.left >= 12 and rc.bottom - rc.top >= 12:
                        found.append((len(found) + 1, buf_t.value.strip(), (rc.left + rc.right) // 2, (rc.top + rc.bottom) // 2))
                    return True
                u32.EnumChildWindows(hwnd, EnumProc(_cb2), 0)
                hit = next((x for x in found if (target_id > 0 and x[0] == target_id) or (query and query in x[1].lower())), None)
                if hit is None:
                    self._send_json({"ok": False, "error": "Element not found"}, 404); return
                mouse_click(hit[2], hit[3], "left", 1)
                self._send_json({"ok": True, "id": hit[0], "label": hit[1], "x": hit[2], "y": hit[3]}); return
            if path == "/api/token/rotate":
                new_tok = _rotate_token()
                STATE.log("token", "Rotated local access token", "idle")
                self._send_json({"ok": True, "token": new_tok, "tokenFingerprint": hashlib.sha256(new_tok.encode("utf-8")).hexdigest()[:12]}); return
            if path == "/api/packs/run":
                if tool_packs is None:
                    self._send_json({"ok": False, "error": "tool_packs module unavailable"}, 500); return
                tname = str(body.get("tool", "")).strip()
                targs = body.get("args") if isinstance(body.get("args"), dict) else {}
                bank_blocked = STATE.is_banking_title(active_window_title()) or STATE.paused
                def _cap_png() -> bytes:
                    data, _ = capture_frame("png", 1280, 0.9, None, grid=False, silent=True)
                    return data
                res = tool_packs.execute_pack_tool(
                    tname,
                    targs,
                    capture_png=_cap_png,
                    list_windows_fn=lambda: [{"ownerName": active_window_title(), "title": active_window_title()}],
                    bank_blocked=bank_blocked,
                )
                code = 403 if res.get("blockedBy") == "BANKING_LOCK" else (200 if res.get("ok") else 400)
                self._send_json(res, code); return
            if path in ("/api/mc/install_datapack", "/api/mc/command"):
                if mc_rcon is None:
                    self._send_json({"ok": False, "error": "mc_rcon module unavailable"}, 500); return
                if STATE.is_banking_title(active_window_title()):
                    self._send_json({"ok": False, "blockedBy": "BANKING_LOCK", "error": "Blocked on banking/UPI window."}, 403); return
                if path == "/api/mc/install_datapack":
                    res = mc_rcon.install_datapack(str(body.get("world") or body.get("worldName") or "").strip())
                else:
                    res = mc_rcon.send_rcon_command(
                        str(body.get("command") or ""),
                        host=body.get("host") or None,
                        port=int(body["port"]) if body.get("port") else None,
                    )
                self._send_json(res, 200 if res.get("ok") else 400); return
            if path == "/api/packs/workflow":
                if tool_packs is None:
                    self._send_json({"ok": False, "error": "tool_packs module unavailable"}, 500); return
                steps = body.get("steps") if isinstance(body.get("steps"), list) else []
                dry_run = bool(body.get("dryRun", False))
                bank_blocked = STATE.is_banking_title(active_window_title()) or STATE.paused
                def _cap_png_wf() -> bytes:
                    data, _ = capture_frame("png", 1280, 0.9, None, grid=False, silent=True)
                    return data
                res = tool_packs.execute_workflow(
                    steps,
                    capture_png=_cap_png_wf,
                    list_windows_fn=lambda: [{"ownerName": active_window_title(), "title": active_window_title()}],
                    bank_blocked=bank_blocked,
                    dry_run=dry_run,
                )
                code = 403 if res.get("blockedBy") == "BANKING_LOCK" else (200 if res.get("ok") else 400)
                self._send_json(res, code); return
            if path in ("/api/mc/install_datapack", "/api/mc/command"):
                if mc_rcon is None:
                    self._send_json({"ok": False, "error": "mc_rcon module unavailable"}, 500); return
                if STATE.is_banking_title(active_window_title()):
                    self._send_json({"ok": False, "blockedBy": "BANKING_LOCK", "error": "Blocked on banking/UPI window."}, 403); return
                if path == "/api/mc/install_datapack":
                    res = mc_rcon.install_datapack(str(body.get("world") or body.get("worldName") or "").strip())
                else:
                    res = mc_rcon.send_rcon_command(
                        str(body.get("command") or ""),
                        host=body.get("host") or None,
                        port=int(body["port"]) if body.get("port") else None,
                    )
                self._send_json(res, 200 if res.get("ok") else 400); return
            if path == "/api/macros":
                name = str(body.get("name", "")).strip()[:40]
                steps = body.get("steps") or []
                if not name or not isinstance(steps, list) or not steps:
                    raise ValueError("Macro requires non-empty name and steps array")
                items = [m for m in _load_macros() if m.get("name") != name]
                items.insert(0, {"name": name, "steps": steps[:24], "savedAt": time.strftime("%Y-%m-%d %H:%M:%S")})
                _save_macros(items)
                self._send_json({"ok": True, "name": name, "count": len(items)}); return
            if path == "/api/macros/run":
                name = str(body.get("name", "")).strip()
                target = next((m for m in _load_macros() if m.get("name") == name), None)
                if target is None:
                    self._send_json({"ok": False, "error": f"Macro '{name}' not found"}, 404); return
                ran = []
                for step in (target.get("steps") or [])[:24]:
                    t = str(step.get("tool", "")).lower()
                    if t == "reflex":
                        ran.append(run_reflex(str(step.get("command", ""))))
                    elif t == "wait":
                        time.sleep(max(0.0, min(4.0, float(step.get("ms", 200)) / 1000.0)))
                        ran.append({"ok": True, "waited": True})
                    elif t == "click":
                        cx, cy, _ = resolve_point(step)
                        mouse_click(cx, cy, str(step.get("button", "left")), int(step.get("clicks", 1)))
                        ran.append({"ok": True, "x": cx, "y": cy})
                self._send_json({"ok": True, "name": name, "stepsRun": len(ran), "results": ran}); return
            if path == "/api/game/burst":
                steps = (body.get("steps") or [])[:24]
                out = []
                for step in steps:
                    t = str(step.get("tool", "")).lower()
                    if t == "key_hold":
                        vk = VK_MAP.get(str(step.get("key", "")).lower())
                        if vk is not None:
                            send_vk(vk, False); time.sleep(max(0.01, float(step.get("durationMs", 80)) / 1000.0)); send_vk(vk, True)
                            out.append({"ok": True, "tool": t})
                    elif t == "combo":
                        vks = [VK_MAP[str(k).lower()] for k in (step.get("keys") or []) if str(k).lower() in VK_MAP]
                        for vk in vks: send_vk(vk, False)
                        time.sleep(max(0.01, float(step.get("durationMs", 90)) / 1000.0))
                        for vk in reversed(vks): send_vk(vk, True)
                        out.append({"ok": True, "tool": t})
                    elif t == "mouse_rel":
                        mouse_move_rel(float(step.get("dx", 0)), float(step.get("dy", 0)))
                        out.append({"ok": True, "tool": t})
                    elif t == "click":
                        cx, cy, _ = resolve_point(step)
                        mouse_click(cx, cy, str(step.get("button", "left")), int(step.get("clicks", 1)))
                        out.append({"ok": True, "tool": t, "x": cx, "y": cy})
                    elif t == "wait":
                        time.sleep(max(0.0, min(2.0, float(step.get("ms", 18)) / 1000.0)))
                        out.append({"ok": True, "tool": t})
                    time.sleep(0.018)
                self._send_json({"ok": True, "burstSteps": len(out), "results": out}); return
            if path == "/api/game/release_all":
                for k in list(STATE.held_keys):
                    vk = VK_MAP.get(k)
                    if vk:
                        send_vk(vk, True)
                STATE.held_keys.clear()
                self._send_json({"ok": True, "heldKeys": []}); return

            self._send_json({"ok": False, "error": f"Unknown endpoint: {path}"}, 404)
        except Exception as e:
            self._send_json({"ok": False, "error": str(e)}, 400)


def _is_already_running(port: int) -> bool:
    try:
        with urllib.request.urlopen(f"http://127.0.0.1:{port}/health", timeout=0.9) as r:
            return r.status == 200 and b"LumenDesk" in r.read()
    except Exception:
        return False


def _bind_server_safe(preferred: int) -> Tuple[ThreadingHTTPServer, int]:
    last_err: Optional[Exception] = None
    for p in [preferred] + [x for x in range(47921, 47927) if x != preferred]:
        try:
            return ThreadingHTTPServer(("127.0.0.1", p), AuraHandler), p
        except OSError as e:
            last_err = e
    raise RuntimeError(f"Could not bind localhost port (47921-47926): {last_err}")


def _open_studio_window(url: str) -> str:
    """Open Windows Studio as a standalone chromeless app window (Edge/Chrome --app mode).
    Falls back to the default browser if neither browser is found or --browser is requested.
    """
    if IS_WIN and "--browser" not in sys.argv:
        candidates = [
            pathlib.Path(os.environ.get("ProgramFiles(x86)", r"C:\Program Files (x86)")) / "Microsoft" / "Edge" / "Application" / "msedge.exe",
            pathlib.Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "Microsoft" / "Edge" / "Application" / "msedge.exe",
            pathlib.Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "Google" / "Chrome" / "Application" / "chrome.exe",
            pathlib.Path(os.environ.get("ProgramFiles(x86)", r"C:\Program Files (x86)")) / "Google" / "Chrome" / "Application" / "chrome.exe",
            pathlib.Path(os.environ.get("LocalAppData", "")) / "Google" / "Chrome" / "Application" / "chrome.exe",
        ]
        for exe in candidates:
            if exe.is_file():
                try:
                    subprocess.Popen(
                        [str(exe), f"--app={url}", "--window-size=1280,840", "--new-window", "--no-first-run"],
                        stdout=subprocess.DEVNULL,
                        stderr=subprocess.DEVNULL,
                    )
                    return exe.name
                except Exception:
                    pass
    webbrowser.open(url)
    return "browser"


def main() -> None:
    global PORT
    if "--version" in sys.argv:
        _log("LumenDesk 7.1.0 (Windows)")
        return
    try:
        CONFIG_DIR.mkdir(parents=True, exist_ok=True)
        # Single-instance check: double-clicking EXE when already running cleanly opens Studio instead of crashing!
        if _is_already_running(PORT):
            _log(f"LumenDesk already running on port {PORT} — opening Studio.")
            if "--no-browser" not in sys.argv and IS_WIN:
                _open_studio_window(f"http://127.0.0.1:{PORT}/studio?token={urllib.parse.quote(TOKEN)}")
            return

        server, bound_port = _bind_server_safe(PORT)
        PORT = bound_port
        SERVER_INFO_PATH.write_text(json.dumps({"port": PORT, "url": f"http://127.0.0.1:{PORT}", "pid": os.getpid(), "version": "7.1.0", "platform": "windows"}, indent=2), encoding="utf-8")
        start_overlay_thread()
        start_kill_switch_thread()
        _log(f"LumenDesk 7.1.0 Windows listening on http://127.0.0.1:{PORT}")

        srv_thread = threading.Thread(target=server.serve_forever, daemon=True)
        srv_thread.start()

        # Wait until /health responds BEFORE opening app window (eliminates 'Error loading page' on first launch!)
        for _ in range(20):
            if _is_already_running(PORT):
                break
            time.sleep(0.1)

        if "--no-browser" not in sys.argv and IS_WIN:
            mode = _open_studio_window(f"http://127.0.0.1:{PORT}/studio?token={urllib.parse.quote(TOKEN)}")
            _log(f"Studio launched in {mode} mode.")

        while srv_thread.is_alive():
            time.sleep(0.6)
    except KeyboardInterrupt:
        _log("Shutdown requested via Ctrl+C.")
    except Exception as e:
        import traceback
        err = f"LumenDesk 7.1.0 failed to start:\n\n{e}\n\nLog saved at:\n{CONFIG_DIR / 'windows.log'}"
        _log(err + "\n" + traceback.format_exc())
        _show_error_box("LumenDesk Error", err)
        sys.exit(1)


if __name__ == "__main__":
    main()
