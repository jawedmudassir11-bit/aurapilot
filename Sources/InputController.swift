import Foundation
import CoreGraphics
import AppKit
import Carbon

enum InputError: Error, LocalizedError {
    case paused
    case accessibilityDenied
    case invalidParameter(String)
    case unknownKey(String)
    case appLaunchFailed(String)

    var errorDescription: String? {
        switch self {
        case .paused:
            return "LumenDesk is paused (emergency stop active). Resume from the menu bar, live view, or /api/resume."
        case .accessibilityDenied:
            return "Accessibility permission is required to control mouse and keyboard. Grant it to LumenDesk.app in System Settings > Privacy & Security > Accessibility."
        case .invalidParameter(let msg):
            return msg
        case .unknownKey(let key):
            return "Unknown key name: \(key)"
        case .appLaunchFailed(let name):
            return "Failed to open app: \(name)"
        }
    }
}

final class InputController {
    static let shared = InputController()
    private let source = CGEventSource(stateID: .hidSystemState)
    private let controlLock = NSLock()

    private init() {}

    private func preflight() throws {
        if AppState.shared.isPaused {
            throw InputError.paused
        }
        if !Permissions.status().accessibility {
            throw InputError.accessibilityDenied
        }
    }

    func currentCursor() -> CGPoint {
        return CGEvent(source: nil)?.location ?? .zero
    }

    func activeAppInfo() -> [String: Any] {
        let app = NSWorkspace.shared.frontmostApplication
        return [
            "ok": true,
            "name": app?.localizedName ?? "Unknown",
            "bundleId": app?.bundleIdentifier ?? "",
            "pid": app?.processIdentifier ?? 0
        ]
    }

    func resolvePoint(from dict: [String: Any]) throws -> CGPoint {
        return try resolvePointWithDisplay(from: dict).point
    }

