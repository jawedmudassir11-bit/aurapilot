# Physical Triggers, NFC & Wearables Guide (LumenDesk 5.0)

Every LumenDesk trigger uses the same authenticated localhost/Tailscale HTTP contract (`Authorization: Bearer <token>`):

## 1. Android NFC Desk Tags (Built-In!)
Program any NTAG213/215 sticker with a URI record:
- `lumendesk://mode/work` → opens Work Mode (Privacy Shield ON, Balanced voice)
- `lumendesk://mode/gaming` → opens Gaming Mode (Gaming Callout voice, Motion Strip)
- `lumendesk://mode/study` → opens Study Mode (Detailed explanations, OCR focus)

## 2. iOS Action Button / Apple Watch / Siri Shortcuts (Built-In!)
`LumenShortcutsProvider` exposes **Start LumenDesk** and **Switch LumenDesk Mode** directly to iOS Shortcuts, Action Button, and Apple Watch complications!

## 3. Stream Deck / Bluetooth Foot Pedal / Macro Pad
Bind any button/pedal to hit your local desktop endpoint (macOS or Windows):
- Emergency Stop: `POST http://127.0.0.1:47921/api/pause`
- Resume: `POST http://127.0.0.1:47921/api/resume`
- Reflex action: `POST http://127.0.0.1:47921/api/reflex` with `{"command":"copy"}`
- 2×2 Motion Strip: `GET http://127.0.0.1:47921/api/motion_strip`

## 4. Wear OS / Hardware Notes
Companion Watch apps require a paired Wear OS / watchOS target & developer signing cert. Use HTTP shortcuts (e.g., *HTTP Request Shortcuts* on Wear OS / *Shortcuts* on Apple Watch) for zero-code wrist triggers today!
