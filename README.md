# AuraPilot

A standalone native macOS **AI computer-use engine** with live screen vision, smooth mouse & keyboard control, an animated electric-blue screen border aura, a real-time web dashboard, a CLI, and a zero-dependency **MCP server** for direct AI agent integration.

## Features

- **Electric-Blue Screen Border Aura** (`GlowOverlay.swift`): Click-through, multi-monitor `CoreAnimation` conic sweeping electric-blue border, feathered inward edge glow, corner blooms, expanding click ripples, fading blue cursor trail, and a frosted floating status pill whenever an AI agent controls your Mac.
- **Live Screen Vision** (`ScreenCapturer.swift`): Native `ScreenCaptureKit` capture for fast single-shot PNG/JPEG vision snapshots with exact Retina coordinate mapping (`bounds`, `imageWidth`, `imageHeight`, `scaleX`, `scaleY`) and a live MJPEG web preview dashboard (`http://127.0.0.1:47921/live?token=...`).
- **Human-Grade Mouse & Keyboard Control** (`InputController.swift`): Cubic Bézier curved mouse paths, left/right/middle clicks, double/triple clicks, drags, smooth pixel scrolling, full Unicode typing with humanized cadence, hotkeys, app launching, and active-app inspection.
- **Native MCP Server** (`mcp/aurapilot_mcp.py`): Zero-dependency Python stdio MCP server exposing 14 `aurapilot_*` tools ready to plug into Antigravity or any MCP host.
- **Local-First Security & Kill Switch**:
  - Binds strictly to `127.0.0.1` (`47921` by default).
  - Protected with a cryptographically random token saved to `~/.aurapilot/token` (`0600`).
  - Global kill switch hotkey: **`Control + Option + Command + Escape`** (or **`Control + Option + Command + S`**) pauses control immediately.

## Architecture

```mermaid
flowchart LR
    AI["AI Agent (Antigravity / MCP Host)"] -->|stdio JSON-RPC| MCP["mcp/aurapilot_mcp.py"]
    CLI["bin/aurapilot CLI"] -->|Bearer HTTP| API["AuraPilot.app (127.0.0.1:47921)"]
    Browser["Live View Browser HUD"] -->|MJPEG + REST| API
    MCP -->|Bearer HTTP| API
    API --> Input["InputController (CGEvent)"]
    API --> Screen["ScreenCapturer (ScreenCaptureKit)"]
    API --> Aura["GlowOverlayManager (CoreAnimation)"]
    Hotkey["Carbon Global Hotkey"] -->|Emergency Stop| API
```

## Quick Start

### 1. Build & Launch

```bash
./build.sh
open ./AuraPilot.app
```

### 2. Grant macOS Permissions

Click the **AuraPilot** icon in the macOS menu bar (or run `./bin/aurapilot permissions both`) and enable **AuraPilot.app** in:

1. **System Settings → Privacy & Security → Accessibility** (mouse & keyboard control)
2. **System Settings → Privacy & Security → Screen Recording** (live view & screenshots)

### 3. Connect to Antigravity (MCP)

```bash
python3 ./scripts/connect_antigravity.py
```

Restart or reload MCP servers in Antigravity to expose all 14 `aurapilot_*` tools directly to the agent.

### 4. Manual MCP Config Snippet

```json
{
  "mcpServers": {
    "aurapilot": {
      "command": "/usr/bin/python3",
      "args": ["/absolute/path/to/aurapilot/mcp/aurapilot_mcp.py"]
    }
  }
}
```

## CLI Usage

```bash
./bin/aurapilot status
./bin/aurapilot live-url
./bin/aurapilot glow on
./bin/aurapilot glow off
./bin/aurapilot screenshot -o screen.jpg
./bin/aurapilot move 640 400 --duration 0.45
./bin/aurapilot click 640 400
./bin/aurapilot type "Hello from AuraPilot!"
./bin/aurapilot key n --mods cmd
./bin/aurapilot open-app Journal
./bin/aurapilot pause
./bin/aurapilot resume
```

## Live Demo

```bash
python3 ./tests/journal_demo.py --sweep-only   # blue aura + figure-eight mouse sweep + open Journal
python3 ./tests/journal_demo.py --type-now     # full demo: sweep + open Journal + Cmd+N + type thoughts
```

## MCP Tools

| Tool | Purpose |
| --- | --- |
| `aurapilot_status` | Permissions, display geometry, cursor coordinates, glow state, frontmost app, action log |
| `aurapilot_active_app` | Frontmost macOS application name, bundle ID, and PID |
| `aurapilot_screenshot` | Live screen image + exact Quartz coordinate mapping |
| `aurapilot_move` | Smooth Bézier mouse movement with fading blue cursor trail |
| `aurapilot_click` | Left/right/middle single, double, or triple click with expanding blue ripple |
| `aurapilot_drag` | Smooth drag-and-drop |
| `aurapilot_scroll` | Smooth pixel scrolling |
| `aurapilot_type` | Full Unicode typing with humanized cadence |
| `aurapilot_key` | Single key or hotkey chord (`cmd`, `shift`, `opt`, `ctrl`, `fn`) |
| `aurapilot_open_app` | Launch or focus any macOS app |
| `aurapilot_session` | Hold the electric-blue aura active across a multi-step task |
| `aurapilot_glow` | Preview glow or toggle badge / trail / ripples / intensity |
| `aurapilot_pause` | Emergency stop |
| `aurapilot_resume` | Resume control |

## License

MIT
