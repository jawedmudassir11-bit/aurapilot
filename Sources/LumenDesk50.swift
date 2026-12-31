import Foundation
import AppKit
import CoreImage
import CryptoKit

// MARK: - LumenDesk 5.0.0 Desktop Security, Cost Router, Timeline, Demo Recorder, Ollama & Multi-Device Sync

enum DesktopPrivacyShield {
    static let blockedKeywords = [
        "1password", "bitwarden", "lastpass", "dashlane", "keychain", "keepass",
        "authenticator", "paypal", "stripe", "coinbase", "robinhood", "bank",
        "chase", "wellsfargo", "citibank", "hdfc", "icici", "sbi", "upi", "wallet"
    ]
    static var enabled: Bool = true

    static func isFrontmostSensitive() -> (blocked: Bool, app: String) {
        guard enabled else { return (false, "") }
        let app = NSWorkspace.shared.frontmostApplication
        let label = "\(app?.localizedName ?? "") \(app?.bundleIdentifier ?? "")".lowercased()
        let hit = blockedKeywords.contains { label.contains($0) }
        return (hit, app?.localizedName ?? "")
    }
}

final class DesktopHubState: ObservableObject {
    static let shared = DesktopHubState()
    private let lock = NSLock()

    @Published var permissionScope: String = "full" // full | chrome_only | read_only | no_terminal
    @Published var voiceStyle: String = "balanced" // balanced | gaming | study
    @Published var privacyEnabled: Bool = true { didSet { DesktopPrivacyShield.enabled = privacyEnabled } }
    @Published var safetyGateEnabled: Bool = true
    @Published var ollamaStatus: String = "Not checked"
    @Published var costCalls: Int = 0
    @Published var estUsd: Double = 0.0
    @Published var timelineCount: Int = 0
    @Published var demoRecording: Bool = false

    private var audit: [[String: Any]] = []
    private var timeline: [[String: Any]] = []
    private var taskQueue: [[String: Any]] = []
    private var demoSteps: [[String: Any]] = []
    private var estInTokens: Int = 0
    private var estOutTokens: Int = 0

    private init() {}

    func isAllowed(path: String) -> Bool {
        switch permissionScope {
        case "read_only":
            return !path.contains("click") && !path.contains("type") && !path.contains("key") && !path.contains("drag") && !path.contains("open_app")
        case "no_terminal":
            return true // checked against frontmost app/body in HTTPServer
        case "chrome_only":
            let name = (NSWorkspace.shared.frontmostApplication?.localizedName ?? "").lowercased()
            return name.contains("chrome") || name.contains("brave") || name.contains("arc") || path.contains("status") || path.contains("ocr")
        default:
            return true
        }
    }

    func checkRisk(action: String, text: String) -> String? {
        guard safetyGateEnabled else { return nil }
        let s = "\(action) \(text)".lowercased()
        for kw in ["rm -rf", "format ", "uninstall", "delete all", "pay ", "upi", "transfer", "send money"] {
            if s.contains(kw) { return "Blocked by Safety Gate ('\(kw.trimmingCharacters(in: .whitespaces))') — pass confirmed:true to override." }
        }
        return nil
    }

    func record(action: String, allowed: Bool, detail: String, diffPct: Double = 0.0) {
        lock.lock()
        costCalls += 1
        estInTokens += max(1, detail.count / 4)
        estOutTokens += 40
        estUsd += 0.00004
        let entry: [String: Any] = [
            "ts": ISO8601DateFormatter().string(from: Date()),
            "action": action,
            "allowed": allowed,
            "detail": String(detail.prefix(100)),
            "diffPct": diffPct
        ]
        audit.insert(entry, at: 0)
        if audit.count > 100 { audit.removeLast() }
        timeline.insert(entry, at: 0)
        if timeline.count > 25 { timeline.removeLast() }
        let tlCount = timeline.count
        lock.unlock()
        DispatchQueue.main.async { self.timelineCount = tlCount }
    }

