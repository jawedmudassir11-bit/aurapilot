# LumenDesk 4.2 — 60 FPS Precision AI Desktop Control (macOS & Windows)

<p align="center"><img src="assets/lumendesk-logo.svg" alt="LumenDesk" width="380" /></p>

Zero-API desktop control engine for **macOS** & **Windows 10/11** featuring a persistent **60 FPS hardware `SCStream` viewport** (auto-sleeps when idle so zero thermal throttling), exact **10×10 Precision Grid** (`0.1..0.9` dividers + `0.05..0.95` centers), **3× Zoom-Verify + Post-Click crosshair verification**, **always-on curved blue ring during viewing/control**, **Minecraft Pro Mode**, **AudioWorklet** live streaming, **26 MCP tools**, and one-file universal setup.

**Website & Downloads:** https://jawedmudassir11-bit.github.io/aurapilot/

## One-File Setup
- **macOS:** [`Setup-LumenDesk.command`](./Setup-LumenDesk.command)
- **Windows:** [`Setup-LumenDesk.bat`](./Setup-LumenDesk.bat)
- **Universal:** [`install.py`](./install.py) (`python3 install.py` / `python install.py`)
- **Chrome Extension:** [`downloads/lumendesk-bridge-v4.2.zip`](./downloads/lumendesk-bridge-v4.2.zip)
- **Android Stream (API Key, No Root):** [`android/`](./android/README.md) — built automatically via GitHub Actions (**Build LumenDesk Stream Android APK**)

## What’s New in 4.2
- **60 FPS Hardware `SCStream` Ring Buffer:** Persistent ScreenCaptureKit capture serves local preview frames in milliseconds without per-frame IPC churn — automatically sleeps after `6s` idle for cool thermals.
- **Dead-Center Precision Clicking:** Eliminated banker's rounding drift on grid labels (`0.1..0.9` dividers, `A·0.05..J·0.95` centers), plus automatic post-click magenta crosshair verification (`verify: true`) pushed straight back into Stream vision.
- **Always-On Active Ring Glow:** Curved LumenDesk blue perimeter ring gently illuminates whenever AI, Stream, Live Viewport, or MCP actively views or controls your screen.
- **Minecraft Pro Mode (Stream Settings):** Survival tactics, crafting/hotbar shortcuts, direct `/` slash commands without Escape, exact `/fill`/`/setblock`/`/tp`/`/time`/`/weather`/`/give` syntax, and smooth game look/holds.
- **Motion-Gated AI Stream & Zero-API Quick Share:** Decouples 60 FPS local preview from motion-gated 1–2 FPS Gemini Live ingestion (honest API limit), with 1-click **Copy 10×10 Grid** & **AI Studio Share** for free chats.
- **Works Everywhere:** Antigravity, Claude Code, Codex, Cursor, Gemini, ChatGPT, Claude, Grok, DeepSeek, Perplexity, and custom APIs.

## Safety
Localhost-only (`127.0.0.1:47921`), `0600` Bearer token (`~/.lumendesk/token`), Kill Switch `⌃⌥⌘⎋` (Mac) / `Ctrl+Alt+Shift+Esc` (Win).

## License
MIT
