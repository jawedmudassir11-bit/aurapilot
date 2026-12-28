# AuraPilot 3.0 — Turbo Reflex Edition

A native macOS **AI computer-use, gaming, instant-voice, audio, and automation engine** with a full **SwiftUI Studio UI**, **zero-FPS-drop electric-blue border aura**, **sub-10ms on-device Voice & Keyboard Reflex Engine**, `ScreenCaptureKit` vision + motion diffing, **Game Mode** raw input, **App/Window Management**, web live HUD, CLI, and a **26-tool MCP server**.

## What's New in 3.0 (Turbo Reflex Edition)

- **Zero-FPS-Drop Border Aura (`GlowOverlay.swift`):** Replaced the heavy rotating 2600px conic layer, offscreen `CAShapeLayer` mask, animated Gaussian `shadowRadius` blur, and `NSVisualEffectView` backdrop blur with **4 GPU-cached edge gradient strips + 4 crisp neon rim bars + a flat translucent `CALayer` pill** (`turboOverlay: true` by default). Keeps Minecraft and fullscreen games smooth while the blue border stays visibly glowing! (Classic rotating conic mode remains toggleable in Aura Studio.)
- **Sub-10ms On-Device Reflex Engine (`ReflexEngine.swift`):** Zero cloud LLM delay — speak or run commands directly on your Mac in **< 10ms** via partial speech results (`shouldReportPartialResults = true`) or `POST /api/reflex` / `aurapilot_reflex`:
  - **Game reflexes:** `walk`, `sprint`, `step forward`, `walk back`, `strafe left/right`, `jump`, `crouch`, `look left/right/up/down`, `turn around`, `mine`, `place`, `hit`, `inventory`, `pause menu`, `stop walking`
  - **Keyboard & work reflexes:** `copy`, `paste`, `cut`, `undo`, `redo`, `save`, `select all`, `new tab`, `close tab`, `spotlight`, `screenshot`, `scroll up/down`, `type <text>`, `open/focus/hide/quit <app>`
  - **Minecraft & Aura reflexes:** `make it day`, `make it night`, `clear weather`, `creative mode`, `aura on/off`, `game mode on/off`, `blue/cyan/purple/green/gold/red theme`
- **3 Voice Modes (`AudioAndVoiceEngine.swift`):**
  - **Reflex (`<10ms`):** instant local command execution from partial speech
  - **Live Dictation:** streams spoken words directly into the focused app as keystrokes
  - **Hybrid:** fires local reflexes instantly and queues complex requests for your AI agent
- **26 MCP Tools (`mcp/aurapilot_mcp.py`):** Adds `aurapilot_reflex` and `aurapilot_voice_mode` alongside vision, mouse, keyboard, Game Mode, voice/TTS, windows, apps, clipboard, and live UI config.
- **Universal Browser AI Chrome Extension ([chrome-extension/](./chrome-extension/), v1.6.0):** Manifest V3 extension (**AuraPilot Bridge**) connecting **Gemini**, **AI Studio**, **ChatGPT**, **Claude**, **Grok**, **DeepSeek**, and **Perplexity** — now featuring a **True Real-Time Gemini Live 1 Stream Console (`live.html`)** (continuous live video WebSocket stream + 2-way voice + direct AuraPilot tool calling, fixing web-chat "screenshot only"), binary `/frame.jpg` zero-flicker **Live Viewport** (popup + resizable draggable `Alt + L` panel with click ripples), client-side motion-diffed **`Watch Live`** (won't overwrite drafts), **10-mode Vision Hub Switcher**, **`AI Studio Live + Mic`** launcher, dynamic running-app picker, inline Run/Skip cards, FIFO sequential queue, auto-retry on transient errors, and smart `PAUSED` / `Resume` controls.
- **Multi-Backend Vision Hub ([vision_hub/](./vision_hub/)):** Zero-dependency standalone Python switcher supporting **10 modes** across `live.html` (`gemini-live-1` WebSocket), `browser_watch`, `aistudio_live`, `reflex` (`<10ms` local), `ollama` (offline), `lmstudio` (offline), `gemini` (free tier REST), `groq`, `openrouter`, `openai`, and `hybrid` auto-router.
- **Persistent Signing Option (`build.sh`):** Pass `AURAPILOT_SIGN_IDENTITY="Your Cert"` to keep macOS TCC permissions intact across future rebuilds.

## Quick Start

```bash
./build.sh
open ./AuraPilot.app
python3 ./scripts/connect_antigravity.py
```

## Safety

- Localhost-only API (`127.0.0.1:47921`) protected by a random `0600` Bearer token (`~/.aurapilot/token`).
- Global kill switch: **`Control + Option + Command + Escape`** (or **`Control + Option + Command + S`**) immediately stops control and releases all held Game Mode keys.

## License

MIT
