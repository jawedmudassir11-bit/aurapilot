import AppIntents
import Foundation

/// Siri Shortcuts / Action Button / Apple Watch wrist trigger intents for LumenDesk iOS 5.0!
struct StartLumenCoachIntent: AppIntent {
    static var title: LocalizedStringResource = "Open LumenDesk Coach"
    static var description = IntentDescription("Opens LumenDesk Live Coach on iPhone/iPad.")
    static var openAppWhenRun: Bool = true

    func perform() async throws -> some IntentResult {
        return .result()
    }
}

struct SetLumenModeIntent: AppIntent {
    static var title: LocalizedStringResource = "Switch LumenDesk Mode"
    static var description = IntentDescription("Switches active genre/voice preset (balanced, gaming, study).")

    @Parameter(title: "Mode")
    var mode: String

    func perform() async throws -> some IntentResult {
        UserDefaults.standard.set(mode.lowercased(), forKey: "ld_ios_voice_style")
        return .result(value: "Switched LumenDesk mode to \(mode).")
    }
}

struct LumenShortcutsProvider: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(
            intent: StartLumenCoachIntent(),
            phrases: ["Start \(.applicationName)", "Open \(.applicationName) Coach"],
            shortTitle: "Start LumenDesk",
            systemImageName: "sparkles"
        )
    }
}
