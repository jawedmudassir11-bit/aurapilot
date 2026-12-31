# LumenDesk 7.1 — Direct Minecraft Bridge + Dual-Brain Precision (1,350 Real Tools + FIDE Chess Arena)

<p align="center"><img src="assets/social-preview.png" alt="LumenDesk 7.1 — Direct Minecraft &amp; Dual-Brain AI Control Engine" width="100%" /></p>

Cross-platform AI desktop & mobile control engine featuring **Direct Minecraft Integration (`lumendesk_mc_pack` Java Datapack for `1.20`/`1.21+` + `<5ms` Local Source RCON TCP client + distilled survival guide & controls chart)**, **Dual-Brain Reasoning (`deep_think_plan`: Live voice + `gemini-4-carbon` / `2.5-pro` / `2.5-flash` Planner)**, **OS Set-of-Mark `#1..#48` overlays**, **Closed-Loop `smart_click` Self-Heal**, **FIDE Chess Arena (`E.I.01` + Master Alpha-Beta + Chess960)**, **1,350 real tools across 45 packs**, Clickable All-Tools Explorer, and Hard Banking/UPI Lock!

**Website & Direct Downloads:** https://jawedmudassir11-bit.github.io/aurapilot/

---

## Downloads
| Platform | File | Notes |
|---|---|---|
| **Windows 10/11 (Recommended)** | [`LumenDesk-Windows-v7.1.0-Portable.zip`](https://github.com/jawedmudassir11-bit/aurapilot/releases/download/desktop-v7.1.0/LumenDesk-Windows-v7.1.0-Portable.zip) | Unzip & run — **Direct Minecraft Datapack/RCON + Dual-Brain + FIDE Chess + 1,350 Tools** |
| **Windows 10/11 (Single EXE)** | [`LumenDesk-Windows-v7.1.0.exe`](https://github.com/jawedmudassir11-bit/aurapilot/releases/download/desktop-v7.1.0/LumenDesk-Windows-v7.1.0.exe) | Crash-safe, CI smoke-tested, `openpyxl` + `python-docx` + `python-pptx` bundled |
| **macOS 14+ (Universal)** | [`LumenDesk-macOS-v7.1.0-Universal.dmg`](https://github.com/jawedmudassir11-bit/aurapilot/releases/download/macos-v7.1.0/LumenDesk-macOS-v7.1.0-Universal.dmg) | Apple Silicon (M1–M4) + Intel, **Direct Minecraft Datapack/RCON + `AXUIElement` SoM + 1,350 Tools** |
| **Android 8–15 (APK — Install!)** | [`LumenDesk-Stream-v6.3.0.apk`](https://github.com/jawedmudassir11-bit/aurapilot/releases/download/android-v6.3.0/LumenDesk-Stream-v6.3.0.apk) | Signed APK — **74 schemas → 172 reachable actions, Dual-Brain `deep_think_plan`, Bank-Proof Fortress** |
| **Android Play Bundle (AAB)** | [`LumenDesk-Stream-v6.3.0.aab`](https://github.com/jawedmudassir11-bit/aurapilot/releases/download/android-v6.3.0/LumenDesk-Stream-v6.3.0.aab) | For Google Play Console **only** (cannot be opened directly on a phone — install the `.apk`!) |
| **Chrome / Brave / Arc / Edge** | [`downloads/lumendesk-bridge-v7.1.zip`](./downloads/lumendesk-bridge-v7.1.zip) | Manifest V3 — **44 schemas + Direct MC Datapack/RCON + FIDE Chess Arena + Dual-Brain + Explorer** |
| **Minecraft Direct Setup** | [`minecraft-bridge/README.md`](./minecraft-bridge/README.md) | 3 instant integrations (Drop-In Datapack, Local RCON `<5ms`, Baritone/Mineflayer notes) |
| **iOS 17+ Companion** | [`ios/`](./ios/README.md) · [`ios-v5.0.0` IPA](https://github.com/jawedmudassir11-bit/aurapilot/releases/download/ios-v5.0.0/LumenDesk-Stream-iOS-v5.0.0-unsigned.ipa) | SwiftUI source, single-engine `AVAudioEngine` AEC, `AppIntents`, AltStore feed |

---

## Every Feature — Complete Breakdown

### 1. Precision Vision & Screen Control
- **4K 60 FPS Local Capture Ring Buffer** (`SCStream` on macOS with `6s` idle auto-sleep, `MediaProjection` on Android up to `native4k`, DPI-aware `mss` on Windows) — keeps live previews silky smooth while keeping Gemini Live cloud ingestion cleanly motion-gated (`~1–2 FPS` API limit).
- **10×10 Precision Coordinate Grid** (`0.1..0.9` cyan dividers, `A·0.05..J·0.95` centers) with `displayId` multi-monitor locking & dynamic rotation rebuild on Android.
- **Set-of-Mark `#IDs` (Android):** Up to 60 numbered interactive pills drawn onto the exact physical pixels (`maximumWindowMetrics`).
- **On-Device Offline OCR (Zero API):** **Google ML Kit Latin OCR** on Android (`ocr_scan`, `click_ocr_text`, automatic fallback in `click_node`) and **Apple Vision OCR** on macOS/iOS (`/api/ocr`).
- **3× Sub-Pixel Zoom-Verify & Post-Click Proof:** `540×540` magnified reticle crops with `0.02` coordinate ticks, magenta post-click crosshairs, and pixel `changedPct` verification.
- **Self-Healing Tap Loop (Android):** After 2 no-change taps, automatically captures a zoomed crop, asks `gemini-4-carbon` for corrected `(nx, ny)`, and retries once.
- **Live AI Vision Preview Window:** In-app thumbnail showing the exact marked frame Gemini received.
- **2×2 Temporal Motion Strip (`get_motion_strip` / `/api/motion_strip`):** Stitches the last 4 frames (`t-3..NOW`) into one image so the AI sees direction, velocity, jumps, falls, and moving hazards in a single call.

### 2. Universal Fair-Play Gaming Engine (Zero Cheats / Zero Aimbots)
- **8 Universal Genre Brains:** Sandbox & Survival (Minecraft, Terraria, Stardew), Match-3 & Puzzle (Candy Crush, Royal Match, 2048), Turn-Based & Strategy (Chess, Civ, Slay the Spire), Obby & Platformer (Roblox), Tycoon/Sim/Idle, Single-Player Action/ARPG, Racing Coach, and Rhythm Coach (Geometry Dash).
- **5 Pre-Loaded Android Playbooks + Per-Game Calibration:** Minecraft, Roblox, Geometry Dash (practice/rhythm coaching), Candy Crush, and Call of Duty Mobile (**strictly fair-play HUD/sensitivity/Gunsmith/rotation coaching — zero aimbots, recoil macros, ranked automation, or anti-cheat bypass**).
- **Auto-Detect Match-3 Board Bounds & Zero-API Solver (`Match3Solver.kt`):** Finds candy/gem grid bounds automatically across aspect ratios and mathematically scores `5-match (Color Bomb) > L/T (Wrapped) > 4-match (Striped) > bottom cascade 3-matches` in `<5ms`.
- **Auto-Map Any Unknown Game (`auto_map_game`):** Uses OCR + `gemini-4-carbon` to discover controls & HUD regions.
- **HUD Telemetry Reader (`save_hud_region`, `read_hud_telemetry`):** Reads exact live numbers via OCR and HP/mana/stamina `%` via HSV color-bar scanning.
- **Local `<15ms` Reflex Watchers (`add_reflex_watcher`):** Zero-API threshold rules (e.g., `hp < 30% → alert`) with cooldown protection.
- **Continuous Human-Like Input:** `hold_joystick` (`continueStroke`), simultaneous 3-finger `multi_finger_game` (move + look + action tap), `long_press`, `rapid_tap`, `pinch`, and `minecraft_command`.
- **Self-Learning Death Replay (`analyze_death_replay`):** Analyzes the last 4 frames before a loss and saves one concise lesson into local game memory.
- **Shareable Playbook Gallery:** [`playbooks/gallery.json`](./playbooks/gallery.json) (JSON validated, zero executable code).

### 3. Security, Privacy & Trust
- **Localhost-Only & Token Auth:** Binds `127.0.0.1:47921` with a `0600` Bearer token (`~/.lumendesk/token`).
- **Privacy Shield (Android, macOS, Windows):** Auto-pauses capture and hides overlays on banking, UPI/payment, and password-manager apps (+ custom keywords on Android).
- **CoreImage Privacy Auto-Blur (macOS):** Blurs OCR-detected emails, API keys, and sensitive lines before sharing clips.
- **AES-256-GCM Encrypted Local Memory (Android):** Backed by `AndroidKeyStore`, searchable via `search_encrypted_memory`, wipeable per app (`forget_app_memory`).
- **Per-AI Permission Scopes:** `full`, `read_only`, `no_messaging` / `no_terminal`, `chrome_only`, `gaming_only`.
- **Safety Confirmation Gate:** Blocks risky/irreversible actions (payments, UPI, deletes, uninstalls, external messages/calls) unless explicitly confirmed.
- **Audit Log & 20-Step Visual Replay Timeline:** Track every action, permission decision, and pixel diff.
- **Global Kill Switches:** `⌃⌥⌘⎋` (macOS) · `Ctrl+Alt+Shift+Esc` (Windows) · Floating Pill Stop (Android).
- **Verifiable Checksums:** `SHA256SUMS-android.txt` (APK + AAB), `SHA256SUMS-windows.txt` (EXE + Portable ZIP), `SHA256SUMS-macos.txt` (Universal DMG).

### 4. Voice, Automation, AI Models & Ecosystem
- **Unlimited API Key Pool + 1-Tap Latency Tester:** Bulk paste keys, auto-failover on `429`/quota, parallel RTT benchmark, and fastest-first sorting (Android, macOS, iOS).
- **Dual-Model Brain & Cost-Aware Router:** `models/gemini-live-1` paired with `gemini-4-carbon` / `gemini-4-neon` / `gemini-helium` / `gemini-4-hydrogen` (+ custom model IDs), estimated spend tracker (`get_cost_report`), and **local Ollama offline AI probe** (`/api/ollama`).
- **Loud Stereo Voice (`USAGE_MEDIA` + `+11 dB` Boost) & Separate `0%–150%` Volume Slider (Android)** + **Context-Aware Voice Style** (`balanced`, `gaming`, `study`).
- **`"Hey Lumen"` Wake Word + `<20ms` Offline Voice Reflexes (English + Hindi/Hinglish):** `"flashlight on/chalu karo"`, `"volume 80 kar do"`, `"brightness kam karo"`, `"agla gana"`, `"battery"`, `"ghar jao"`, `"piche jao"`, `"open Camera"`.
- **`"Watch Me Once"` OCR-Anchor Demo Recorder** (survives window moves/resizes!), **Local Macro Recorder**, **Notification Reader & Quick Reply** (RAM-only), **Live On-Screen Translator**, **Auto QA Pass/Fail Runner**, **Thermal & Battery Guard**, and **Device Controls** (volume, brightness, flashlight, media, timers, alarms, URLs, dialer).
- **Multi-Device Sync, NFC & Hardware Triggers:** Opt-in loopback/USB `adb forward` sync (`port 47922`), QR pairing metadata (`/api/pair_info`), Multi-Device Task Queue (`/api/tasks`), NFC desk-tag modes (`lumendesk://mode/work|gaming|study`), and [`docs/HARDWARE_TRIGGERS.md`](./docs/HARDWARE_TRIGGERS.md).
- **Package Feeds & Auto-Updaters:** Built-in in-app updaters (`android-version.json`, `desktop-version.json`, `ios-version.json`), Homebrew cask ([`packaging/lumendesk.rb`](./packaging/lumendesk.rb)), WinGet ([`packaging/winget-lumendesk.yaml`](./packaging/winget-lumendesk.yaml)), Obtainium ([`obtainium.json`](./obtainium.json)), and AltStore ([`altstore-source.json`](./altstore-source.json)).

### 5. What’s Fixed in Windows `5.1.0`
- Fixed `sys.stdout`/`sys.stderr = None` crash inside PyInstaller `--noconsole` (logs safely to `%USERPROFILE%\.lumendesk\windows.log`).
- Fixed 64-bit Win32 `HWND` truncation (`GetWindowLongPtrW` / `SetWindowLongPtrW`); overlay is now opt-in (`--overlay`).
- Added `--collect-all mss --collect-all PIL` and explicit hidden imports to eliminate missing DLL/module load errors.
- Added single-instance detection, port auto-fallback (`47921–47926`), server-ready `/health` wait before opening browser, native `MessageBoxW` error reporting, **live CI `/health` smoke test**, **instant-launch Portable ZIP**, and a full **Interactive Liquid Glass Studio** (live click viewport, reflex bar, Privacy Shield, Safety Gate, Scopes, Voice Style, Ollama probe, Audit/Timeline viewer).

---

## Honest Platform Limits
- **Windows SmartScreen / macOS Gatekeeper:** Until commercial EV / Apple Developer ID signing certs are configured, unsigned desktop binaries show a one-time warning (*More info → Run anyway* on Windows; *Right-click → Open* on macOS).
- **iOS Touch Sandbox:** Apple forbids third-party apps from injecting taps/swipes into other apps; iOS focuses on Live Coaching, Vision OCR, Genre Strategy, `AVAudioEngine` voice, `AppIntents`, ReplayKit handler, and Mac/Windows Remote Control.
- **Gemini Live Cloud FPS:** Local preview buffers run up to 4K 60 FPS; Gemini Live's cloud WebSocket itself ingests ~1–2 FPS max.

## License
MIT