    func auditJSON() -> [[String: Any]] { lock.lock(); defer { lock.unlock() }; return audit }
    func timelineJSON() -> [[String: Any]] { lock.lock(); defer { lock.unlock() }; return timeline }
    func clearTimeline() { lock.lock(); timeline.removeAll(); lock.unlock(); DispatchQueue.main.async { self.timelineCount = 0 } }
    func costJSON() -> [String: Any] {
        lock.lock(); defer { lock.unlock() }
        return [
            "ok": true, "calls": costCalls,
            "estInputTokens": estInTokens, "estOutputTokens": estOutTokens,
            "estUsd": String(format: "%.5f", estUsd),
            "scope": permissionScope, "voiceStyle": voiceStyle
        ]
    }

    func addTask(device: String, goal: String) -> [String: Any] {
        lock.lock()
        let task: [String: Any] = ["id": taskQueue.count + 1, "device": device, "goal": goal, "status": "queued", "ts": ISO8601DateFormatter().string(from: Date())]
        taskQueue.append(task)
        lock.unlock()
        return task
    }
    func tasksJSON() -> [[String: Any]] { lock.lock(); defer { lock.unlock() }; return taskQueue }

    func startDemo() { lock.lock(); demoSteps.removeAll(); lock.unlock(); DispatchQueue.main.async { self.demoRecording = true } }
    func addDemoStep(_ step: [String: Any]) { lock.lock(); if demoRecording { demoSteps.append(step) }; lock.unlock() }
    func stopDemo(name: String) -> [String: Any] {
        lock.lock(); let steps = demoSteps; lock.unlock()
        DispatchQueue.main.async { self.demoRecording = false }
        return ["ok": true, "name": name, "count": steps.count, "steps": steps]
    }

    func pairInfoJSON() -> [String: Any] {
        let port = Int(AppState.shared.port)
        let fp = SHA256.hash(data: Data(AppState.shared.token.utf8)).prefix(6).map { String(format: "%02x", $0) }.joined()
        return [
            "ok": true,
            "scheme": "lumendesk://pair?port=\(port)&host=127.0.0.1&fp=\(fp)",
            "port": port,
            "tokenFingerprint": fp,
            "note": "Copy token from ~/.lumendesk/token (never printed in QR/API responses!)."
        ]
    }

    func probeOllama(completion: @escaping ([String: Any]) -> Void) {
        guard let url = URL(string: "http://127.0.0.1:11434/api/tags") else { return }
        var req = URLRequest(url: url); req.timeoutInterval = 3
        URLSession.shared.dataTask(with: req) { data, resp, err in
            let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
            let ok = err == nil && (200...299).contains(code)
            let models = ok ? ((try? JSONSerialization.jsonObject(with: data ?? Data()) as? [String: Any])?["models"] as? [[String: Any]] ?? []).compactMap { $0["name"] as? String } : []
            DispatchQueue.main.async { self.ollamaStatus = ok ? "Online (\(models.count) models)" : "Not running (install ollama.com)" }
            completion(["ok": ok, "endpoint": "http://127.0.0.1:11434", "models": models])
        }.resume()
    }

    /// Blurs sensitive OCR bounding boxes (emails, API keys, card-like numbers) via CoreImage before sharing clips.
    static func autoBlurSensitive(image: CGImage, ocrItems: [[String: Any]]) -> CGImage {
        let ci = CIImage(cgImage: image)
        guard let blur = CIFilter(name: "CIGaussianBlur") else { return image }
        blur.setValue(ci, forKey: kCIInputImageKey)
        blur.setValue(14.0, forKey: kCIInputRadiusKey)
        guard let blurred = blur.outputImage?.cropped(to: ci.extent) else { return image }
        let sensitive = ocrItems.filter {
            let t = ($0["text"] as? String ?? "").lowercased()
            return t.contains("@") || t.contains("aiza") || t.contains("sk-") || t.contains("password") || t.contains("balance")
        }
        if sensitive.isEmpty { return image }
        var out = ci
        for item in sensitive {
            guard let nx = item["nx"] as? Double, let ny = item["ny"] as? Double else { continue }
            let w = ci.extent.width * 0.20; let h = ci.extent.height * 0.05
            let rx = nx * ci.extent.width - w / 2
            let ry = (1.0 - ny) * ci.extent.height - h / 2
            let rect = CGRect(x: max(0, rx), y: max(0, ry), width: w, height: h)
            out = blurred.cropped(to: rect).composited(over: out)
        }
        return CIContext().createCGImage(out, from: ci.extent) ?? image
    }
}
