import Foundation
import AppKit
import Combine

struct AuraThemePreset: Identifiable, Codable, Equatable {
    let id: String
    let name: String
    let primaryHex: String
    let secondaryHex: String
    let accentHex: String

    static let presets: [AuraThemePreset] = [
        AuraThemePreset(id: "lumen_blue", name: "LumenDesk Signature", primaryHex: "#1894F5", secondaryHex: "#3861E8", accentHex: "#21D8F7"),
        AuraThemePreset(id: "liquid_blue", name: "Liquid Blue", primaryHex: "#4DA3FF", secondaryHex: "#0A84FF", accentHex: "#89C9F8"),
        AuraThemePreset(id: "frost_white", name: "Frost Glass", primaryHex: "#E5EEF9", secondaryHex: "#94B8E8", accentHex: "#FFFFFF"),
        AuraThemePreset(id: "soft_indigo", name: "Soft Indigo", primaryHex: "#818CF8", secondaryHex: "#5E5CE6", accentHex: "#C7D2FE"),
        AuraThemePreset(id: "sage_mint", name: "Sage Mint", primaryHex: "#6EE7B7", secondaryHex: "#34C759", accentHex: "#D1FAE5"),
        AuraThemePreset(id: "warm_amber", name: "Warm Amber", primaryHex: "#FCD34D", secondaryHex: "#FF9F0A", accentHex: "#FEF3C7"),
        AuraThemePreset(id: "muted_rose", name: "Muted Rose", primaryHex: "#FDA4AF", secondaryHex: "#FF453A", accentHex: "#FFE4E6")
    ]
}

struct VoiceCommandRule: Identifiable, Codable, Equatable {
    var id: UUID = UUID()
    var phrase: String
    var action: String
    var argument: String
}

struct WorkflowMacro: Identifiable, Codable, Equatable {
    var id: UUID = UUID()
    var name: String
    var icon: String
    var description: String
    var appName: String
    var key: String
    var modifiers: [String]
}

struct PersistedConfig: Codable {
    var themeID: String = "lumen_blue"
    var primaryHex: String = "#1894F5"
    var secondaryHex: String = "#3861E8"
    var accentHex: String = "#21D8F7"
    var glowIntensity: Double = 0.88
    var borderThickness: Double = 3.0
    var edgeGlowDepth: Double = 34.0
    var orbitSpeed: Double = 5.5
    var cornerRadius: Double = 26.0
    var holdSeconds: Double = 2.0
    var showBadge: Bool = true
    var showTrail: Bool = true
    var showRipples: Bool = true
    var soundFX: Bool = true
    var gameMode: Bool = false
    var gameMouseSensitivity: Double = 1.0
    var multiDisplayGlow: Bool = false
    var turboOverlay: Bool = true // Zero-FPS-drop GPU-cached border mode (default ON!)
    var audioReactive: Bool = false
    var voiceMode: String = "reflex" // "reflex", "dictation", "hybrid"
    var wakePhrase: String = "aura"
    var useWakePhrase: Bool = false
    var autoSpeakResponses: Bool = false
    var streamFPS: Double = 6.0
    var voiceCommands: [VoiceCommandRule] = [
        VoiceCommandRule(phrase: "open journal", action: "open_app", argument: "Journal"),
        VoiceCommandRule(phrase: "open notes", action: "open_app", argument: "Notes"),
        VoiceCommandRule(phrase: "open safari", action: "open_app", argument: "Safari"),
        VoiceCommandRule(phrase: "game mode on", action: "game_on", argument: ""),
        VoiceCommandRule(phrase: "game mode off", action: "game_off", argument: ""),
        VoiceCommandRule(phrase: "aura on", action: "glow_on", argument: ""),
        VoiceCommandRule(phrase: "aura off", action: "glow_off", argument: "")
    ]
    var macros: [WorkflowMacro] = [
        WorkflowMacro(name: "New Journal Entry", icon: "book.closed.fill", description: "Opens Journal and starts a fresh entry", appName: "Journal", key: "n", modifiers: ["cmd"]),
        WorkflowMacro(name: "New Note", icon: "note.text", description: "Opens Notes and creates a new note", appName: "Notes", key: "n", modifiers: ["cmd"]),
        WorkflowMacro(name: "Spotlight Search", icon: "magnifyingglass", description: "Opens macOS Spotlight launcher", appName: "", key: "space", modifiers: ["cmd"])
    ]
}

extension NSColor {
    static func fromHex(_ hex: String, fallback: NSColor = NSColor(srgbRed: 0.0, green: 0.85, blue: 1.0, alpha: 1.0)) -> NSColor {
        var cleaned = hex.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        if cleaned.hasPrefix("#") { cleaned.removeFirst() }
        guard cleaned.count == 6, let val = UInt64(cleaned, radix: 16) else { return fallback }
        let r = CGFloat((val >> 16) & 0xFF) / 255.0
        let g = CGFloat((val >> 8) & 0xFF) / 255.0
        let b = CGFloat(val & 0xFF) / 255.0
        return NSColor(srgbRed: r, green: g, blue: b, alpha: 1.0)
    }

