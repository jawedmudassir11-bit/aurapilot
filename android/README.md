# LumenDesk Stream — Android (`4.3.0` Liquid Glass Edition)

Standalone **Gemini Live Stream** app for **Android 8.0–15** (**no root, no PC required**) — persistently signed so **every update from `4.3.0` onward installs in-place** inside the app without uninstalling!

## What’s New in `4.3.0`
- **Apple-Style Liquid Glass UI:** Layered obsidian frost backdrop, specular highlight rims, pulsing Lumen orb, and uncluttered collapsible Settings.
- **Loud Speaker + Separate Voice Volume Slider:** Switched audio output to `USAGE_MEDIA` + `LoudnessEnhancer` (`+11 dB` toggle) + independent `0%–150%` software slider with smooth `tanh` limiter.
- **Hands-Free Wake Word ("Hey Lumen" / "Lumen"):** On-device `SpeechRecognizer` loop (zero API cost while waiting) that wakes the app and triggers live view (or resumes instantly from Standby!). *Note: Android 14+ requires screen-capture consent once per session when cold-starting from background.*
- **Rotation-Fixed Pixel Clicking & Game Multi-Click:** Dynamically recreates `VirtualDisplay` + `ImageReader` on portrait/landscape changes, `0.5px` / `68ms` taps so games never drop synthetic input, `rapid_tap` multi-clicking, tighter `10px` Set-of-Mark icon dedup (up to `#60` marks), and `280ms` post-click verify settle.
- **4K Native Capture Buffer:** `720p / 1080p / 1440p / Native 4K` local capture buffer for razor-sharp `540×540` `3×` zoom crops *(decoupled from motion-gated 1–2 FPS AI WebSocket streaming per Gemini Live API limits)*.
- **Live Typing HUD:** Focuses the soft keyboard visibly and types character-by-character with a floating keystroke glass pill above the keyboard.
- **34 Native Tools ("Do Everything"):** adds `set_volume`, `set_brightness`, `set_flashlight`, `media_control`, `open_settings_panel`, `set_timer`, `set_alarm`, `open_url`, `dial_number`, `device_status`, and `rapid_tap` on top of Set-of-Mark `#IDs`, multi-touch, `minecraft_command`, and `deep_think_plan` (`gemini-4-carbon`).
- **In-App Auto-Updater:** Checks `android-version.json` on GitHub Pages, downloads the `.apk` with live progress, and launches in-place `PackageInstaller` keeping all API keys & settings intact.

## Direct Download
- https://github.com/jawedmudassir11-bit/aurapilot/releases/download/android-v4.3.0/LumenDesk-Stream-v4.3.0.apk
- *One-time upgrade note:* if moving from `4.2.0` to `4.3.0`, reinstall once to switch to the persistent signing certificate; every update after `4.3.0` updates in-place!
