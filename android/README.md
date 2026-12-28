# LumenDesk Stream — Android (`4.2.0` Dual-Model Pixel-Perfect Edition)

Standalone **Gemini Live Stream** app for **Android 8.0–15** (**no root, no PC required**) — combining an **unlimited API key pool**, a **dual-model reasoning brain**, **4-layer pixel-perfect targeting**, and **23 native Android tools**.

## Highlights
- **Unlimited API Key Pool (Auto-Failover):** Bulk-paste as many Google AI Studio keys as you own (stored locally on-device with `allowBackup="false"`, always masked in UI/logs). Tracks `READY` / `COOLDOWN` / `INVALID` per key, auto-switches on HTTP `429` / `503` / quota / WS `1008`/`1011` while keeping screen capture alive, plus a manual **Switch Key** button and **Reset Key Health**.
- **Dual-Model Brain + Full Model Switcher:**
  - **Live Model:** `models/gemini-live-1` (default) · `models/gemini-4-live` · **custom model ID**
  - **Deep Planner Model:** `gemini-4-carbon` (strongest frontier reasoning, default) · `gemini-4-neon` · `gemini-helium` · `gemini-4-hydrogen` · **custom model ID**
  - Automatic `deep_think_plan(goal)` tool + on-screen ✨ button sends the Set-of-Mark screenshot + UI node table to the frontier planner (`v1beta/interactions` with `:generateContent` fallback) and hands the exact step-by-step plan back to Live!
- **Pixel-Perfect 4-Layer Targeting:**
  1. **Set-of-Mark (`#1..#48`)** exact `AccessibilityNodeInfo` bounding boxes (`click_mark(id)`).
  2. **True 1:1 full physical screen pixels** (`maximumWindowMetrics` / `getRealMetrics` — zero notch/navbar offset).
  3. **`500×500` `3×` magnified crop** with `0.02` coordinate ruler ticks (`zoom_crop`).
  4. **Post-click magenta crosshair + `changedPct` / `uiChanged` verification** + animated live cyan tap ripples.
- **23 Native Android Tools:** `get_screen_state`, `click_mark`, `click_node`, `tap`, `double_tap`, `long_press`, `swipe`, `pinch`, `multi_touch_move` (2-finger Minecraft joystick + look!), `scroll`, `scroll_until_found`, `wait_for_text`, `batch_actions`, `zoom_crop`, `type_text`, `global_action`, `open_app`, `copy_text`, `wait`, `set_ring`, `minecraft_command`, `deep_think_plan`, and `stop_stream`.

## Download & Install
- **Direct APK:** https://github.com/jawedmudassir11-bit/aurapilot/releases/download/android-v4.2.0/LumenDesk-Stream-v4.2.0.apk (also linked from the website)
- Built automatically by GitHub Actions (**Build LumenDesk Stream Android APK**).
- *Android 13–15 sideload tip:* if Accessibility shows **"Restricted setting"**, open **App Info → ⋮ → Allow restricted settings** once.
- *(Note: `FLAG_SECURE` screens such as banking/password apps and DRM video render black by Android OS security design.)*