    func resolvePointWithDisplay(from dict: [String: Any]) throws -> (point: CGPoint, displayID: CGDirectDisplayID) {
        // Resolve target display accurately:
        // 1) Explicit displayId if supplied
        // 2) Otherwise the exact display from the most recent non-silent AI capture (never clobbered by Studio preview!)
        // 3) Fallback to main display
        let explicitID: CGDirectDisplayID? = {
            if let u = dict["displayId"] as? UInt32 { return u }
            if let u = dict["displayID"] as? UInt32 { return u }
            if let i = dict["displayId"] as? Int, i > 0 { return CGDirectDisplayID(i) }
            if let i = dict["displayID"] as? Int, i > 0 { return CGDirectDisplayID(i) }
            if let s = dict["displayId"] as? String, let u = UInt32(s) { return u }
            if let n = dict["displayId"] as? NSNumber, n.uint32Value > 0 { return n.uint32Value }
            return nil
        }()

        let chosenID: CGDirectDisplayID = {
            if let id = explicitID {
                let b = CGDisplayBounds(id)
                if b.width > 0 && b.height > 0 { return id }
            }
            if let aiMeta = ScreenCapturer.shared.lastAIMeta(), aiMeta.bounds.width > 0, aiMeta.bounds.height > 0 {
                return aiMeta.displayID
            }
            return CGMainDisplayID()
        }()
        let targetBounds = CGDisplayBounds(chosenID)
        let clamp = { (x: Double, y: Double) -> CGPoint in
            let maxX = targetBounds.origin.x + max(1.0, targetBounds.width - 1.0)
            let maxY = targetBounds.origin.y + max(1.0, targetBounds.height - 1.0)
            return CGPoint(
                x: max(targetBounds.origin.x, min(maxX, x)).rounded(),
                y: max(targetBounds.origin.y, min(maxY, y)).rounded()
            )
        }

        // Grid cell support (e.g., "E5" or 10x10 grid labels A1..J10)
        if let cell = (dict["gridCell"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased(),
           cell.count >= 2,
           let colScalar = cell.unicodeScalars.first,
           colScalar.value >= 65 && colScalar.value <= 74,
           let rowNum = Int(cell.dropFirst()), rowNum >= 1 && rowNum <= 10 {
            let colIdx = Double(colScalar.value - 65) + 0.5
            let rowIdx = Double(rowNum - 1) + 0.5
            return (clamp(
                targetBounds.origin.x + (colIdx / 10.0) * targetBounds.width,
                targetBounds.origin.y + (rowIdx / 10.0) * targetBounds.height
            ), chosenID)
        }

        // Percentage 0..100 gridX/gridY support
        if let gx = numeric(dict["gridX"]), let gy = numeric(dict["gridY"]) {
            let cx = max(0, min(1, gx / 100.0))
            let cy = max(0, min(1, gy / 100.0))
            return (clamp(
                targetBounds.origin.x + cx * targetBounds.width,
                targetBounds.origin.y + cy * targetBounds.height
            ), chosenID)
        }

        if let nx = numeric(dict["nx"]), let ny = numeric(dict["ny"]) {
            return (clamp(
                targetBounds.origin.x + max(0, min(1, nx)) * targetBounds.width,
                targetBounds.origin.y + max(0, min(1, ny)) * targetBounds.height
            ), chosenID)
        }

        if let imgX = numeric(dict["imgX"]), let imgY = numeric(dict["imgY"]) {
            if let meta = ScreenCapturer.shared.lastMeta(for: explicitID), meta.imageWidth > 0, meta.imageHeight > 0 {
                let bounds = explicitID.map { CGDisplayBounds($0) } ?? meta.bounds
                let maxX = bounds.origin.x + max(1.0, bounds.width - 1.0)
                let maxY = bounds.origin.y + max(1.0, bounds.height - 1.0)
                let px = max(bounds.origin.x, min(maxX, bounds.origin.x + (imgX / Double(meta.imageWidth)) * bounds.width)).rounded()
                let py = max(bounds.origin.y, min(maxY, bounds.origin.y + (imgY / Double(meta.imageHeight)) * bounds.height)).rounded()
                return (CGPoint(x: px, y: py), meta.displayID)
            }
            throw InputError.invalidParameter("No screenshot metadata available yet for imgX/imgY mapping.")
        }

        if let x = numeric(dict["x"]), let y = numeric(dict["y"]) {
            return (CGPoint(x: x.rounded(), y: y.rounded()), chosenID)
        }

        throw InputError.invalidParameter("Provide (nx, ny), (gridX, gridY), gridCell ('E5'), (imgX, imgY), or (x, y).")
    }

    private func numeric(_ value: Any?) -> Double? {
        if let d = value as? Double { return d }
        if let i = value as? Int { return Double(i) }
        if let n = value as? NSNumber { return n.doubleValue }
        return nil
    }

    private func postMouseEvent(type: CGEventType, point: CGPoint, button: CGMouseButton = .left, clickState: Int64 = 1) {
        if let ev = CGEvent(mouseEventSource: source, mouseType: type, mouseCursorPosition: point, mouseButton: button) {
            ev.setIntegerValueField(.mouseEventClickState, value: clickState)
            ev.post(tap: .cghidEventTap)
        }
        AppState.shared.updateCursorPoint(point)
    }

    func moveMouse(to target: CGPoint, duration: Double = 0.35, curve: Double = 0.14, trail: Bool = true, label: String? = nil) throws {
        controlLock.lock(); defer { controlLock.unlock() }
        try preflight()

        let start = currentCursor()
        let dx = target.x - start.x
        let dy = target.y - start.y
        let dist = hypot(dx, dy)
        let detail = label ?? String(format: "Moving mouse → (%.0f, %.0f)", target.x, target.y)
        AppState.shared.beginAction(action: "move", detail: detail, mode: .moving)

        if duration <= 0.01 || dist < 3.0 {
            postMouseEvent(type: .mouseMoved, point: target)
            if trail { GlowOverlayManager.shared.showCursorTrail(at: target) }
            return
        }

        let steps = max(12, min(110, Int(duration * 75.0)))
        let perpX = -dy / max(dist, 1.0)
        let perpY = dx / max(dist, 1.0)
        let arcMag = min(140.0, dist * curve) * (Bool.random() ? 1.0 : -1.0)

        let c1 = CGPoint(x: start.x + dx * 0.28 + perpX * arcMag, y: start.y + dy * 0.28 + perpY * arcMag)
        let c2 = CGPoint(x: start.x + dx * 0.72 + perpX * (arcMag * 0.45), y: start.y + dy * 0.72 + perpY * (arcMag * 0.45))

        let sleepUs = UInt32((duration / Double(steps)) * 1_000_000)
        var lastTrailPoint = start

        for i in 1...steps {
            if AppState.shared.isPaused { throw InputError.paused }
            let rawT = Double(i) / Double(steps)
            let t = rawT < 0.5 ? 4.0 * rawT * rawT * rawT : 1.0 - pow(-2.0 * rawT + 2.0, 3.0) / 2.0
            let u = 1.0 - t

            let px = u*u*u*start.x + 3*u*u*t*c1.x + 3*u*t*t*c2.x + t*t*t*target.x
            let py = u*u*u*start.y + 3*u*u*t*c1.y + 3*u*t*t*c2.y + t*t*t*target.y
            let pt = CGPoint(x: px, y: py)

            postMouseEvent(type: .mouseMoved, point: pt)
            if trail && hypot(pt.x - lastTrailPoint.x, pt.y - lastTrailPoint.y) >= 18.0 {
                GlowOverlayManager.shared.showCursorTrail(at: pt)
                lastTrailPoint = pt
            }
            AppState.shared.touchActionHold()
            usleep(sleepUs)
        }
        postMouseEvent(type: .mouseMoved, point: target)
        if trail { GlowOverlayManager.shared.showCursorTrail(at: target) }
    }

    func click(at point: CGPoint?, button: String = "left", clicks: Int = 1, moveDuration: Double = 0.22, precision: Bool = true) throws {
        let target: CGPoint
        if let p = point {
            target = CGPoint(x: p.x.rounded(), y: p.y.rounded())
            try moveMouse(to: target, duration: moveDuration, curve: precision ? 0.0 : 0.14, label: "Moving to (\(Int(target.x)), \(Int(target.y)))")
            // Settle cursor briefly so macOS menus, docks, and web buttons register hover before click!
            usleep(28_000)
        } else {
            target = currentCursor()
        }

        controlLock.lock(); defer { controlLock.unlock() }
        try preflight()

        // Warp cursor directly to exact Quartz global point (eliminates cross-display/Retina drift!)
        // then emit mouseMoved so macOS hover states settle before mouseDown.
        CGWarpMouseCursorPosition(target)
        postMouseEvent(type: .mouseMoved, point: target)
        usleep(18_000)

        let clickCount = max(1, min(3, clicks))
        let btnName = button.lowercased()
        let cgButton: CGMouseButton
        let downType: CGEventType
        let upType: CGEventType

        switch btnName {
        case "right":
            cgButton = .right; downType = .rightMouseDown; upType = .rightMouseUp
        case "middle", "center":
            cgButton = .center; downType = .otherMouseDown; upType = .otherMouseUp
        default:
            cgButton = .left; downType = .leftMouseDown; upType = .leftMouseUp
        }

        let verb = clickCount == 2 ? "Double-clicking" : (clickCount == 3 ? "Triple-clicking" : "Clicking")
        AppState.shared.beginAction(
            action: "click",
            detail: "\(verb) (\(btnName)) at (\(Int(target.x)), \(Int(target.y)))",
            mode: .clicking
        )
        GlowOverlayManager.shared.showClickRipple(at: target, button: btnName, clicks: clickCount)

        for i in 1...clickCount {
            if AppState.shared.isPaused { throw InputError.paused }
            postMouseEvent(type: downType, point: target, button: cgButton, clickState: Int64(i))
            usleep(35_000)
            postMouseEvent(type: upType, point: target, button: cgButton, clickState: Int64(i))
            if i < clickCount { usleep(55_000) }
        }
    }

    func drag(from start: CGPoint, to end: CGPoint, duration: Double = 0.55) throws {
        try moveMouse(to: start, duration: 0.25, label: "Moving to drag start")

        controlLock.lock(); defer { controlLock.unlock() }
        try preflight()

        AppState.shared.beginAction(action: "drag", detail: "Dragging → (\(Int(end.x)), \(Int(end.y)))", mode: .clicking)
        GlowOverlayManager.shared.showClickRipple(at: start, button: "left", clicks: 1)

        postMouseEvent(type: .leftMouseDown, point: start, button: .left, clickState: 1)
        usleep(40_000)

        let steps = max(14, min(100, Int(duration * 70.0)))
        let sleepUs = UInt32((duration / Double(steps)) * 1_000_000)
        var lastTrail = start
        for i in 1...steps {
            if AppState.shared.isPaused {
                postMouseEvent(type: .leftMouseUp, point: currentCursor(), button: .left, clickState: 1)
                throw InputError.paused
            }
            let rawT = Double(i) / Double(steps)
            let t = rawT < 0.5 ? 2*rawT*rawT : 1 - pow(-2*rawT + 2, 2)/2
            let pt = CGPoint(x: start.x + (end.x - start.x)*t, y: start.y + (end.y - start.y)*t)
            postMouseEvent(type: .leftMouseDragged, point: pt, button: .left, clickState: 1)
            if hypot(pt.x - lastTrail.x, pt.y - lastTrail.y) >= 18.0 {
                GlowOverlayManager.shared.showCursorTrail(at: pt)
                lastTrail = pt
            }
            AppState.shared.touchActionHold()
            usleep(sleepUs)
        }
        postMouseEvent(type: .leftMouseUp, point: end, button: .left, clickState: 1)
        GlowOverlayManager.shared.showClickRipple(at: end, button: "left", clicks: 1)
    }

    func scroll(dx: Int32 = 0, dy: Int32 = 0, at point: CGPoint? = nil, steps: Int = 5) throws {
        if let p = point {
            try moveMouse(to: p, duration: 0.18, trail: false)
        }
        controlLock.lock(); defer { controlLock.unlock() }
        try preflight()

        AppState.shared.beginAction(action: "scroll", detail: "Scrolling (\(dx), \(dy))", mode: .moving)

        let n = max(1, min(30, steps))
        let stepX = dx / Int32(n)
        let stepY = dy / Int32(n)
        var remX = dx - stepX * Int32(n)
        var remY = dy - stepY * Int32(n)

        for _ in 0..<n {
            if AppState.shared.isPaused { throw InputError.paused }
            let sx = stepX + (remX > 0 ? 1 : (remX < 0 ? -1 : 0))
            let sy = stepY + (remY > 0 ? 1 : (remY < 0 ? -1 : 0))
            if remX > 0 { remX -= 1 } else if remX < 0 { remX += 1 }
            if remY > 0 { remY -= 1 } else if remY < 0 { remY += 1 }

            if let ev = CGEvent(scrollWheelEvent2Source: source, units: .pixel, wheelCount: 2, wheel1: sy, wheel2: sx, wheel3: 0) {
                ev.post(tap: .cghidEventTap)
            }
            usleep(18_000)
        }
    }

    func typeText(_ text: String, delayMs: Double = 20.0, humanize: Bool = true) throws {
        controlLock.lock(); defer { controlLock.unlock() }
        try preflight()

        let preview = text.replacingOccurrences(of: "\n", with: " ↵ ")
        let short = preview.count > 36 ? String(preview.prefix(33)) + "…" : preview
        AppState.shared.beginAction(action: "type", detail: "Typing: \"\(short)\"", mode: .typing, holdSeconds: 2.2)

        for ch in Array(text) {
            if AppState.shared.isPaused { throw InputError.paused }
            if ch == "\n" || ch == "\r" {
                try postKeyLocked(keyCode: CGKeyCode(kVK_Return), flags: [])
            } else if ch == "\t" {
                try postKeyLocked(keyCode: CGKeyCode(kVK_Tab), flags: [])
            } else {
                let utf16 = Array(String(ch).utf16)
                if let down = CGEvent(keyboardEventSource: source, virtualKey: 0, keyDown: true),
                   let up = CGEvent(keyboardEventSource: source, virtualKey: 0, keyDown: false) {
                    down.keyboardSetUnicodeString(stringLength: utf16.count, unicodeString: utf16)
                    up.keyboardSetUnicodeString(stringLength: utf16.count, unicodeString: utf16)
                    down.post(tap: .cghidEventTap)
                    usleep(6_000)
                    up.post(tap: .cghidEventTap)
                }
            }

            AppState.shared.touchActionHold()
            if delayMs > 0 {
                var d = delayMs
                if humanize {
                    d *= Double.random(in: 0.65...1.45)
                    if ch == "." || ch == "!" || ch == "?" { d += 110.0 }
                    else if ch == "," || ch == ";" || ch == ":" { d += 55.0 }
                    else if ch == "\n" { d += 160.0 }
                }
                usleep(UInt32(d * 1000.0))
            }
        }
    }

    func pressKey(_ keyName: String, modifiers: [String] = [], repeatCount: Int = 1) throws {
        controlLock.lock(); defer { controlLock.unlock() }
        try preflight()

        guard let keyCode = Self.keyCode(for: keyName) else {
            throw InputError.unknownKey(keyName)
        }
        let flags = Self.modifierFlags(for: modifiers)
        let combo = (modifiers + [keyName]).joined(separator: "+")
        AppState.shared.beginAction(action: "key", detail: "Key: \(combo)", mode: .typing)

        let count = max(1, min(30, repeatCount))
        for i in 0..<count {
            if AppState.shared.isPaused { throw InputError.paused }
            try postKeyLocked(keyCode: keyCode, flags: flags)
            if i + 1 < count { usleep(45_000) }
        }
    }

    private func postKeyLocked(keyCode: CGKeyCode, flags: CGEventFlags) throws {
        guard let down = CGEvent(keyboardEventSource: source, virtualKey: keyCode, keyDown: true),
              let up = CGEvent(keyboardEventSource: source, virtualKey: keyCode, keyDown: false) else {
            return
        }
        down.flags = flags
        up.flags = flags
        down.post(tap: .cghidEventTap)
        usleep(18_000)
        up.post(tap: .cghidEventTap)
    }

    func openApp(_ name: String) throws {
        if AppState.shared.isPaused { throw InputError.paused }
        AppState.shared.beginAction(action: "open_app", detail: "Opening \(name)", mode: .active, holdSeconds: 2.8)

        let proc = Process()
        proc.executableURL = URL(fileURLWithPath: "/usr/bin/open")
        proc.arguments = ["-a", name]
        do {
            try proc.run()
            proc.waitUntilExit()
            if proc.terminationStatus != 0 {
                throw InputError.appLaunchFailed(name)
            }
        } catch {
            throw InputError.appLaunchFailed("\(name): \(error.localizedDescription)")
        }
    }

    static func modifierFlags(for names: [String]) -> CGEventFlags {
        var flags: CGEventFlags = []
        for raw in names {
            switch raw.lowercased().trimmingCharacters(in: .whitespaces) {
            case "cmd", "command", "meta", "super": flags.insert(.maskCommand)
            case "shift": flags.insert(.maskShift)
            case "opt", "option", "alt": flags.insert(.maskAlternate)
            case "ctrl", "control": flags.insert(.maskControl)
            case "fn": flags.insert(.maskSecondaryFn)
            default: break
            }
        }
        return flags
    }

    static func keyCode(for name: String) -> CGKeyCode? {
        let lower = name.lowercased().trimmingCharacters(in: .whitespaces)
        let map: [String: Int] = [
            "a": kVK_ANSI_A, "b": kVK_ANSI_B, "c": kVK_ANSI_C, "d": kVK_ANSI_D,
            "e": kVK_ANSI_E, "f": kVK_ANSI_F, "g": kVK_ANSI_G, "h": kVK_ANSI_H,
            "i": kVK_ANSI_I, "j": kVK_ANSI_J, "k": kVK_ANSI_K, "l": kVK_ANSI_L,
            "m": kVK_ANSI_M, "n": kVK_ANSI_N, "o": kVK_ANSI_O, "p": kVK_ANSI_P,
            "q": kVK_ANSI_Q, "r": kVK_ANSI_R, "s": kVK_ANSI_S, "t": kVK_ANSI_T,
            "u": kVK_ANSI_U, "v": kVK_ANSI_V, "w": kVK_ANSI_W, "x": kVK_ANSI_X,
            "y": kVK_ANSI_Y, "z": kVK_ANSI_Z,
            "0": kVK_ANSI_0, "1": kVK_ANSI_1, "2": kVK_ANSI_2, "3": kVK_ANSI_3,
            "4": kVK_ANSI_4, "5": kVK_ANSI_5, "6": kVK_ANSI_6, "7": kVK_ANSI_7,
            "8": kVK_ANSI_8, "9": kVK_ANSI_9,
            "-": kVK_ANSI_Minus, "minus": kVK_ANSI_Minus,
            "=": kVK_ANSI_Equal, "equal": kVK_ANSI_Equal,
            "[": kVK_ANSI_LeftBracket, "]": kVK_ANSI_RightBracket,
            "\\": kVK_ANSI_Backslash, ";": kVK_ANSI_Semicolon,
            "'": kVK_ANSI_Quote, ",": kVK_ANSI_Comma, ".": kVK_ANSI_Period,
            "/": kVK_ANSI_Slash, "`": kVK_ANSI_Grave,
            "return": kVK_Return, "enter": kVK_Return,
            "tab": kVK_Tab,
            "space": kVK_Space, " ": kVK_Space,
            "delete": kVK_Delete, "backspace": kVK_Delete,
            "forwarddelete": kVK_ForwardDelete, "fwddelete": kVK_ForwardDelete,
            "escape": kVK_Escape, "esc": kVK_Escape,
            "left": kVK_LeftArrow, "right": kVK_RightArrow,
            "up": kVK_UpArrow, "down": kVK_DownArrow,
            "home": kVK_Home, "end": kVK_End,
            "pageup": kVK_PageUp, "pagedown": kVK_PageDown,
            "f1": kVK_F1, "f2": kVK_F2, "f3": kVK_F3, "f4": kVK_F4,
            "f5": kVK_F5, "f6": kVK_F6, "f7": kVK_F7, "f8": kVK_F8,
            "f9": kVK_F9, "f10": kVK_F10, "f11": kVK_F11, "f12": kVK_F12,
            "capslock": kVK_CapsLock
        ]
        return map[lower].map { CGKeyCode($0) }
    }
}
