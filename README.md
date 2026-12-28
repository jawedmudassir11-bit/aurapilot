# AuraPilot 2.0 — Studio Edition

A native macOS **AI computer-use, gaming, voice, audio, and automation engine** with a full **SwiftUI Studio UI**, multi-monitor customizable **animated aura border**, real-time **ScreenCaptureKit** vision + motion diffing, **Game Mode** low-latency raw input, **Voice Control & TTS**, **App/Window Management**, web live HUD, CLI, and a **24-tool MCP server**.

## What's New in 2.0

- **Full Native SwiftUI Studio (`AuraPilot Studio`)**:
  - **Overview**: Live orb, telemetry, quick toggles, permissions pills, and recent activity feed.
  - **Aura Studio**: 6 theme presets (`Electric Blue`, `Cyber Cyan`, `Aurora Violet`, `Stealth Emerald`, `Solar Amber`, `Crimson Turbo`) + custom color pickers, live sliders (intensity, thickness, glow depth, orbit speed, corner radius, fade hold time), status pill / cursor trail / click ripples / multi-display / audio-reactive aura / sound FX toggles.
  - **Live View**: Native embedded live screen feed with display switcher, FPS slider, and motion diff indicator.
  - **Game Mode**: Held-keys live matrix (`W A S D`, `SHIFT`, `SPACE`, `E`, `Q`, `F`), relative mouse sensitivity, raw key-hold / burst-click tests, safety **Release All Keys**, and built-in **Aura Reflex Arena** playable target mini-game.
  - **Voice & Audio**: Microphone speech recognition (`SFSpeechRecognizer`), wake phrase, custom voice command rules, live mic level meter, TTS voice output (`AVSpeechSynthesizer`), and `ScreenCaptureKit` system audio VU monitoring + audio-reactive aura pulse.
  - **Work & Apps**: Running apps manager (Focus / Hide / Quit), visible windows inspector with screen bounds, app launcher, clipboard read/write, and one-click workflow macros.
  - **Safety & MCP**: All 4 macOS permission statuses with direct Settings links, kill-switch docs, and one-click MCP config copy.
- **Game Mode Input Engine (`GameEngine.swift`)**: `key_down`, `key_up`, `key_hold`, simultaneous `key_combo`, relative camera deltas (`mouse_rel`), `rapid_click`, and chained `sequence` macros — with automatic key release on emergency stop (`⌃⌥⌘⎋`).
- **24 Native MCP Tools (`mcp/aurapilot_mcp.py`)**: Full vision, input, gaming, voice, windows, apps, clipboard, and live UI customization exposed directly over stdio JSON-RPC.

## Quick Start

```bash
./build.sh
open ./AuraPilot.app
```

Connect to Antigravity:

```bash
python3 ./scripts/connect_antigravity.py
```

## Permissions

Grant **AuraPilot.app** access in **System Settings → Privacy & Security** for the capabilities you use:
- **Accessibility** — mouse, keyboard, and Game Mode controls
- **Screen & System Audio Recording** — live vision, screenshots, motion diff, and audio-reactive aura
- **Microphone** & **Speech Recognition** — optional Voice Control

## Safety

- Localhost-only HTTP API (`127.0.0.1:47921`) with random `0600` Bearer token (`~/.aurapilot/token`).
- Global kill switch: **`Control + Option + Command + Escape`** (or **`Control + Option + Command + S`**) immediately halts control and releases every held Game Mode key.

## License

MIT
