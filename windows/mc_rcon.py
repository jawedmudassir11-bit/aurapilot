#!/usr/bin/env python3
"""LumenDesk 7.1.0 — Direct Local Minecraft RCON & Datapack Bridge (Zero Click Lag!).

Pure Python stdlib Source RCON TCP client (no pip deps!) for YOUR OWN singleplayer/local
Minecraft server (enable-rcon=true in server.properties). Defaults strictly to 127.0.0.1.
Never stores/logs passwords inside the repo — reads from ~/.lumendesk/mc_rcon.json or env.
"""
from __future__ import annotations

import json
import os
import pathlib
import shutil
import socket
import struct
import sys
import zipfile
from typing import Any, Dict, List, Optional

CONFIG_PATH = pathlib.Path.home() / ".lumendesk" / "mc_rcon.json"


def minecraft_dir() -> pathlib.Path:
    env_dir = os.environ.get("LUMENDESK_MC_DIR", "").strip()
    if env_dir:
        return pathlib.Path(env_dir).expanduser()
    if CONFIG_PATH.exists():
        try:
            d = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
            custom = str(d.get("minecraftDir") or "").strip() if isinstance(d, dict) else ""
            if custom:
                return pathlib.Path(custom).expanduser()
        except Exception:
            pass
    if sys.platform == "win32":
        return pathlib.Path(os.environ.get("APPDATA", str(pathlib.Path.home()))) / ".minecraft"
    if sys.platform == "darwin":
        return pathlib.Path.home() / "Library" / "Application Support" / "minecraft"
    return pathlib.Path.home() / ".minecraft"


def list_worlds(mc_root: Optional[pathlib.Path] = None) -> List[Dict[str, Any]]:
    saves = (mc_root or minecraft_dir()) / "saves"
    if not saves.exists():
        return []
    out = []
    for d in sorted(saves.iterdir()):
        if d.is_dir() and (d / "level.dat").exists():
            dp = d / "datapacks" / "lumendesk_mc_pack"
            out.append({"name": d.name, "path": str(d), "hasLumenDeskPack": dp.exists()})
    return out


