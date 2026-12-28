import Foundation
import CoreGraphics

struct ReflexResult {
    let executed: Bool
    let action: String
    let detail: String
    let latencyMs: Double
}

/// Ultra-fast on-device natural-language reflex router (< 10ms execution).
/// Zero cloud LLM round-trip: spoken phrases and quick commands execute directly on the Mac.
final class ReflexEngine {
    static let shared = ReflexEngine()
    private init() {}

    func execute(_ rawInput: String) -> ReflexResult {
        let t0 = CFAbsoluteTimeGetCurrent()
        let cleaned = rawInput.trimmingCharacters(in: .whitespacesAndNewlines)
        let cmd = cleaned.lowercased()

        func done(_ action: String, _ detail: String) -> ReflexResult {
            let ms = (CFAbsoluteTimeGetCurrent() - t0) * 1000.0
            return ReflexResult(executed: true, action: action, detail: detail, latencyMs: round(ms * 10) / 10)
        }

        if cmd.isEmpty {
            return ReflexResult(executed: false, action: "none", detail: "Empty command", latencyMs: 0)
        }

        // 1. Emergency stop & safety
        if cmd == "stop" || cmd == "freeze" || cmd == "halt" || cmd.contains("emergency stop") || cmd == "pause aura" {
            GameEngine.shared.releaseAllKeys()
            AppState.shared.setPaused(true, reason: "Stopped instantly by reflex")
            return done("pause", "Stopped & released all keys")
        }
        if cmd == "resume" || cmd == "unpause" || cmd == "continue" || cmd == "go again" {
            AppState.shared.setPaused(false)
            return done("resume", "Resumed control")
        }
        if cmd.contains("stop walking") || cmd.contains("stop moving") || cmd.contains("release keys") || cmd.contains("let go") {
            GameEngine.shared.releaseAllKeys()
            return done("release_all", "Released all held keys")
        }

        // 2. Game movement & camera reflexes (instant!)
        if cmd.hasPrefix("sprint") || cmd.contains("run forward") || cmd == "run fast" {
            DispatchQueue.global(qos: .userInteractive).async {
                try? GameEngine.shared.keyDown("shift")
                try? GameEngine.shared.keyDown("w")
            }
            return done("sprint", "Holding W + SHIFT")
        }
        if cmd == "walk" || cmd == "move forward" || cmd == "go forward" || cmd == "forward" || cmd == "keep walking" {
            DispatchQueue.global(qos: .userInteractive).async { try? GameEngine.shared.keyDown("w") }
            return done("walk_forward", "Holding W")
        }
        if cmd == "step forward" || cmd == "short walk" {
            DispatchQueue.global(qos: .userInteractive).async { try? GameEngine.shared.keyHold("w", durationMs: 650) }
            return done("step_forward", "Stepped forward (0.65s)")
        }
        if cmd == "walk back" || cmd == "move back" || cmd == "go back" || cmd == "back" || cmd == "backward" {
            DispatchQueue.global(qos: .userInteractive).async { try? GameEngine.shared.keyDown("s") }
            return done("walk_back", "Holding S")
        }
        if cmd == "move left" || cmd == "go left" || cmd == "strafe left" {
            DispatchQueue.global(qos: .userInteractive).async { try? GameEngine.shared.keyDown("a") }
            return done("strafe_left", "Holding A")
        }
        if cmd == "move right" || cmd == "go right" || cmd == "strafe right" {
            DispatchQueue.global(qos: .userInteractive).async { try? GameEngine.shared.keyDown("d") }
            return done("strafe_right", "Holding D")
        }
        if cmd == "jump" || cmd == "hop" {
            DispatchQueue.global(qos: .userInteractive).async { try? GameEngine.shared.keyHold("space", durationMs: 140) }
            return done("jump", "Pressed SPACE")
        }
        if cmd == "crouch" || cmd == "sneak" {
            DispatchQueue.global(qos: .userInteractive).async { try? GameEngine.shared.keyDown("shift") }
            return done("crouch", "Holding SHIFT")
        }
        if cmd == "look left" || cmd == "turn left" {
            DispatchQueue.global(qos: .userInteractive).async { try? GameEngine.shared.moveRelative(dx: -240, dy: 0, steps: 10, durationMs: 160) }
            return done("look_left", "Camera left")
        }
        if cmd == "look right" || cmd == "turn right" {
            DispatchQueue.global(qos: .userInteractive).async { try? GameEngine.shared.moveRelative(dx: 240, dy: 0, steps: 10, durationMs: 160) }
            return done("look_right", "Camera right")
        }
        if cmd == "look up" {
            DispatchQueue.global(qos: .userInteractive).async { try? GameEngine.shared.moveRelative(dx: 0, dy: -160, steps: 8, durationMs: 140) }
            return done("look_up", "Camera up")
        }
        if cmd == "look down" {
            DispatchQueue.global(qos: .userInteractive).async { try? GameEngine.shared.moveRelative(dx: 0, dy: 160, steps: 8, durationMs: 140) }
            return done("look_down", "Camera down")
        }
        if cmd == "turn around" || cmd == "180" {
            DispatchQueue.global(qos: .userInteractive).async { try? GameEngine.shared.moveRelative(dx: 480, dy: 0, steps: 16, durationMs: 220) }
            return done("turn_around", "Camera 180°")
        }
        if cmd == "mine" || cmd == "break" || cmd == "dig" || cmd == "break block" {
            DispatchQueue.global(qos: .userInteractive).async {
                try? GameEngine.shared.rapidClick(at: nil, button: "left", count: 1, intervalMs: 20)
                let cur = InputController.shared.currentCursor()
                try? InputController.shared.drag(from: cur, to: cur, duration: 0.85)
            }
            return done("mine", "Mining block")
        }
        if cmd == "place" || cmd == "place block" || cmd == "right click" || cmd == "use" {
            try? InputController.shared.click(at: nil, button: "right", clicks: 1)
            return done("right_click", "Right-clicked")
        }
        if cmd == "double click" {
            try? InputController.shared.click(at: nil, button: "left", clicks: 2)
            return done("double_click", "Double-clicked")
        }
        if cmd == "click" || cmd == "left click" || cmd == "hit" || cmd == "attack" {
            try? InputController.shared.click(at: nil, button: "left", clicks: 1)
            return done("click", "Left-clicked")
        }
        if cmd == "inventory" || cmd == "open inventory" {
            try? InputController.shared.pressKey("e")
            return done("inventory", "Pressed E")
        }
        if cmd == "escape" || cmd == "press escape" || cmd == "pause menu" || cmd == "menu" {
            try? InputController.shared.pressKey("escape")
            return done("escape", "Pressed Escape")
        }

        // 3. Instant keyboard typing & shortcuts
        for prefix in ["type ", "write ", "dictate "] {
            if cmd.hasPrefix(prefix) {
                let text = String(cleaned.dropFirst(prefix.count))
                if !text.isEmpty {
                    DispatchQueue.global(qos: .userInteractive).async {
                        try? InputController.shared.typeText(text, delayMs: 8, humanize: false)
                    }
                    return done("type", "Typing: \(text)")
                }
            }
        }

        let shortcutMap: [(String, String, [String])] = [
            ("select all", "a", ["cmd"]),
            ("copy", "c", ["cmd"]),
            ("paste", "v", ["cmd"]),
            ("cut", "x", ["cmd"]),
            ("undo", "z", ["cmd"]),
            ("redo", "z", ["cmd", "shift"]),
            ("save", "s", ["cmd"]),
            ("new tab", "t", ["cmd"]),
            ("close tab", "w", ["cmd"]),
            ("new window", "n", ["cmd"]),
            ("spotlight", "space", ["cmd"]),
            ("screenshot", "4", ["cmd", "shift"]),
            ("press enter", "return", []),
            ("enter", "return", []),
            ("return", "return", []),
            ("press tab", "tab", []),
            ("tab", "tab", []),
            ("backspace", "delete", []),
            ("delete", "delete", []),
            ("press space", "space", [])
        ]
        for (phrase, key, mods) in shortcutMap where cmd == phrase {
            try? InputController.shared.pressKey(key, modifiers: mods)
            return done("shortcut", mods.isEmpty ? "Key \(key)" : "\(mods.joined(separator: "+"))+\(key)")
        }

        if cmd.contains("scroll down") {
            try? InputController.shared.scroll(dx: 0, dy: -320, steps: 4)
            return done("scroll_down", "Scrolled down")
        }
        if cmd.contains("scroll up") {
            try? InputController.shared.scroll(dx: 0, dy: 320, steps: 4)
            return done("scroll_up", "Scrolled up")
        }

        // 4. Instant Minecraft slash commands
        let mcMap: [String: String] = [
            "make it day": "time set day",
            "day time": "time set day",
            "make it night": "time set night",
            "night time": "time set night",
            "clear weather": "weather clear",
            "stop snow": "weather clear",
            "stop rain": "weather clear",
            "make it rain": "weather rain",
            "creative mode": "gamemode creative",
            "survival mode": "gamemode survival"
        ]
        if let mc = mcMap[cmd] {
            DispatchQueue.global(qos: .userInteractive).async {
                try? InputController.shared.pressKey("/")
                usleep(420_000)
                try? InputController.shared.typeText(mc, delayMs: 6, humanize: false)
                usleep(120_000)
                try? InputController.shared.pressKey("return")
            }
            return done("minecraft_cmd", "/\(mc)")
        }

        // 5. Instant App control
        for prefix in ["open ", "launch ", "focus ", "switch to "] {
            if cmd.hasPrefix(prefix) {
                let target = String(cleaned.dropFirst(prefix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
                if !target.isEmpty {
                    _ = try? AppManager.shared.perform(action: "focus", target: target)
                    return done("focus_app", "Focused \(target)")
                }
            }
        }
        for prefix in ["quit ", "close "] {
            if cmd.hasPrefix(prefix) {
                let target = String(cleaned.dropFirst(prefix.count)).trimmingCharacters(in: .whitespacesAndNewlines)
                if !target.isEmpty {
                    _ = try? AppManager.shared.perform(action: "quit", target: target)
                    return done("quit_app", "Quitting \(target)")
                }
            }
        }
        if cmd.hasPrefix("hide ") {
            let target = String(cleaned.dropFirst(5)).trimmingCharacters(in: .whitespacesAndNewlines)
            if !target.isEmpty {
                _ = try? AppManager.shared.perform(action: "hide", target: target)
                return done("hide_app", "Hidden \(target)")
            }
        }

        // 6. Instant Aura / Mode / Theme switches
        if cmd == "aura on" || cmd == "glow on" || cmd == "blue border on" || cmd == "border on" {
            AppState.shared.setManualGlow(true, label: "Aura Active")
            return done("glow_on", "Border aura ON")
        }
        if cmd == "aura off" || cmd == "glow off" || cmd == "blue border off" || cmd == "border off" {
            AppState.shared.setManualGlow(false)
            AppState.shared.setSession(active: false)
            return done("glow_off", "Border aura OFF")
        }
        if cmd == "game mode on" || cmd == "enable game mode" {
            AuraConfig.shared.applyUpdates(["gameMode": true])
            return done("game_on", "Game Mode ON")
        }
        if cmd == "game mode off" || cmd == "disable game mode" {
            AuraConfig.shared.applyUpdates(["gameMode": false])
            return done("game_off", "Game Mode OFF")
        }
        if cmd == "turbo on" || cmd == "performance mode" {
            AuraConfig.shared.applyUpdates(["turboOverlay": true])
            return done("turbo_on", "Turbo zero-lag aura ON")
        }
        if cmd == "classic glow" || cmd == "orbit mode" {
            AuraConfig.shared.applyUpdates(["turboOverlay": false])
            return done("classic_glow", "Classic conic orbit ON")
        }

        let themeKeywords: [(String, String)] = [
            ("blue theme", "electric_blue"),
            ("cyan theme", "cyber_cyan"),
            ("purple theme", "aurora_violet"),
            ("violet theme", "aurora_violet"),
            ("green theme", "stealth_emerald"),
            ("gold theme", "solar_amber"),
            ("amber theme", "solar_amber"),
            ("red theme", "crimson_turbo")
        ]
        for (kw, id) in themeKeywords where cmd.contains(kw) {
            AuraConfig.shared.applyUpdates(["themeID": id])
            return done("theme", "Theme → \(id)")
        }

        // 7. User-defined custom voice commands
        for rule in AuraConfig.shared.voiceCommands where !rule.phrase.isEmpty && cmd.contains(rule.phrase.lowercased()) {
            switch rule.action {
            case "open_app":
                _ = try? AppManager.shared.perform(action: "focus", target: rule.argument)
                return done("custom_open", "Opened \(rule.argument)")
            case "type_text":
                DispatchQueue.global(qos: .userInteractive).async {
                    try? InputController.shared.typeText(rule.argument, delayMs: 8, humanize: false)
                }
                return done("custom_type", "Typed macro text")
            case "game_on":
                AuraConfig.shared.applyUpdates(["gameMode": true]); return done("game_on", "Game Mode ON")
            case "game_off":
                AuraConfig.shared.applyUpdates(["gameMode": false]); return done("game_off", "Game Mode OFF")
            case "glow_on":
                AppState.shared.setManualGlow(true); return done("glow_on", "Aura ON")
            case "glow_off":
                AppState.shared.setManualGlow(false); return done("glow_off", "Aura OFF")
            default:
                break
            }
        }

        return ReflexResult(executed: false, action: "unmatched", detail: "No local reflex matched: \(cleaned)", latencyMs: round((CFAbsoluteTimeGetCurrent() - t0) * 10000) / 10)
    }
}
