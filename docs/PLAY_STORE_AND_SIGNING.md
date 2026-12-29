# Google Play Bundle & Desktop Code-Signing Checklist

## 1. Google Play Closed / Internal Testing (Signed `.aab`)
LumenDesk already ships a persistent-signed Play-ready bundle (`LumenDesk-Stream-v5.2.0.aab`) with matching SHA-256 certificate (`20953b1b…c82f4`).
1. Open [Google Play Console](https://play.google.com/console) → Create App (`com.lumendesk.stream`).
2. Under **Release → Testing → Internal testing**, upload `LumenDesk-Stream-v5.2.0.aab` from the latest `android-v5.2.0` GitHub Release.
3. Add **Play App Integrity** upload key matching your existing keystore, complete the **AccessibilityService declaration** (explain user-initiated screen control + Privacy Shield), and share the opt-in link so testers install with zero sideload warnings!

## 2. macOS Developer ID & Notarization
1. Enroll in Apple Developer Program (`$99/yr`) → create a **Developer ID Application** certificate.
2. Export `.p12` into GitHub Secrets and pass `LUMENDESK_SIGN_IDENTITY` to `./build.sh`.
3. Run `xcrun notarytool submit` + `xcrun stapler staple LumenDesk-macOS-*.dmg`.
*(Free local alternative for your own Mac: create a self-signed cert in Keychain Access and pass `LUMENDESK_SIGN_IDENTITY='MyCert'` so Accessibility/Screen Recording permissions never reset across rebuilds!)*

## 3. Windows EV / OV Code Signing
1. Obtain a Windows code-signing certificate (e.g., SignPath Foundation for open-source projects, Azure Trusted Signing, or DigiCert).
2. Sign `LumenDesk-Windows-v5.2.0.exe` and `LumenDesk-Windows-v5.2.0-Portable.exe` with `signtool.exe` in `desktop-build.yml` to eliminate SmartScreen prompts.
