#!/usr/bin/env python3
"""AuraPilot 4.0 — One-File Universal Installer (macOS & Windows).

Download this single file and run:
    macOS   : python3 install.py
    Windows : python install.py

What it does automatically (ZERO API key required):
  1. Downloads or updates AuraPilot into ~/AuraPilot (if not run inside the repo).
  2. Sets up the native engine:
     - macOS   : builds or launches AuraPilot.app (Liquid Glass curved aura + ScreenCaptureKit).
     - Windows : installs mss + pillow, creates Desktop shortcut, starts aurapilot_win.py.
  3. Generates your local 0600 pairing token (~/.aurapilot/token) and copies it to clipboard.
  4. Registers AuraPilot MCP server in ~/.gemini/config/mcp_config.json (if Antigravity/Gemini dir exists).
  5. Opens Chrome extensions folder so you can load AuraPilot Bridge v2.0 in 10 seconds.
"""
from __future__ import annotations

import json
import os
import pathlib
import platform
import secrets
import shutil
import subprocess
import sys
import urllib.request
import zipfile

REPO_ZIP = "https://github.com/jawedmudassir11-bit/aurapilot/archive/refs/heads/main.zip"
HOME = pathlib.Path.home()
CONFIG_DIR = HOME / ".aurapilot"
TOKEN_PATH = CONFIG_DIR / "token"
IS_MAC = sys.platform == "darwin"
IS_WIN = sys.platform == "win32"


def banner() -> None:
    print("=" * 60)
    print("  AuraPilot 4.0 — Universal Setup (Liquid Glass · Zero API)")
    print(f"  Detected OS: {platform.system()} {platform.release()} ({platform.machine()})")
    print("=" * 60)


def locate_or_fetch_repo() -> pathlib.Path:
    here = pathlib.Path(__file__).resolve().parent
    if (here / "chrome-extension" / "manifest.json").exists():
        print(f"[1/5] Using local AuraPilot folder: {here}")
        return here

    target = HOME / "AuraPilot"
    print(f"[1/5] Fetching AuraPilot into {target} ...")
    zip_path = HOME / ".aurapilot_dl.zip"
    if shutil.which("git") and not target.exists():
        res = subprocess.run(["git", "clone", "--depth", "1", "https://github.com/jawedmudassir11-bit/aurapilot.git", str(target)])
        if res.returncode == 0 and (target / "chrome-extension").exists():
            return target
    try:
        urllib.request.urlretrieve(REPO_ZIP, zip_path)
        tmp_dir = HOME / ".aurapilot_tmp"
        if tmp_dir.exists():
            shutil.rmtree(tmp_dir)
        with zipfile.ZipFile(zip_path, "r") as zf:
            zf.extractall(tmp_dir)
        extracted = next(tmp_dir.iterdir())
        if target.exists():
            shutil.rmtree(target)
        shutil.move(str(extracted), str(target))
        shutil.rmtree(tmp_dir, ignore_errors=True)
        zip_path.unlink(missing_ok=True)
        return target
    except Exception as exc:
        print(f"  Note: Could not download repo automatically ({exc}).")
        print("  If the repository is private, download the zip from GitHub and run install.py inside it.")
        raise SystemExit(1)


def ensure_token() -> str:
    CONFIG_DIR.mkdir(parents=True, exist_ok=True)
    if TOKEN_PATH.exists():
        tok = TOKEN_PATH.read_text(encoding="utf-8").strip()
        if len(tok) >= 24:
            print(f"[2/5] Local token ready: {TOKEN_PATH}")
            return tok
    tok = secrets.token_hex(24)
    TOKEN_PATH.write_text(tok, encoding="utf-8")
    try:
        os.chmod(TOKEN_PATH, 0o600)
    except Exception:
        pass
    print(f"[2/5] Generated new local token: {TOKEN_PATH}")
    return tok


def copy_to_clipboard(text: str) -> None:
    try:
        if IS_MAC:
            subprocess.run(["pbcopy"], input=text.encode("utf-8"), check=False)
        elif IS_WIN:
            subprocess.run(["clip"], input=text.encode("utf-16le"), check=False)
    except Exception:
        pass


def setup_mcp(repo: pathlib.Path) -> None:
    mcp_script = repo / "mcp" / "aurapilot_mcp.py"
    if not mcp_script.exists():
        return
    cfg_path = HOME / ".gemini" / "config" / "mcp_config.json"
    cfg_path.parent.mkdir(parents=True, exist_ok=True)
    data = {}
    if cfg_path.exists():
        try:
            data = json.loads(cfg_path.read_text(encoding="utf-8"))
        except Exception:
            data = {}
    servers = data.setdefault("mcpServers", {})
    servers["aurapilot"] = {
        "command": sys.executable,
        "args": [str(mcp_script)],
    }
    cfg_path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    print(f"[3/5] Registered MCP server in {cfg_path}")


def setup_engine(repo: pathlib.Path) -> None:
    if IS_MAC:
        app = repo / "AuraPilot.app"
        if not app.exists() and (repo / "build.sh").exists():
            print("[4/5] Building native macOS AuraPilot.app (Liquid Glass v4.0)...")
            subprocess.run(["bash", str(repo / "build.sh")], check=True)
        if app.exists():
            print("[4/5] Launching AuraPilot.app ...")
            subprocess.Popen(["open", str(app)])
    elif IS_WIN:
        print("[4/5] Installing lightweight Windows vision deps (mss, pillow)...")
        subprocess.run([sys.executable, "-m", "pip", "install", "--quiet", "--upgrade", "mss", "pillow"], check=False)
        win_script = repo / "windows" / "aurapilot_win.py"
        if win_script.exists():
            print("  Starting AuraPilot 4.0 Windows engine in background...")
            flags = getattr(subprocess, "DETACHED_PROCESS", 0) | getattr(subprocess, "CREATE_NEW_PROCESS_GROUP", 0)
            subprocess.Popen([sys.executable, str(win_script)], creationflags=flags)
    else:
        print("[4/5] Linux detected: MCP + Chrome Extension ready (see README for desktop daemon notes).")


def guide_extension(repo: pathlib.Path, token: str) -> None:
    ext_dir = repo / "chrome-extension"
    copy_to_clipboard(token)
    print("\n[5/5] Almost done — load the Chrome Extension (10 seconds):")
    print(f"  Folder to select : {ext_dir}")
    print("  1. Open chrome://extensions in Chrome, Brave, Arc, or Edge.")
    print("  2. Turn ON 'Developer mode' (top right).")
    print("  3. Click 'Load unpacked' and pick the chrome-extension folder above.")
    print("  4. Click the AuraPilot icon -> Local Connection -> Paste (token already copied!).")
    print("\n  Zero API key required. Emergency Stop: Mac Ctrl+Opt+Cmd+Esc | Win Ctrl+Alt+Shift+Esc")
    try:
        if IS_MAC:
            subprocess.Popen(["open", str(ext_dir)])
        elif IS_WIN:
            subprocess.Popen(["explorer", str(ext_dir)])
    except Exception:
        pass


def main() -> int:
    banner()
    repo = locate_or_fetch_repo()
    token = ensure_token()
    setup_mcp(repo)
    setup_engine(repo)
    guide_extension(repo, token)
    print("\nAuraPilot 4.0 setup complete!")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
