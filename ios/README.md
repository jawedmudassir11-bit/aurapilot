# LumenDesk Stream — iOS (`4.5.0` Liquid Glass Companion)

Native **SwiftUI** companion matching LumenDesk's Apple-exact **Liquid Glass** aesthetic:
- **Gemini Live 1 (`v1beta BidiGenerateContent`)** real-time voice & strategy coach
- **Unlimited API Key Pool + 1-Tap Latency Tester** (fastest key sorted first)
- **8 Universal Genre Brains** (fair play — zero cheats/aimbots)
- **On-Device Apple Vision OCR** (`iOSVisionOCR`)
- **Mac / Windows Remote Control Client** (drives your desktop LumenDesk over Wi-Fi / Tailscale)
- **In-App Update Checker** (`ios-version.json`)

## Honest iOS Platform Limit
Apple strictly forbids third-party iOS apps from injecting system-wide taps/swipes into other apps (there is no equivalent to Android's `AccessibilityService` touch injection on iOS). LumenDesk iOS therefore focuses on **Live Coaching, Vision OCR, Genre Strategy, and Mac/Windows Remote Control**.

## Install
- **Unsigned IPA (GitHub Actions `ios-v4.5.0`):** Sideload on your iPhone/iPad via **AltStore** or **Sideloadly** (no jailbreak needed).
- **Source Build:** Run `xcodegen generate` inside `ios/` on macOS with Xcode 16+ and sign with your Apple ID.
