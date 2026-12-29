# LumenDesk 5.1 — Ready-to-Paste Launch Kit

All drafts below stay **100% honest** about current platform limits (unsigned Gatekeeper/SmartScreen warnings, iOS touch sandbox, Gemini Live `1–2 FPS` cloud cap, and fair-play gaming boundaries). Swap `<CLIP_URL>` with a 20–35s demo recording before posting!

---

## 1. Hacker News (`Show HN`)
**Title:** `Show HN: LumenDesk – Open-source AI control for Windows, Mac, and Android (no root)`

**Body:**
> I built LumenDesk because raw cloud LLMs are too slow and inaccurate for real UI control and games.
>
> Key engineering choices:
> - **Decouple preview from cloud vision:** Local capture runs up to 4K/60 FPS (`SCStream` on macOS with 6s idle auto-sleep, `MediaProjection` on Android, DPI-aware `mss` on Windows), while Gemini Live's WebSocket only ingests ~1–2 FPS.
> - **2×2 temporal Motion Strip:** Stitches the last 4 frames (`t-3..NOW`) into one image so the model can see velocity, jumps, and direction without extra API calls.
> - **Hybrid zero-API targeting:** 10×10 Precision Grid + Set-of-Mark `#IDs` + offline ML Kit / Apple Vision OCR fallback + `3×` ruler zoom-crop + post-click diff check (self-healing retry on Android after 2 misses).
> - **Fair-play gaming engine:** 8 universal genre brains, an auto-bounds HSV Match-3 solver (`<5ms`, zero API), HUD telemetry readers, and `<15ms` threshold watchers. Zero aimbots, memory reading, or competitive PvP automation.
> - **Local-first safety:** Loopback-only (`127.0.0.1:47921`) Bearer token, Privacy Shield auto-pause on banking/password apps, per-AI permission scopes, AES-256-GCM encrypted Android memory, and SHA-256 checksums.
>
> Honest caveats: Desktop binaries are currently unsigned (SmartScreen/Gatekeeper prompt on first launch); iOS blocks third-party cross-app touch injection, so iOS ships as a coaching/OCR/remote companion.
>
> Repo & downloads: https://jawedmudassir11-bit.github.io/aurapilot/ · https://github.com/jawedmudassir11-bit/aurapilot

---

## 2. Reddit Posts

### `r/androidapps`
**Title:** `I built LumenDesk 5.1 – free, open-source AI screen control for Android (no root, ML Kit OCR, Privacy Shield, Hindi/English reflexes)`
> Highlights: 63 native tools, offline ML Kit OCR for games/WebViews/PDFs, `"Hey Lumen"` `<20ms` offline reflexes in English + Hindi/Hinglish (*"flashlight chalu karo"*, *"volume 80 kar do"*), AES-256-GCM encrypted memory, Privacy Shield (auto-pauses on banking/UPI/password apps), Notification Reader & Quick Reply, unlimited API key pool with latency sorting, and in-place updates via persistent signing (signed APK + AAB). Requires your own Google AI Studio key. Fair-play only — no cheats/aimbots.
> Download: https://jawedmudassir11-bit.github.io/aurapilot/

### `r/LocalLLaMA`
**Title:** `LumenDesk 5.1 – Open-source Windows/Mac/Android computer-use engine with local Ollama probe, zero-API reflexes, and Privacy Shield`
> Runs free local `<10ms` reflexes, `mss`/`SCStream` capture, Apple Vision/ML Kit OCR, permission scopes (`read_only`, `chrome_only`, `no_terminal`), Safety Confirmation Gate, and an optional local Ollama (`127.0.0.1:11434`) adapter alongside cloud APIs. MIT licensed with SHA-256 checksums on every release.