def install_datapack(world_name: str, mc_root: Optional[pathlib.Path] = None) -> Dict[str, Any]:
    """Drop-in real Minecraft Java Datapack (1.20 + 1.21+ compatible) — zero clicking required!"""
    if not world_name or "/" in world_name or "\\" in world_name or world_name in (".", ".."):
        return {"ok": False, "error": f"Invalid world name '{world_name}'"}
    saves = (mc_root or minecraft_dir()) / "saves"
    target = (saves / world_name).resolve()
    if saves.resolve() not in target.parents or not target.is_dir():
        return {"ok": False, "error": f"World '{world_name}' not found under {saves}"}

    dest = target / "datapacks" / "lumendesk_mc_pack"
    dest.mkdir(parents=True, exist_ok=True)

    # Minecraft 1.21.9+ / 26.3 uses min_format/max_format (data_major 121.0 in 26.3) without supported_formats!
    # Include both function/ (1.21+) & functions/ (legacy) directories.
    pack_meta = {
        "pack": {
            "pack_format": 121,
            "min_format": [88, 0],
            "max_format": [121, 0],
            "description": "LumenDesk AI 7.1 — Fast Instant Minecraft Actions (Singleplayer/Own Server)",
        }
    }
    (dest / "pack.mcmeta").write_text(json.dumps(pack_meta, indent=2), encoding="utf-8")

    funcs: Dict[str, str] = {
        "day_clear": "time set day\nweather clear\ntellraw @s {\"text\":\"[LumenDesk] Day + clear weather set!\",\"color\":\"aqua\"}\n",
        "night_vision": "effect give @s minecraft:night_vision 600 0 true\ntellraw @s {\"text\":\"[LumenDesk] Night Vision (10 min) active!\",\"color\":\"aqua\"}\n",
        "starter_kit": (
            "give @s minecraft:stone_pickaxe 1\n"
            "give @s minecraft:stone_axe 1\n"
            "give @s minecraft:stone_sword 1\n"
            "give @s minecraft:stone_shovel 1\n"
            "give @s minecraft:torch 32\n"
            "give @s minecraft:cooked_beef 16\n"
            "give @s minecraft:white_bed 1\n"
            "give @s minecraft:water_bucket 1\n"
            "give @s minecraft:shield 1\n"
            "tellraw @s {\"text\":\"[LumenDesk] Starter survival kit delivered!\",\"color\":\"green\"}\n"
        ),
        "safe_shelter": (
            "fill ~-3 ~-1 ~-3 ~3 ~3 ~3 minecraft:cobblestone hollow\n"
            "fill ~-2 ~ ~-2 ~2 ~2 ~2 minecraft:air\n"
            "setblock ~ ~ ~3 minecraft:oak_door[half=lower,facing=north]\n"
            "setblock ~ ~1 ~3 minecraft:oak_door[half=upper,facing=north]\n"
            "setblock ~-2 ~ ~-2 minecraft:crafting_table\n"
            "setblock ~-1 ~ ~-2 minecraft:furnace\n"
            "setblock ~1 ~ ~-2 minecraft:chest\n"
            "setblock ~2 ~1 ~2 minecraft:torch\n"
            "setblock ~-2 ~1 ~2 minecraft:torch\n"
            "tellraw @s {\"text\":\"[LumenDesk] 7x7 spider-proof lit shelter built!\",\"color\":\"green\"}\n"
        ),
        "mine_base": (
            "fill ~-2 ~ ~-2 ~2 ~2 ~2 minecraft:air\n"
            "fill ~-2 ~-1 ~-2 ~2 ~-1 ~2 minecraft:cobblestone\n"
            "setblock ~-2 ~ ~-2 minecraft:chest\n"
            "setblock ~-1 ~ ~-2 minecraft:furnace\n"
            "setblock ~0 ~ ~-2 minecraft:crafting_table\n"
            "setblock ~2 ~1 ~2 minecraft:torch\n"
            "tellraw @s {\"text\":\"[LumenDesk] Mining staging base ready!\",\"color\":\"aqua\"}\n"
        ),
        "nether_prep": (
            "give @s minecraft:iron_pickaxe 1\n"
            "give @s minecraft:shield 1\n"
            "give @s minecraft:flint_and_steel 1\n"
            "give @s minecraft:cobblestone 64\n"
            "give @s minecraft:golden_boots 1\n"
            "give @s minecraft:cooked_beef 24\n"
            "give @s minecraft:potion[potion_contents={potion:\"minecraft:long_fire_resistance\"}] 2\n"
            "tellraw @s {\"text\":\"[LumenDesk] Nether prep kit ready (don't sleep in the Nether!).\",\"color\":\"gold\"}\n"
        ),
        "boss_prep": (
            "give @s minecraft:diamond_sword 1\n"
            "give @s minecraft:bow 1\n"
            "give @s minecraft:arrow 64\n"
            "give @s minecraft:water_bucket 1\n"
            "give @s minecraft:golden_apple 8\n"
            "give @s minecraft:ender_pearl 16\n"
            "give @s minecraft:potion[potion_contents={potion:\"minecraft:long_slow_falling\"}] 2\n"
            "tellraw @s {\"text\":\"[LumenDesk] Dragon/Boss prep kit delivered!\",\"color\":\"light_purple\"}\n"
        ),
        "heal_feed": (
            "effect give @s minecraft:instant_health 1 3 true\n"
            "effect give @s minecraft:saturation 1 5 true\n"
            "tellraw @s {\"text\":\"[LumenDesk] Health & hunger restored!\",\"color\":\"green\"}\n"
        ),
    }

    for folder_name in ("function", "functions"):
        fdir = dest / "data" / "lumendesk" / folder_name
        fdir.mkdir(parents=True, exist_ok=True)
        for nm, body in funcs.items():
            (fdir / f"{nm}.mcfunction").write_text(body, encoding="utf-8")

    return {
        "ok": True,
        "world": world_name,
        "path": str(dest),
        "functions": sorted(funcs.keys()),
        "nextStep": "Open the world in Minecraft and run /reload once, then run /function lumendesk:safe_shelter (or any listed function)!",
    }


def _pack_rcon(req_id: int, ptype: int, payload: str) -> bytes:
    data = payload.encode("utf-8") + b"\x00\x00"
    return struct.pack("<iii", 4 + 4 + len(data), req_id, ptype) + data


def _recv_exact(sock: socket.socket, n: int) -> bytes:
    buf = b""
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            raise ConnectionError("RCON socket closed")
        buf += chunk
    return buf


def _read_rcon(sock: socket.socket) -> Dict[str, Any]:
    raw_len = struct.unpack("<i", _recv_exact(sock, 4))[0]
    if raw_len < 8 or raw_len > 65536:
        raise ValueError(f"Invalid RCON packet length: {raw_len}")
    body = _recv_exact(sock, raw_len)
    req_id, ptype = struct.unpack("<ii", body[:8])
    text = body[8:-2].decode("utf-8", errors="replace")
    return {"id": req_id, "type": ptype, "body": text}


