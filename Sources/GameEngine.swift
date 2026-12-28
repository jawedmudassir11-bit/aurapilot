import Foundation
import CoreGraphics
import AppKit

final class GameEngine {
    static let shared = GameEngine()

    private let source = CGEventSource(stateID: .hidSystemState)
    private let lock = NSLock()
    private var _heldKeys: Set<String> = []
    private var _heldCodes: [String: CGKeyCode] = [:]

    var onHeldKeysChanged: (([String]) -> Void)?

    private init() {}

    func heldKeys() -> [String] {
        lock.lock(); defer { lock.unlock() }
        return Array(_heldKeys).sorted()
    }

    private func preflight() throws {
        if AppState.shared.isPaused {
            throw InputError.paused
        }
        if !Permissions.status().accessibility {
            throw InputError.accessibilityDenied
        }
    }

    func keyDown(_ keyName: String, modifiers: [String] = []) throws {
        try preflight()
        guard let code = InputController.keyCode(for: keyName) else {
            throw InputError.unknownKey(keyName)
        }
        let lower = keyName.lowercased()
        let flags = InputController.modifierFlags(for: modifiers)
        if let ev = CGEvent(keyboardEventSource: source, virtualKey: code, keyDown: true) {
            ev.flags = flags
            ev.post(tap: .cghidEventTap)
        }
        lock.lock()
        _heldKeys.insert(lower)
        _heldCodes[lower] = code
        let snapshot = Array(_heldKeys).sorted()
        lock.unlock()

        AppState.shared.beginAction(action: "game_key_down", detail: "Hold: \(snapshot.joined(separator: "+").uppercased())", mode: .gaming, holdSeconds: 3.0)
        DispatchQueue.main.async { self.onHeldKeysChanged?(snapshot) }
    }

    func keyUp(_ keyName: String, modifiers: [String] = []) throws {
        let lower = keyName.lowercased()
        let code = InputController.keyCode(for: keyName)
        if let code = code, let ev = CGEvent(keyboardEventSource: source, virtualKey: code, keyDown: false) {
            ev.flags = InputController.modifierFlags(for: modifiers)
            ev.post(tap: .cghidEventTap)
        }
        lock.lock()
        _heldKeys.remove(lower)
        _heldCodes.removeValue(forKey: lower)
        let snapshot = Array(_heldKeys).sorted()
        lock.unlock()

        DispatchQueue.main.async { self.onHeldKeysChanged?(snapshot) }
    }

    func keyHold(_ keyName: String, durationMs: Double = 300, modifiers: [String] = []) throws {
        try keyDown(keyName, modifiers: modifiers)
        let clamped = max(10.0, min(8000.0, durationMs))
        let steps = max(1, Int(clamped / 40.0))
        for _ in 0..<steps {
            if AppState.shared.isPaused {
                releaseAllKeys()
                throw InputError.paused
            }
            usleep(UInt32((clamped / Double(steps)) * 1000.0))
            AppState.shared.touchActionHold()
        }
        try keyUp(keyName, modifiers: modifiers)
    }

    func keyCombo(_ keys: [String], durationMs: Double = 280, modifiers: [String] = []) throws {
        try preflight()
        for k in keys {
            try keyDown(k, modifiers: modifiers)
        }
        let clamped = max(10.0, min(8000.0, durationMs))
        let steps = max(1, Int(clamped / 40.0))
        for _ in 0..<steps {
            if AppState.shared.isPaused {
                releaseAllKeys()
                throw InputError.paused
            }
            usleep(UInt32((clamped / Double(steps)) * 1000.0))
            AppState.shared.touchActionHold()
        }
        for k in keys.reversed() {
            try? keyUp(k, modifiers: modifiers)
        }
    }

    func releaseAllKeys() {
        lock.lock()
        let codes = _heldCodes
        _heldKeys.removeAll()
        _heldCodes.removeAll()
        lock.unlock()

        for (_, code) in codes {
            if let ev = CGEvent(keyboardEventSource: source, virtualKey: code, keyDown: false) {
                ev.post(tap: .cghidEventTap)
            }
        }
        DispatchQueue.main.async { self.onHeldKeysChanged?([]) }
    }

    func moveRelative(dx: Double, dy: Double, steps: Int = 6, durationMs: Double = 80) throws {
        try preflight()
        let sens = AuraConfig.shared.gameMouseSensitivity
        let totalX = dx * sens
        let totalY = dy * sens
        let n = max(1, min(60, steps))
        let stepX = totalX / Double(n)
        let stepY = totalY / Double(n)
        let sleepUs = UInt32(max(2000.0, (durationMs / Double(n)) * 1000.0))

        AppState.shared.beginAction(
            action: "game_mouse_rel",
            detail: String(format: "Camera Δ(%.0f, %.0f)", totalX, totalY),
            mode: .gaming
        )

        var pos = InputController.shared.currentCursor()
        let mainBounds = CGDisplayBounds(CGMainDisplayID())
        for _ in 0..<n {
            if AppState.shared.isPaused { throw InputError.paused }
            pos.x = max(mainBounds.minX, min(mainBounds.maxX - 1, pos.x + stepX))
            pos.y = max(mainBounds.minY, min(mainBounds.maxY - 1, pos.y + stepY))
            if let ev = CGEvent(mouseEventSource: source, mouseType: .mouseMoved, mouseCursorPosition: pos, mouseButton: .left) {
                ev.setIntegerValueField(.mouseEventDeltaX, value: Int64(stepX.rounded()))
                ev.setIntegerValueField(.mouseEventDeltaY, value: Int64(stepY.rounded()))
                ev.post(tap: .cghidEventTap)
            }
            AppState.shared.updateCursorPoint(pos)
            usleep(sleepUs)
        }
    }