### `r/opensource` / `r/GeminiAI`
**Title:** `LumenDesk 5.1 – One open-source repo shipping Windows EXE + Portable ZIP, Universal macOS DMG, signed Android APK + AAB, and Chrome extension`
> Built around `models/gemini-live-1` + `gemini-4-carbon` dual-model planning, an unlimited API key pool with automatic `429` failover & RTT sorting, 2×2 Motion Strips, and strict fair-play gaming brains. Full feature breakdown: https://github.com/jawedmudassir11-bit/aurapilot

---

## 3. Product Hunt
- **Tagline (59 chars):** `Open-source AI control for Windows, Mac, Android & browsers`
- **Description:** `Control desktops and Android phones with Liquid Glass UI, offline OCR, 2×2 motion vision, Privacy Shield, Hindi/English reflexes, fair-play gaming brains, and SHA-256 verified downloads.`
- **First Comment:** Mention zero-API local mode, persistent in-place Android updates, real Windows CI `/health` smoke test, fair-play boundary, and honest first-run signing caveat.

---

## 4. X / Twitter Launch Thread (4 Posts)
1. **Hook:** I built **LumenDesk 5.1** — an open-source, Liquid Glass AI control platform across Windows, Mac (Intel + M-series), Android (no root), and Chrome. `<CLIP_URL>`
2. **Vision & Speed:** Cloud live models only see ~1–2 FPS. So we added a 4K60 local buffer, **2×2 temporal Motion Strips**, offline **ML Kit / Vision OCR**, **3× zoom-verify**, and a zero-API **<5ms Match-3 solver**.
3. **Safety First:** Localhost `0600` Bearer token, **Privacy Shield** (auto-pauses on banking/UPI/passwords), **AES-256-GCM** encrypted Android memory, Per-AI permission scopes, Safety Confirmation Gate & published **SHA-256 checksums**.
4. **Links:** Free & MIT licensed. Download Portable Windows ZIP, Universal macOS DMG, signed Android APK + AAB, or Chrome Bridge: https://jawedmudassir11-bit.github.io/aurapilot/

---

## 5. Dev.to / Hashnode Engineering Post Outline
**Title:** `How I Shipped a Signed Android APK + AAB, Universal macOS DMG, and Smoke-Tested Windows EXE from One Repo`
1. Why cloud `1–2 FPS` breaks desktop/game agents (and how Motion Strips + local OCR + reflex loops fix it).
2. Catching a brutal real bug: how one inner `import urllib.request` caused `UnboundLocalError` on every request inside PyInstaller `--noconsole` — and how adding a live CI `/health` smoke test caught it forever.
3. Persistent Android signing in GitHub Actions Secrets so users update in-place (`4.3 → 5.1`) without losing API keys.
4. Universal macOS `arm64 + x86_64` via `swiftc` + `lipo` + `hdiutil`.
5. Honest limits & trust (checksums, Privacy Shield, fair-play line).

---

## 6. Three YouTube Shorts / Reels Scripts (20–30s each)
1. **Hindi/English No-Root Android:**
   - *0–3s:* "Watch my Android phone obey Hindi voice commands with zero root."
   - *3–18s:* Screen-record saying *"Hey Lumen, flashlight chalu karo"* → *"volume 80 kar do"* → *"camera kholo"*. Show Privacy Shield pausing on a banking app.
   - *18–25s:* "Free, open-source, signed APK on GitHub — link in bio!"
2. **Candy Crush `<5ms` Pure Math (No Cheats):**
   - *0–3s:* "Can pure math find the best Candy Crush move faster than a human?"
   - *3–18s:* Show `Match3Solver` auto-detecting board bounds and highlighting a 5-match Color Bomb vs. cascade move — emphasize "zero API cost, zero memory hacks."
   - *18–25s:* "Part of LumenDesk 5.1 — MIT licensed!"
3. **One App Across Mac, Windows & Android:**
   - *0–3s:* "One Liquid Glass app for Mac, Windows, Android, and Chrome."
   - *3–20s:* Quick cuts of Windows Portable Studio clicking live, macOS Universal Studio with 4K preview, and Android 63-tool live view.
   - *20–26s:* "Free download + SHA-256 checksums at the link below."
