# AuraPilot 4.0 — Liquid Glass Edition (macOS & Windows)

Zero-API, cross-platform desktop control engine with an Apple **Liquid Glass** UI, **curved-corner perimeter ring**, **10×10 Precision Grid clicking**, **3× Zoom-Verify reticle crops**, **local Workflow Macro Recorder**, **26 MCP tools**, and universal browser AI support (**macOS & Windows 10/11**).

## One-File Setup (Mac & Windows)

- **Universal (any OS):** download [`install.py`](./install.py) and run `python3 install.py` (Mac) or `python install.py` (Windows).
- **macOS 1-click:** double-click [`Setup-AuraPilot.command`](./Setup-AuraPilot.command).
- **Windows 1-click:** double-click [`Setup-AuraPilot.bat`](./Setup-AuraPilot.bat).
- **Chrome Extension zip:** [`downloads/aurapilot-bridge-v2.0.zip`](./downloads/aurapilot-bridge-v2.0.zip).
- **Website:** [`index.html`](./index.html) (ready for GitHub Pages from `main /` root).

## What’s New in 4.0

- **Zero-API Default:** Chrome Extension **AuraPilot Bridge v2.0.0** no longer pushes API keys — use instant `<10ms` local reflexes, **local Macro Recorder** (`● Record` / `Play`), **free browser AI chats** (Gemini, Claude, ChatGPT, Grok, DeepSeek, Perplexity), and **AI Studio Live Share**. Real-time WebSocket streaming (`live.html`) remains neatly available under **Optional → API Stream (Opt.)**.
- **Precision Clicking Overhaul (Fixes Mis-Clicking):**
  - Fixed multi-display `nx/ny` bug in `InputController.swift` (now locks to explicit `displayId` or exact last-captured display bounds instead of always clicking Main!).
  - Added **25ms hover settle** before `mouseDown` and disabled random curve drift in precision mode.
  - Added **Per-Monitor DPI Awareness V2** on Windows (`windows/aurapilot_win.py`).
  - Added **`10×10` labeled Precision Grid (`?grid=1`, `A–J / 1–10`)** and **`3×` Zoom-Verify reticle crop (`POST /api/zoom_crop`)** across macOS, Windows, Browser AI chats, and Optional API Stream mode!
- **Curved-Corner Liquid Glass Aura (`GlowOverlay.swift`):** Replaced sharp straight neon bars with a single **GPU-rasterized rounded-rectangle ring** (`cornerRadius: 26pt`), soft translucent **Liquid Blue + ice-white specular inner hairline**, and calm frosted Liquid Glass status pill — zero neon glare, zero FPS drop.
- **Calm Liquid Glass UI Everywhere:** Restyled macOS Studio UI, `/live` Web HUD, Chrome Extension popup/dock/live-panel/optional stream console, and root website `index.html`.
- **Fixed `permissions both` Bug:** Now opens **both** Accessibility and Screen Recording panes; fixed `/health` version string (`4.0.0`); added `X-AuraPilot-Display-Id` / `Bounds` / `Diff` response headers on `/frame.jpg`.

## Safety

- Localhost-only API (`127.0.0.1:47921`) protected by a `0600` random Bearer token (`~/.aurapilot/token`).
- Global Emergency Stop: **`Control + Option + Command + Escape`** (macOS) / **`Ctrl + Alt + Shift + Esc`** (Windows).

## License

MIT