    func toHex() -> String {
        guard let c = usingColorSpace(.sRGB) else { return "#00D9FF" }
        let r = Int((c.redComponent * 255.0).rounded())
        let g = Int((c.greenComponent * 255.0).rounded())
        let b = Int((c.blueComponent * 255.0).rounded())
        return String(format: "#%02X%02X%02X", max(0, min(255, r)), max(0, min(255, g)), max(0, min(255, b)))
    }
}

final class AuraConfig: ObservableObject {
    static let shared = AuraConfig()

    @Published var themeID: String = "lumen_blue"
    @Published var primaryHex: String = "#1894F5"
    @Published var secondaryHex: String = "#3861E8"
    @Published var accentHex: String = "#21D8F7"
    @Published var glowIntensity: Double = 0.88
    @Published var borderThickness: Double = 3.0
    @Published var edgeGlowDepth: Double = 34.0
    @Published var orbitSpeed: Double = 5.5
    @Published var cornerRadius: Double = 26.0
    @Published var holdSeconds: Double = 2.0
    @Published var showBadge: Bool = true
    @Published var showTrail: Bool = true
    @Published var showRipples: Bool = true
    @Published var soundFX: Bool = true
    @Published var gameMode: Bool = false
    @Published var gameMouseSensitivity: Double = 1.0
    @Published var multiDisplayGlow: Bool = false
    @Published var turboOverlay: Bool = true
    @Published var audioReactive: Bool = false
    @Published var voiceMode: String = "reflex"
    @Published var wakePhrase: String = "aura"
    @Published var useWakePhrase: Bool = false
    @Published var autoSpeakResponses: Bool = false
    @Published var streamFPS: Double = 6.0
    @Published var voiceCommands: [VoiceCommandRule] = []
    @Published var macros: [WorkflowMacro] = []

    private let configURL: URL
    private var cancellables = Set<AnyCancellable>()
    private var isLoading = false

    var onConfigChanged: (() -> Void)?

