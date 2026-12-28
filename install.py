#!/usr/bin/env python3
"""LumenDesk — One-File Universal Installer (macOS & Windows).

Run anywhere:
    macOS   : python3 install.py
    Windows : python install.py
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
CONFIG_DIR = HOME / ".lumendesk"
TOKEN_PATH = CONFIG_DIR / "token"
IS_MAC = sys.platform == "darwin"
IS_WIN = sys.platform == "win32"


def banner() -> None:
    print("=" * 60)
    print("  LumenDesk — Universal Setup (Zero API · Mac & Windows)")
    print(f"  Detected OS: {platform.system()} {platform.release()} ({platform.machine()})")
    print("=" * 60)


def locate_or_fetch_repo() -> pathlib.Path:
    here = pathlib.Path(__file__).resolve().parent
    if (here / "chrome-extension" / "manifest.json").exists():
        print(f"[1/5] Using local LumenDesk folder: {here}")
        return here

    target = HOME / "LumenDesk"
    print(f"[1/5] Fetching LumenDesk into {target} ...")
    zip_path = HOME / ".lumendesk_dl.zip"
    if shutil.which("git") and not target.exists():
        res = subprocess.run(["git", "clone", "--depth", "1", "https://github.com/jawedmudassir11-bit/aurapilot.git", str(target)])
        if res.returncode == 0 and (target / "chrome-extension").exists():
            return target
    urllib.request.urlretrieve(REPO_ZIP, zip_path)
    tmp_dir = HOME / ".lumendesk_tmp"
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


def ensure_token() -> str:
    CONFIG_DIR.mkdir(parents=True, exist_ok=True)
    if TOKEN_PATH.exists():
        tok = TOKEN_PATH.read_text(encoding="utf-8").strip()
        if len(tok) >= 24:
            print(f"[2/5] Local token ready: {TOKEN_PATH}")
            return tok
    legacy = HOME / ".aurapilot" / "token"
    if legacy.exists():
        tok = legacy.read_text(encoding="utf-8").strip()
        if len(tok) >= 24:
            TOKEN_PATH.write_text(tok, encoding="utf-8")
            print(f"[2/5] Migrated existing token to {TOKEN_PATH}")
            return tok
    tok = secrets.token_hex(24)
    TOKEN_PATH.write_text(tok, encoding="utf-8")
    try:
        os.chmod(TOKEN_PATH, 0o600)
    except Exception:
        pass
    print(f"[2/5] Generated local token: {TOKEN_PATH}")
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
    mcp_script = repo / "mcp" / "lumendesk_mcp.py"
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
    servers.pop("aurapilot", None)
    servers["lumendesk"] = {"command": sys.executable, "args": [str(mcp_script)]}
    cfg_path.write_text(json.dumps(data, indent=2) + "\n", encoding="utf-8")
    print(f"[3/5] Registered LumenDesk MCP server in {cfg_path}")


def setup_engine(repo: pathlib.Path) -> None:
    if IS_MAC:
        app = repo / "LumenDesk.app"
        if not app.exists() and (repo / "build.sh").exists():
            print("[4/5] Building native macOS LumenDesk.app ...")
            subprocess.run(["bash", str(repo / "build.sh")], check=True)
        if app.exists():
            print("[4/5] Launching LumenDesk.app ...")
            subprocess.Popen(["open", str(app)])
    elif IS_WIN:
        print("[4/5] Installing lightweight Windows deps (mss, pillow)...")
        subprocess.run([sys.executable, "-m", "pip", "install", "--quiet", "--upgrade", "mss", "pillow"], check=False)
        win_script = repo / "windows" / "lumendesk_win.py"
        if win_script.exists():
            print("  Starting LumenDesk Windows engine in background...")
            flags = getattr(subprocess, "DETACHED_PROCESS", 0) | getattr(subprocess, "CREATE_NEW_PROCESS_GROUP", 0)
            subprocess.Popen([sys.executable, str(win_script)], creationflags=flags)


def guide_extension(repo: pathlib.Path, token: str) -> None:
    ext_dir = repo / "chrome-extension"
    copy_to_clipboard(token)
    print("\n[5/5] Load the Chrome Extension (10 seconds):")
    print(f"  Folder: {ext_dir}")
    print("  1. Open chrome://extensions -> turn ON Developer mode.")
    print("  2. Click 'Load unpacked' -> pick chrome-extension.")
    print("  3. Click LumenDesk toolbar icon -> Local Connection -> Paste token (already copied!).")
    print("\n  Zero API key required. Kill Switch: Mac Ctrl+Opt+Cmd+Esc | Win Ctrl+Alt+Shift+Esc")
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
    print("\nLumenDesk setup complete!")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
