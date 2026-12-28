# LumenDesk Stream — Android (`4.2.0` Pixel-Perfect Edition)

Standalone **Gemini Live Stream** app for **Android 8.0–15** (**no root, no PC required**) — built **more precise than the desktop version** with **4-layer pixel-perfect targeting** and **22 native Android tools**. Bring your own **Google AI Studio API key** (stored strictly on-device with `allowBackup="false"`).

## Why It’s More Advanced Than Desktop
1. **Set-of-Mark (`#1, #2, #3…`) Exact Targeting:** Automatically overlays numbered boxes directly on every real Android button/input from `AccessibilityNodeInfo` (`click_mark(id)` clicks the **exact hardware pixel center**, zero estimation!).
2. **True 1:1 Full Physical Display Bounds:** Uses `maximumWindowMetrics` (`API 30+`) / `getRealMetrics()` so notches, status bars, and gesture bars **never** introduce vertical click offset.
3. **500×500 `3×` Ruler Zoom-Verify:** Magnified sub-pixel crop with `0.02` coordinate ruler ticks along both axes for unlabeled canvas/game icons.
4. **Before-vs-After Pixel Proof + Live Ripples:** Every `tap`, `click_mark`, `click_node`, and `double_tap` draws an animated cyan tap ripple on screen, computes `changedPct` / `uiChanged`, and sends a magenta crosshair verify frame straight back into Gemini Live vision.
5. **22 Native Tools Including Multi-Touch & Automation:** `get_screen_state`, `click_mark`, `click_node`, `tap`, `double_tap`, `long_press`, `swipe`, `pinch`, `multi_touch_move` (2-finger Minecraft joystick + look!), `scroll`, `scroll_until_found`, `wait_for_text`, `batch_actions`, `zoom_crop`, `type_text`, `global_action`, `open_app`, `copy_text`, `wait`, `set_ring`, `minecraft_command` (auto-opens chat, types, and taps Send!), and `stop_stream`.

## How to Get the APK
No local Android SDK required — GitHub Actions builds the APK automatically!
1. Go to GitHub **Actions** → **Build LumenDesk Stream Android APK**.
2. Download the **`LumenDesk-Stream-Android-v4.2.0`** artifact and install the `.apk` on your Android phone.
3. Or build locally with JDK 17 + Android SDK 35 + Gradle 8.9: `cd android && gradle assembleDebug`.

## First-Time Android Setup
1. Grant **Overlay Ring**, **Accessibility Control**, **Microphone**, and **Notifications**.
   - *Android 13–15 sideload tip:* if Accessibility shows **"Restricted setting"**, open **App Info → ⋮ → Allow restricted settings** once.
2. Paste your Google AI Studio API key (https://aistudio.google.com/apikey) and tap **Start Stream**.
3. Accept the Android screen-capture prompt. Use the draggable **LumenDesk · Mic · Stop** pill or notification button anytime to end immediately.

*(Note: `FLAG_SECURE` screens such as banking/password apps and DRM video render black by Android OS security design.)*