    private init() {
        let dir = FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent(".lumendesk", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
        self.configURL = dir.appendingPathComponent("config.json")
        load()
        setupObservers()
    }

    private func setupObservers() {
        objectWillChange
            .debounce(for: .milliseconds(90), scheduler: DispatchQueue.main)
            .sink { [weak self] _ in
                guard let self = self, !self.isLoading else { return }
                self.save()
                self.onConfigChanged?()
            }
            .store(in: &cancellables)
    }

    func applyPreset(_ preset: AuraThemePreset) {
        themeID = preset.id
        primaryHex = preset.primaryHex
        secondaryHex = preset.secondaryHex
        accentHex = preset.accentHex
        save()
        onConfigChanged?()
    }

    func load() {
        isLoading = true
        defer { isLoading = false }

        let defaults = PersistedConfig()
        let decoded: PersistedConfig
        if let data = try? Data(contentsOf: configURL),
           let cfg = try? JSONDecoder().decode(PersistedConfig.self, from: data) {
            decoded = cfg
        } else {
            decoded = defaults
        }

        themeID = decoded.themeID
        primaryHex = decoded.primaryHex
        secondaryHex = decoded.secondaryHex
        accentHex = decoded.accentHex
        glowIntensity = decoded.glowIntensity
        borderThickness = decoded.borderThickness
        edgeGlowDepth = decoded.edgeGlowDepth
        orbitSpeed = decoded.orbitSpeed
        cornerRadius = decoded.cornerRadius
        holdSeconds = decoded.holdSeconds
        showBadge = decoded.showBadge
        showTrail = decoded.showTrail
        showRipples = decoded.showRipples
        soundFX = decoded.soundFX
        gameMode = decoded.gameMode
        gameMouseSensitivity = decoded.gameMouseSensitivity
        multiDisplayGlow = decoded.multiDisplayGlow
        turboOverlay = decoded.turboOverlay
        audioReactive = decoded.audioReactive
        voiceMode = decoded.voiceMode
        wakePhrase = decoded.wakePhrase
        useWakePhrase = decoded.useWakePhrase
        autoSpeakResponses = decoded.autoSpeakResponses
        streamFPS = decoded.streamFPS
        voiceCommands = decoded.voiceCommands
        macros = decoded.macros
    }

    func save() {
        let snap = PersistedConfig(
            themeID: themeID,
            primaryHex: primaryHex,
            secondaryHex: secondaryHex,
            accentHex: accentHex,
            glowIntensity: glowIntensity,
            borderThickness: borderThickness,
            edgeGlowDepth: edgeGlowDepth,
            orbitSpeed: orbitSpeed,
            cornerRadius: cornerRadius,
            holdSeconds: holdSeconds,
            showBadge: showBadge,
            showTrail: showTrail,
            showRipples: showRipples,
            soundFX: soundFX,
            gameMode: gameMode,
            gameMouseSensitivity: gameMouseSensitivity,
            multiDisplayGlow: multiDisplayGlow,
            turboOverlay: turboOverlay,
            audioReactive: audioReactive,
            voiceMode: voiceMode,
            wakePhrase: wakePhrase,
            useWakePhrase: useWakePhrase,
            autoSpeakResponses: autoSpeakResponses,
            streamFPS: streamFPS,
            voiceCommands: voiceCommands,
            macros: macros
        )
        let enc = JSONEncoder()
        enc.outputFormatting = [.prettyPrinted, .sortedKeys]
        if let data = try? enc.encode(snap) {
            try? data.write(to: configURL)
        }
    }

    func asDictionary() -> [String: Any] {
        return [
            "themeID": themeID,
            "primaryHex": primaryHex,
            "secondaryHex": secondaryHex,
            "accentHex": accentHex,
            "glowIntensity": glowIntensity,
            "borderThickness": borderThickness,
            "edgeGlowDepth": edgeGlowDepth,
            "orbitSpeed": orbitSpeed,
            "cornerRadius": cornerRadius,
            "holdSeconds": holdSeconds,
            "showBadge": showBadge,
            "showTrail": showTrail,
            "showRipples": showRipples,
            "soundFX": soundFX,
            "gameMode": gameMode,
            "gameMouseSensitivity": gameMouseSensitivity,
            "multiDisplayGlow": multiDisplayGlow,
            "turboOverlay": turboOverlay,
            "audioReactive": audioReactive,
            "voiceMode": voiceMode,
            "wakePhrase": wakePhrase,
            "useWakePhrase": useWakePhrase,
            "autoSpeakResponses": autoSpeakResponses,
            "streamFPS": streamFPS
        ]
    }

    func applyUpdates(_ dict: [String: Any]) {
        DispatchQueue.main.async {
            if let pid = dict["themeID"] as? String {
                let alias: [String: String] = [
                    "electric_blue": "liquid_blue",
                    "cyber_cyan": "frost_white",
                    "aurora_violet": "soft_indigo",
                    "stealth_emerald": "sage_mint",
                    "solar_amber": "warm_amber",
                    "crimson_turbo": "muted_rose"
                ]
                let mapped = alias[pid] ?? pid
                if let preset = AuraThemePreset.presets.first(where: { $0.id == mapped }) {
                    self.applyPreset(preset)
                }
            }
            if let v = dict["primaryHex"] as? String { self.primaryHex = v; self.themeID = "custom" }
            if let v = dict["secondaryHex"] as? String { self.secondaryHex = v; self.themeID = "custom" }
            if let v = dict["accentHex"] as? String { self.accentHex = v; self.themeID = "custom" }
            if let v = self.num(dict["glowIntensity"]) { self.glowIntensity = max(0.15, min(1.5, v)) }
            if let v = self.num(dict["borderThickness"]) { self.borderThickness = max(2.0, min(14.0, v)) }
            if let v = self.num(dict["edgeGlowDepth"]) { self.edgeGlowDepth = max(16.0, min(110.0, v)) }
            if let v = self.num(dict["orbitSpeed"]) { self.orbitSpeed = max(1.0, min(10.0, v)) }
            if let v = self.num(dict["cornerRadius"]) { self.cornerRadius = max(0.0, min(32.0, v)) }
            if let v = self.num(dict["holdSeconds"]) { self.holdSeconds = max(0.5, min(20.0, v)) }
            if let v = dict["showBadge"] as? Bool { self.showBadge = v }
            if let v = dict["showTrail"] as? Bool { self.showTrail = v }
            if let v = dict["showRipples"] as? Bool { self.showRipples = v }
            if let v = dict["soundFX"] as? Bool { self.soundFX = v }
            if let v = dict["gameMode"] as? Bool { self.gameMode = v }
            if let v = self.num(dict["gameMouseSensitivity"]) { self.gameMouseSensitivity = max(0.2, min(4.0, v)) }
            if let v = dict["multiDisplayGlow"] as? Bool { self.multiDisplayGlow = v }
            if let v = dict["turboOverlay"] as? Bool { self.turboOverlay = v }
            if let v = dict["audioReactive"] as? Bool { self.audioReactive = v }
            if let v = dict["voiceMode"] as? String, ["reflex", "dictation", "hybrid"].contains(v) { self.voiceMode = v }
            if let v = dict["wakePhrase"] as? String { self.wakePhrase = v }
            if let v = dict["useWakePhrase"] as? Bool { self.useWakePhrase = v }
            if let v = dict["autoSpeakResponses"] as? Bool { self.autoSpeakResponses = v }
            if let v = self.num(dict["streamFPS"]) { self.streamFPS = max(1.0, min(30.0, v)) }
            self.save()
            self.onConfigChanged?()
        }
    }

    private func num(_ value: Any?) -> Double? {
        if let d = value as? Double { return d }
        if let i = value as? Int { return Double(i) }
        if let n = value as? NSNumber { return n.doubleValue }
        return nil
    }
}