    func rapidClick(at point: CGPoint?, button: String = "left", count: Int = 5, intervalMs: Double = 55) throws {
        try preflight()
        let target: CGPoint
        if let p = point {
            target = p
            try InputController.shared.moveMouse(to: p, duration: 0.08, trail: true, label: "Target lock (\(Int(p.x)), \(Int(p.y)))")
        } else {
            target = InputController.shared.currentCursor()
        }

        let btnName = button.lowercased()
        let cgBtn: CGMouseButton = btnName == "right" ? .right : .left
        let downType: CGEventType = btnName == "right" ? .rightMouseDown : .leftMouseDown
        let upType: CGEventType = btnName == "right" ? .rightMouseUp : .leftMouseUp
        let total = max(1, min(40, count))
        let waitUs = UInt32(max(12.0, intervalMs) * 1000.0)

        AppState.shared.beginAction(action: "rapid_click", detail: "Burst click ×\(total)", mode: .gaming)
        GlowOverlayManager.shared.showClickRipple(at: target, button: btnName, clicks: 2)

        for i in 1...total {
            if AppState.shared.isPaused { throw InputError.paused }
            if let down = CGEvent(mouseEventSource: source, mouseType: downType, mouseCursorPosition: target, mouseButton: cgBtn),
               let up = CGEvent(mouseEventSource: source, mouseType: upType, mouseCursorPosition: target, mouseButton: cgBtn) {
                down.setIntegerValueField(.mouseEventClickState, value: Int64(min(i, 3)))
                up.setIntegerValueField(.mouseEventClickState, value: Int64(min(i, 3)))
                down.post(tap: .cghidEventTap)
                usleep(14_000)
                up.post(tap: .cghidEventTap)
            }
            if i < total { usleep(waitUs) }
        }
    }

    func runSequence(_ steps: [[String: Any]]) throws {
        try preflight()
        AppState.shared.beginAction(action: "game_sequence", detail: "Running \(steps.count)-step combo", mode: .gaming, holdSeconds: 3.0)
        for step in steps {
            if AppState.shared.isPaused {
                releaseAllKeys()
                throw InputError.paused
            }
            let type = (step["type"] as? String ?? "").lowercased()
            switch type {
            case "wait":
                let ms = (step["ms"] as? NSNumber)?.doubleValue ?? 100
                usleep(UInt32(max(0, min(5000, ms)) * 1000))
            case "move":
                let pt = try InputController.shared.resolvePoint(from: step)
                let dur = (step["duration"] as? NSNumber)?.doubleValue ?? 0.12
                try InputController.shared.moveMouse(to: pt, duration: dur, trail: true)
            case "mouse_rel":
                let dx = (step["dx"] as? NSNumber)?.doubleValue ?? 0
                let dy = (step["dy"] as? NSNumber)?.doubleValue ?? 0
                let dur = (step["durationMs"] as? NSNumber)?.doubleValue ?? 80
                try moveRelative(dx: dx, dy: dy, durationMs: dur)
            case "click":
                var pt: CGPoint? = nil
                if step["x"] != nil || step["nx"] != nil || step["imgX"] != nil {
                    pt = try InputController.shared.resolvePoint(from: step)
                }
                let btn = (step["button"] as? String) ?? "left"
                let clicks = (step["clicks"] as? Int) ?? 1
                try InputController.shared.click(at: pt, button: btn, clicks: clicks, moveDuration: 0.08)
            case "key_hold":
                if let key = step["key"] as? String {
                    let ms = (step["durationMs"] as? NSNumber)?.doubleValue ?? 250
                    let mods = (step["modifiers"] as? [String]) ?? []
                    try keyHold(key, durationMs: ms, modifiers: mods)
                }
            case "key_combo":
                if let keys = step["keys"] as? [String] {
                    let ms = (step["durationMs"] as? NSNumber)?.doubleValue ?? 250
                    try keyCombo(keys, durationMs: ms)
                }
            case "key":
                if let key = step["key"] as? String {
                    let mods = (step["modifiers"] as? [String]) ?? []
                    try InputController.shared.pressKey(key, modifiers: mods)
                }
            case "type":
                if let text = step["text"] as? String {
                    try InputController.shared.typeText(text, delayMs: 12)
                }
            default:
                break
            }
        }
    }
}
