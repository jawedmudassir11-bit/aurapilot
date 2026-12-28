# LumenDesk Stream — Android (`4.4.0` Pro Suite)

Updates **in-place** directly over `4.3.0` (same persistent signing key — zero reinstall, keeps all API keys & settings!).

## What’s New in `4.4.0`
1. **Vision & Reliability:**
   - **On-Device ML Kit OCR (`ocr_scan`, `click_ocr_text`):** Zero-API offline text detection inside games, WebViews, images, and PDFs (plus automatic fallback inside `click_node`).
   - **Self-Healing Tap Loop:** After 2 misses (`uiChanged: false`), runs `540×540` `zoom_crop` → asks `gemini-4-carbon` for corrected `(nx, ny)` → retries cleanly.
   - **Live AI Vision Preview Window:** Thumbnail inside the app showing the exact Set-of-Mark + magenta crosshair frame sent to Gemini.
2. **Smarter Automation & Safety:**
   - **Privacy Shield:** Auto-pauses video frames & hides the ring on banking, UPI/payment, and password-manager apps (+ custom keyword list).
   - **Offline `<20ms` Voice Reflexes:** Instant local actions on `"Hey Lumen"` with TTS confirmation (`flashlight on/off`, `volume 80`, `brightness max`, `next song`, `battery`, `open Camera`) — zero Gemini Live call needed!
   - **Notification Reader & Quick Reply:** Optional `NotificationListenerService` keeps up to 25 recent notifications in RAM with hands-free `RemoteInput` reply.
   - **Local Macro Recorder & App Memory:** `save_macro`, `run_macro`, `list_macros`, `remember_note`, `get_app_memory`.
3. **Pro Gaming Suite (Fair Play — Zero Cheats/Aimbots):**
   - **5 Pre-Loaded Playbooks + Per-Game Calibration:** **Minecraft**, **Roblox**, **Geometry Dash** (practice/timing coach), **Candy Crush** (Match-3 combo solver/priority), and **Call of Duty Mobile** (HUD/sensitivity/Gunsmith/rotation coach only — zero ranked automation or anti-cheat bypass).
   - **Smooth `continueStroke` Virtual Joystick (`hold_joystick`)** + optional **Shizuku** detection badge.
4. **Performance & Diagnostics:**
   - **Adaptive Thermal & Battery Guard** (`PowerManager` thermal status + battery `<20%` auto-throttle).
   - **1-Tap API Key Pool Latency Tester** (parallel RTT test, flags dead keys, sorts fastest key first).
   - **45 Native Android Tools** + fixed `Setup-LumenDesk.bat` line 16 quoting bug for Windows!

## Direct Download
- https://github.com/jawedmudassir11-bit/aurapilot/releases/download/android-v4.4.0/LumenDesk-Stream-v4.4.0.apk