def load_rcon_config() -> Dict[str, Any]:
    cfg = {"host": "127.0.0.1", "port": 25575, "password": os.environ.get("LUMENDESK_MC_RCON_PASS", "")}
    if CONFIG_PATH.exists():
        try:
            d = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
            if isinstance(d, dict):
                cfg["host"] = str(d.get("host", cfg["host"]))
                cfg["port"] = int(d.get("port", cfg["port"]))
                if not cfg["password"] and d.get("password"):
                    cfg["password"] = str(d["password"])
        except Exception:
            pass
    return cfg


def send_rcon_command(command: str, host: Optional[str] = None, port: Optional[int] = None, password: Optional[str] = None, timeout: float = 4.0) -> Dict[str, Any]:
    cfg = load_rcon_config()
    h = (host or cfg["host"] or "127.0.0.1").strip()
    if h not in ("127.0.0.1", "localhost") and not os.environ.get("LUMENDESK_ALLOW_LAN_RCON"):
        return {"ok": False, "error": "RCON restricted to 127.0.0.1 by default (set LUMENDESK_ALLOW_LAN_RCON=1 for trusted LAN server)."}
    pt = int(port or cfg["port"] or 25575)
    pw = password if password is not None else cfg["password"]
    if not pw:
        return {"ok": False, "error": f"RCON password missing. Save {{\"host\":\"127.0.0.1\",\"port\":25575,\"password\":\"...\"}} to {CONFIG_PATH} or set LUMENDESK_MC_RCON_PASS."}
    cmd = command.strip().lstrip("/")
    if not cmd:
        return {"ok": False, "error": "Empty command"}

    try:
        with socket.create_connection((h, pt), timeout=timeout) as sock:
            sock.settimeout(timeout)
            sock.sendall(_pack_rcon(1, 3, pw))  # SERVERDATA_AUTH
            auth = _read_rcon(sock)
            if auth["id"] == -1:
                return {"ok": False, "error": "RCON authentication rejected — check rcon.password in server.properties."}
            sock.sendall(_pack_rcon(2, 2, cmd))  # SERVERDATA_EXECCOMMAND
            resp = _read_rcon(sock)
            return {"ok": True, "host": h, "port": pt, "command": cmd, "response": resp["body"]}
    except Exception as e:
        return {"ok": False, "error": f"RCON connect failed ({h}:{pt}): {e}. Ensure enable-rcon=true in server.properties."}


def rcon_status(mc_root: Optional[pathlib.Path] = None) -> Dict[str, Any]:
    """Return non-secret Minecraft bridge status (never exposes password!)."""
    cfg = load_rcon_config()
    worlds = list_worlds(mc_root)
    return {
        "ok": True,
        "minecraftDir": str(mc_root or minecraft_dir()),
        "worldCount": len(worlds),
        "worlds": worlds,
        "rconHost": cfg["host"],
        "rconPort": cfg["port"],
        "hasPassword": bool(cfg["password"]),
        "configPath": str(CONFIG_PATH),
    }


def _cli_main() -> None:
    if len(sys.argv) < 2:
        print(json.dumps({"ok": False, "error": "Usage: mc_rcon.py <status|worlds|install_datapack|command>"}))
        sys.exit(2)
    mode = sys.argv[1].strip().lower()
    raw = sys.stdin.read().strip() if not sys.stdin.isatty() else ""
    payload: Dict[str, Any] = {}
    if raw:
        try:
            d = json.loads(raw)
            if isinstance(d, dict):
                payload = d
        except Exception as e:
            print(json.dumps({"ok": False, "error": f"Invalid JSON input: {e}"}))
            sys.exit(2)
    if payload.get("bankBlocked"):
        print(json.dumps({"ok": False, "blockedBy": "BANKING_LOCK", "error": "Blocked while banking/UPI window is active or LumenDesk is paused."}))
        return
    if mode == "status":
        out = rcon_status()
    elif mode == "worlds":
        w = list_worlds()
        out = {"ok": True, "count": len(w), "worlds": w}
    elif mode == "install_datapack":
        out = install_datapack(str(payload.get("world") or payload.get("worldName") or "").strip())
    elif mode == "command":
        out = send_rcon_command(
            str(payload.get("command") or ""),
            host=payload.get("host") or None,
            port=int(payload["port"]) if payload.get("port") else None,
        )
    else:
        out = {"ok": False, "error": f"Unknown mode: {mode}"}
    print(json.dumps(out))


if __name__ == "__main__":
    _cli_main()
