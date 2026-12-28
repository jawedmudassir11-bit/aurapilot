import Foundation
import ApplicationServices
import CoreGraphics
import AppKit

struct PermissionStatus {
    let accessibility: Bool
    let screenRecording: Bool
}

enum Permissions {
    static let bundleID = "com.lumendesk.agent"

    static func status() -> PermissionStatus {
        let ax = AXIsProcessTrusted()
        let sr = CGPreflightScreenCaptureAccess()
        return PermissionStatus(accessibility: ax, screenRecording: sr)
    }

    @discardableResult
    static func requestAccessibilityPrompt() -> Bool {
        DispatchQueue.main.async {
            NSApp.activate(ignoringOtherApps: true)
        }
        let key = kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String
        let options = [key: true] as CFDictionary
        return AXIsProcessTrustedWithOptions(options)
    }

    @discardableResult
    static func requestScreenRecordingPrompt() -> Bool {
        DispatchQueue.main.async {
            NSApp.activate(ignoringOtherApps: true)
        }
        return CGRequestScreenCaptureAccess()
    }

    static func openAccessibilitySettings() {
        openPrivacyPane("Privacy_Accessibility")
    }

    static func openScreenRecordingSettings() {
        openPrivacyPane("Privacy_ScreenCapture")
    }

    static func openMicrophoneSettings() {
        openPrivacyPane("Privacy_Microphone")
    }

    static func openSpeechSettings() {
        openPrivacyPane("Privacy_SpeechRecognition")
    }

    private static func openPrivacyPane(_ pane: String) {
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?\(pane)") {
            DispatchQueue.main.async {
                NSWorkspace.shared.open(url)
            }
        }
    }

    /// Reveals LumenDesk.app in Finder so users can drag it directly into System Settings if macOS omits it.
    static func revealAppInFinder() {
        let bundleURL = Bundle.main.bundleURL
        DispatchQueue.main.async {
            NSWorkspace.shared.activateFileViewerSelecting([bundleURL])
        }
    }

    /// Clears stale ad-hoc TCC entries for LumenDesk's bundle ID and relaunches cleanly.
    static func resetStaleTCCAndRelaunch() {
        for service in ["Accessibility", "ScreenCapture"] {
            let p = Process()
            p.executableURL = URL(fileURLWithPath: "/usr/bin/tccutil")
            p.arguments = ["reset", service, bundleID]
            try? p.run()
            p.waitUntilExit()
        }
        relaunchApp()
    }

    /// Cleanly relaunches LumenDesk.app so newly granted Screen Recording permissions activate immediately.
    static func relaunchApp() {
        let bundlePath = Bundle.main.bundleURL.path
        let escaped = bundlePath.replacingOccurrences(of: "'", with: "'\\''")
        let p = Process()
        p.executableURL = URL(fileURLWithPath: "/bin/sh")
        p.arguments = ["-c", "sleep 0.6 && /usr/bin/open -n '\(escaped)'"]
        try? p.run()
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.15) {
            NSApp.terminate(nil)
        }
    }
}
