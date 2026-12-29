# Contributing to LumenDesk

Thanks for helping make LumenDesk faster, safer, and better across Windows, macOS, Android, iOS, and Chrome!

## Easy Ways to Contribute
1. **Submit a Playbook Pack (`playbooks/gallery.json`):** Add HUD regions, calibrated normalized button coordinates (`0..1`), or fair-play strategy notes for any game!
2. **Test & Report Real-Device Bugs:** Open a Bug Report with your OS, LumenDesk version, and logs (never paste API keys, tokens, or personal screenshots!).
3. **Improve Offline Reflexes:** Add multilingual voice commands to `OfflineReflexEngine.kt` (Android) or `ReflexEngine.swift` (macOS) with matching unit tests.

## Non-Negotiable Ground Rules
- **Strict Fair Play:** No aimbots, memory editors, packet hacks, recoil macros, or anti-cheat bypasses for competitive games.
- **Zero Secrets:** Never commit API keys, `~/.lumendesk/token`, or keystore files.
- **Honest Limits:** Document OS restrictions plainly (e.g., iOS touch sandbox, Gemini Live cloud FPS, unsigned binary warnings).

## Running Local Checks
- **Windows tests:** `python3 tests/test_win50.py`
- **macOS build:** `./build.sh` (or `UNIVERSAL=1 BUILD_DMG=1 ./build.sh`)
- **Android tests & build:** Push to a branch/PR or run `gradle testDebugUnitTest assembleRelease` with JDK 17 + Android SDK 35.
