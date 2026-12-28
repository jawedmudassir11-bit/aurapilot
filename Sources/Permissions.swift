import Foundation
import ApplicationServices
import CoreGraphics
import AppKit

struct PermissionStatus {
    let accessibility: Bool
    let screenRecording: Bool
}

enum Permissions {
    static func status() -> PermissionStatus {
        let ax = AXIsProcessTrusted()
        let sr = CGPreflightScreenCaptureAccess()
        return PermissionStatus(accessibility: ax, screenRecording: sr)
    }

    @discardableResult
    static func requestAccessibilityPrompt() -> Bool {
        let key = kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String
        let options = [key: true] as CFDictionary
        return AXIsProcessTrustedWithOptions(options)
    }

    @discardableResult
    static func requestScreenRecordingPrompt() -> Bool {
        return CGRequestScreenCaptureAccess()
    }

    static func openAccessibilitySettings() {
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility") {
            NSWorkspace.shared.open(url)
        }
    }

    static func openScreenRecordingSettings() {
        if let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_ScreenCapture") {
            NSWorkspace.shared.open(url)
        }
    }
}
