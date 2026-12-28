import Foundation
import AppKit
import CoreGraphics

struct RunningAppInfo: Identifiable {
    let id: Int32
    let name: String
    let bundleId: String
    let isActive: Bool
    let isHidden: Bool
}

struct WindowInfo: Identifiable {
    let id: UInt32
    let ownerName: String
    let title: String
    let pid: Int32
    let x: Double
    let y: Double
    let width: Double
    let height: Double
}

final class AppManager {
    static let shared = AppManager()
    private init() {}

    func runningApps() -> [RunningAppInfo] {
        return NSWorkspace.shared.runningApplications
            .filter { $0.activationPolicy == .regular }
            .map {
                RunningAppInfo(
                    id: $0.processIdentifier,
                    name: $0.localizedName ?? "App",
                    bundleId: $0.bundleIdentifier ?? "",
                    isActive: $0.isActive,
                    isHidden: $0.isHidden
                )
            }
            .sorted { $0.name.lowercased() < $1.name.lowercased() }
    }

    func runningAppsJSON() -> [[String: Any]] {
        return runningApps().map {
            [
                "pid": $0.id,
                "name": $0.name,
                "bundleId": $0.bundleId,
                "isActive": $0.isActive,
                "isHidden": $0.isHidden
            ]
        }
    }

    func visibleWindows() -> [WindowInfo] {
        guard let list = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements], kCGNullWindowID) as? [[String: Any]] else {
            return []
        }
        var results: [WindowInfo] = []
        for item in list {
            guard let layer = item[kCGWindowLayer as String] as? Int, layer == 0,
                  let bounds = item[kCGWindowBounds as String] as? [String: Any],
                  let w = bounds["Width"] as? Double, let h = bounds["Height"] as? Double,
                  w >= 80, h >= 60 else { continue }
            let x = bounds["X"] as? Double ?? 0
            let y = bounds["Y"] as? Double ?? 0
            let wid = (item[kCGWindowNumber as String] as? NSNumber)?.uint32Value ?? 0
            let pid = (item[kCGWindowOwnerPID as String] as? NSNumber)?.int32Value ?? 0
            let owner = (item[kCGWindowOwnerName as String] as? String) ?? "Unknown"
            let title = (item[kCGWindowName as String] as? String) ?? ""
            results.append(WindowInfo(id: wid, ownerName: owner, title: title, pid: pid, x: x, y: y, width: w, height: h))
        }
        return results
    }

    func visibleWindowsJSON() -> [[String: Any]] {
        return visibleWindows().map {
            [
                "windowId": $0.id,
                "ownerName": $0.ownerName,
                "title": $0.title,
                "pid": $0.pid,
                "bounds": ["x": $0.x, "y": $0.y, "width": $0.width, "height": $0.height]
            ]
        }
    }

    @discardableResult
    func perform(action: String, target: String) throws -> [String: Any] {
        let act = action.lowercased()
        let lowerTarget = target.lowercased()

        if act == "launch" || act == "open" {
            try InputController.shared.openApp(target)
            return ["ok": true, "action": act, "target": target]
        }

        if act == "open_url" {
            guard let url = URL(string: target) else {
                throw InputError.invalidParameter("Invalid URL: \(target)")
            }
            NSWorkspace.shared.open(url)
            AppState.shared.beginAction(action: "open_url", detail: "Opening URL", mode: .active)
            return ["ok": true, "action": act, "url": target]
        }

        let matched = NSWorkspace.shared.runningApplications.first {
            ($0.localizedName?.lowercased() == lowerTarget) ||
            ($0.bundleIdentifier?.lowercased() == lowerTarget) ||
            (String($0.processIdentifier) == target)
        }

        guard let app = matched else {
            if act == "focus" || act == "activate" {
                try InputController.shared.openApp(target)
                return ["ok": true, "action": "launch", "target": target]
            }
            throw InputError.appLaunchFailed("Running app not found: \(target)")
        }

        switch act {
        case "focus", "activate":
            app.unhide()
            app.activate(options: [])
            AppState.shared.beginAction(action: "app_focus", detail: "Focusing \(app.localizedName ?? target)", mode: .active)
        case "hide":
            app.hide()
            AppState.shared.beginAction(action: "app_hide", detail: "Hiding \(app.localizedName ?? target)", mode: .active)
        case "unhide":
            app.unhide()
        case "quit", "terminate":
            app.terminate()
            AppState.shared.beginAction(action: "app_quit", detail: "Quitting \(app.localizedName ?? target)", mode: .active)
        default:
            throw InputError.invalidParameter("Unknown app action: \(action)")
        }
        return ["ok": true, "action": act, "target": app.localizedName ?? target, "pid": app.processIdentifier]
    }

    func readClipboard() -> String {
        return NSPasteboard.general.string(forType: .string) ?? ""
    }

    func writeClipboard(_ text: String) {
        let pb = NSPasteboard.general
        pb.clearContents()
        pb.setString(text, forType: .string)
    }

    func runMacro(_ macro: WorkflowMacro) {
        DispatchQueue.global(qos: .userInitiated).async {
            if !macro.appName.isEmpty {
                try? InputController.shared.openApp(macro.appName)
                usleep(950_000)
            }
            if !macro.key.isEmpty {
                try? InputController.shared.pressKey(macro.key, modifiers: macro.modifiers)
            }
            AudioAndVoiceEngine.shared.playSound(.action)
        }
    }
}
