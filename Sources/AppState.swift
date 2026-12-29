import Foundation
import CoreGraphics
import AppKit

enum ControlMode: String, Codable {
    case idle
    case active
    case moving
    case clicking
    case typing
    case gaming
    case capturing
    case paused
}

struct ActionLogEntry: Codable, Identifiable {
    let id: Int
    let timestamp: String
    let action: String
    let detail: String
    let mode: String
}

final class AppState {
    static let shared = AppState()

    let port: UInt16
    let configDir: URL
    let tokenFileURL: URL
    let token: String

    private let lock = NSLock()
    private var _paused: Bool = false
    private var _sessionActive: Bool = false
    private var _sessionUntil: Date? = nil
    private var _manualGlow: Bool = false
    private var _lastActionTime: Date = .distantPast
    private var _lastCaptureTime: Date = .distantPast
    private var _mode: ControlMode = .idle
    private var _statusText: String = "Idle"
    private var _actionCounter: Int = 0
    private var _recentActions: [ActionLogEntry] = []
    private var _cursorPoint: CGPoint = .zero
    private var _idleTimer: Timer?
    private let isoFormatter: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f
    }()

    var onStateChanged: ((ControlMode, String, Bool) -> Void)?
    var onEmergencyStop: (() -> Void)?

    private init() {
        let envPort = ProcessInfo.processInfo.environment["LUMENDESK_PORT"]
        self.port = envPort.flatMap(UInt16.init) ?? 47921

        let home = FileManager.default.homeDirectoryForCurrentUser
        self.configDir = home.appendingPathComponent(".lumendesk", isDirectory: true)
        self.tokenFileURL = configDir.appendingPathComponent("token")

        try? FileManager.default.createDirectory(
            at: configDir,
            withIntermediateDirectories: true,
            attributes: [.posixPermissions: 0o700]
        )

        if let existing = try? String(contentsOf: tokenFileURL, encoding: .utf8)
            .trimmingCharacters(in: .whitespacesAndNewlines),
           existing.count >= 24 {
            self.token = existing
        } else if let legacy = try? String(contentsOf: home.appendingPathComponent(".aurapilot/token"), encoding: .utf8)
            .trimmingCharacters(in: .whitespacesAndNewlines),
           legacy.count >= 24 {
            self.token = legacy
            try? legacy.write(to: tokenFileURL, atomically: true, encoding: .utf8)
            try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: tokenFileURL.path)
        } else {
            var bytes = [UInt8](repeating: 0, count: 24)
            _ = SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes)
            let generated = bytes.map { String(format: "%02x", $0) }.joined()
            self.token = generated
            try? generated.write(to: tokenFileURL, atomically: true, encoding: .utf8)
            try? FileManager.default.setAttributes(
                [.posixPermissions: 0o600],
                ofItemAtPath: tokenFileURL.path
            )
        }
    }

    var isPaused: Bool {
        lock.lock(); defer { lock.unlock() }
        return _paused
    }

    var showBadge: Bool {
        get { AuraConfig.shared.showBadge }
        set { AuraConfig.shared.applyUpdates(["showBadge": newValue]) }
    }

    var showTrail: Bool {
        get { AuraConfig.shared.showTrail }
        set { AuraConfig.shared.applyUpdates(["showTrail": newValue]) }
    }

    var showRipples: Bool {
        get { AuraConfig.shared.showRipples }
        set { AuraConfig.shared.applyUpdates(["showRipples": newValue]) }
    }

    var glowIntensity: Double {
        get { AuraConfig.shared.glowIntensity }
        set { AuraConfig.shared.applyUpdates(["glowIntensity": newValue]) }
    }

    var manualGlow: Bool {
        lock.lock(); defer { lock.unlock() }
        return _manualGlow
    }

    var currentMode: ControlMode {
        lock.lock(); defer { lock.unlock() }
        return _mode
    }

    var currentStatusText: String {
        lock.lock(); defer { lock.unlock() }
        return _statusText
    }

    var recentActionsSnapshot: [ActionLogEntry] {
        lock.lock(); defer { lock.unlock() }
        return _recentActions
    }

    var isGlowVisible: Bool {
        lock.lock(); defer { lock.unlock() }
        if _paused { return false }
        if _manualGlow { return true }
        if _sessionActive {
            if let until = _sessionUntil, Date() > until {
                _sessionActive = false
                _sessionUntil = nil
            } else {
                return true
            }
        }
        let hold = AuraConfig.shared.holdSeconds
        let captureActive = Date().timeIntervalSince(_lastCaptureTime) <= max(2.2, min(4.0, hold))
        return captureActive || (_mode != .idle && Date().timeIntervalSince(_lastActionTime) <= hold)
    }

    func setPaused(_ paused: Bool, reason: String? = nil) {
        if paused {
            GameEngine.shared.releaseAllKeys()
        }
        lock.lock()
        _paused = paused
        if paused {
            _sessionActive = false
            _sessionUntil = nil
            _manualGlow = false
            _mode = .paused
            _statusText = reason ?? "Paused (Emergency Stop)"
            _actionCounter += 1
            appendLogLocked(ActionLogEntry(
                id: _actionCounter,
                timestamp: isoFormatter.string(from: Date()),
                action: "pause",
                detail: _statusText,
                mode: _mode.rawValue
            ))
        } else {
            _mode = .idle
            _statusText = "Ready"
            _actionCounter += 1
            appendLogLocked(ActionLogEntry(
                id: _actionCounter,
                timestamp: isoFormatter.string(from: Date()),
                action: "resume",
                detail: "Control resumed",
                mode: _mode.rawValue
            ))
        }
        lock.unlock()
        notifyOverlay()
        if paused {
            AudioAndVoiceEngine.shared.playSound(.pause)
            DispatchQueue.main.async { self.onEmergencyStop?() }
        }
    }

    func setSession(active: Bool, durationSeconds: Double? = nil, label: String? = nil) {
        lock.lock()
        if active && _paused {
            lock.unlock()
            return
        }
        let wasActive = _sessionActive
        _sessionActive = active
        if active {
            _sessionUntil = durationSeconds.map { Date().addingTimeInterval(max(1.0, $0)) }
            _mode = AuraConfig.shared.gameMode ? .gaming : .active
            _statusText = label ?? (AuraConfig.shared.gameMode ? "Game Mode Active" : "AI Control Active")
            _lastActionTime = Date()
        } else {
            _sessionUntil = nil
            if !_manualGlow {
                _mode = .idle
                _statusText = "Idle"
            }
        }
        lock.unlock()
        if active && !wasActive { AudioAndVoiceEngine.shared.playSound(.start) }
        notifyOverlay()
        if active {
            scheduleIdleCheck(after: durationSeconds.map { max(1.0, $0) + 0.1 } ?? 0)
        }
    }

    func setManualGlow(_ on: Bool, label: String? = nil) {
        lock.lock()
        _manualGlow = on
        if on {
            if _paused { _paused = false }
            _mode = AuraConfig.shared.gameMode ? .gaming : .active
            _statusText = label ?? "Aura Preview"
            _lastActionTime = Date()
        } else if !_sessionActive {
            _mode = .idle
            _statusText = "Idle"
        }
        lock.unlock()
        notifyOverlay()
    }

    func beginAction(action: String, detail: String, mode: ControlMode, holdSeconds: Double? = nil) {
        lock.lock()
        if _paused {
            lock.unlock()
            return
        }
        _mode = mode
        _statusText = detail
        _lastActionTime = Date()
        _actionCounter += 1
        appendLogLocked(ActionLogEntry(
            id: _actionCounter,
            timestamp: isoFormatter.string(from: Date()),
            action: action,
            detail: detail,
            mode: mode.rawValue
        ))
        let currentHold = holdSeconds ?? AuraConfig.shared.holdSeconds
        lock.unlock()
        notifyOverlay()
        scheduleIdleCheck(after: currentHold + 0.15)
    }

    func touchActionHold(extendHold: Double? = nil) {
        lock.lock()
        _lastActionTime = Date()
        let activeMode = _mode
        lock.unlock()
        let currentHold = extendHold ?? AuraConfig.shared.holdSeconds
        if activeMode != .idle {
            scheduleIdleCheck(after: currentHold + 0.15)
        }
    }

    /// Keeps the curved LumenDesk perimeter ring gently glowing whenever AI, Stream,
    /// Live Viewport, or MCP is actively viewing the screen, fading out smoothly when idle.
    func touchCaptureActivity(label: String = "Viewing Screen") {
        lock.lock()
        if _paused {
            lock.unlock()
            return
        }
        let now = Date()
        let wasCapturing = Date().timeIntervalSince(_lastCaptureTime) <= 2.4
        _lastCaptureTime = now
        let shouldNotify = !wasCapturing || _mode == .idle
        if _mode == .idle {
            _mode = .capturing
            _statusText = label
        }
        let hold = max(2.2, min(4.0, AuraConfig.shared.holdSeconds))
        lock.unlock()
        if shouldNotify { notifyOverlay() }
        scheduleIdleCheck(after: hold + 0.2)
    }

    func updateCursorPoint(_ point: CGPoint) {
        lock.lock()
        _cursorPoint = point
        lock.unlock()
    }

    private func appendLogLocked(_ entry: ActionLogEntry) {
        _recentActions.append(entry)
        if _recentActions.count > 160 {
            _recentActions.removeFirst(_recentActions.count - 160)
        }
    }

    private func scheduleIdleCheck(after delay: TimeInterval) {
        guard delay > 0 else { return }
        DispatchQueue.main.async { [weak self] in
            guard let self = self else { return }
            self._idleTimer?.invalidate()
            self._idleTimer = Timer.scheduledTimer(withTimeInterval: delay, repeats: false) { [weak self] _ in
                self?.evaluateIdleTransition()
            }
        }
    }

    private func evaluateIdleTransition() {
        var shouldNotify = false
        var nextDelay: TimeInterval? = nil
        let hold = AuraConfig.shared.holdSeconds

        lock.lock()
        if !_paused {
            if let until = _sessionUntil, Date() >= until {
                _sessionActive = false
                _sessionUntil = nil
                shouldNotify = true
            } else if let until = _sessionUntil {
                nextDelay = until.timeIntervalSinceNow + 0.1
            }

            if _sessionActive || _manualGlow {
                let targetMode: ControlMode = AuraConfig.shared.gameMode ? .gaming : .active
                if _mode != targetMode && Date().timeIntervalSince(_lastActionTime) >= hold {
                    _mode = targetMode
                    _statusText = _manualGlow ? "Aura Preview" : (AuraConfig.shared.gameMode ? "Game Mode Active" : "AI Control Active")
                    shouldNotify = true
                } else if _mode != targetMode {
                    nextDelay = max(0.15, hold - Date().timeIntervalSince(_lastActionTime) + 0.05)
                }
            } else {
                let capHold = max(2.2, min(4.0, hold))
                let actionElapsed = Date().timeIntervalSince(_lastActionTime)
                let captureElapsed = Date().timeIntervalSince(_lastCaptureTime)
                if captureElapsed < capHold && actionElapsed >= hold {
                    if _mode != .capturing {
                        _mode = .capturing
                        _statusText = "Viewing Screen"
                        shouldNotify = true
                    }
                    nextDelay = max(0.2, capHold - captureElapsed + 0.05)
                } else if actionElapsed >= hold && captureElapsed >= capHold && _mode != .idle {
                    _mode = .idle
                    _statusText = "Idle"
                    shouldNotify = true
                } else if _mode != .idle {
                    let rem = max(hold - actionElapsed, capHold - captureElapsed)
                    nextDelay = max(0.15, rem + 0.05)
                }
            }
        }
        lock.unlock()

        if shouldNotify { notifyOverlay() }
        if let d = nextDelay { scheduleIdleCheck(after: d) }
    }

    func notifyOverlay() {
        lock.lock()
        let mode = _mode
        let text = _statusText
        let hold = AuraConfig.shared.holdSeconds
        let glow: Bool
        let capHold = max(2.2, min(4.0, hold))
        if _paused {
            glow = false
        } else if _manualGlow {
            glow = true
        } else if _sessionActive {
            if let until = _sessionUntil, Date() > until {
                _sessionActive = false
                _sessionUntil = nil
                glow = Date().timeIntervalSince(_lastCaptureTime) <= capHold || (mode != .idle && Date().timeIntervalSince(_lastActionTime) <= hold)
            } else {
                glow = true
            }
        } else {
            glow = Date().timeIntervalSince(_lastCaptureTime) <= capHold || (mode != .idle && Date().timeIntervalSince(_lastActionTime) <= hold)
        }
        lock.unlock()

        DispatchQueue.main.async {
            self.onStateChanged?(mode, text, glow)
        }
    }

    func statusDictionary() -> [String: Any] {
        let perms = Permissions.status()
        let currentCursor = CGEvent(source: nil)?.location ?? _cursorPoint
        let front = NSWorkspace.shared.frontmostApplication
        let cfg = AuraConfig.shared

        lock.lock()
        let mode = _mode.rawValue
        let statusText = _statusText
        let paused = _paused
        let sessionActive = _sessionActive
        let manualGlow = _manualGlow
        let lastMs = _lastActionTime == .distantPast ? -1 : Int(Date().timeIntervalSince(_lastActionTime) * 1000)
        let lastCapMs = _lastCaptureTime == .distantPast ? -1 : Int(Date().timeIntervalSince(_lastCaptureTime) * 1000)
        let actions = _recentActions.suffix(30).map { entry -> [String: Any] in
            [
                "id": entry.id,
                "timestamp": entry.timestamp,
                "action": entry.action,
                "detail": entry.detail,
                "mode": entry.mode
            ]
        }
        lock.unlock()

        let capHold = max(2.2, min(4.0, cfg.holdSeconds))
        let captureActive = !paused && lastCapMs >= 0 && Double(lastCapMs) / 1000.0 <= capHold
        let glowActive = !paused && (manualGlow || sessionActive || captureActive || (mode != "idle" && lastMs >= 0 && Double(lastMs) / 1000.0 <= cfg.holdSeconds))

        let mainID = CGMainDisplayID()
        let mainBounds = CGDisplayBounds(mainID)
        var displays: [[String: Any]] = []
        var displayCount: UInt32 = 0
        CGGetActiveDisplayList(0, nil, &displayCount)
        if displayCount > 0 {
            var ids = [CGDirectDisplayID](repeating: 0, count: Int(displayCount))
            CGGetActiveDisplayList(displayCount, &ids, &displayCount)
            for id in ids {
                let b = CGDisplayBounds(id)
                displays.append([
                    "id": id,
                    "isMain": id == mainID,
                    "x": b.origin.x,
                    "y": b.origin.y,
                    "width": b.size.width,
                    "height": b.size.height,
                    "pixelsWide": CGDisplayPixelsWide(id),
                    "pixelsHigh": CGDisplayPixelsHigh(id)
                ])
            }
        }

        return [
            "ok": true,
            "name": "LumenDesk",
            "version": DesktopUpdater.localVersionName,
            "port": Int(port),
            "mode": mode,
            "statusText": statusText,
            "paused": paused,
            "glowActive": glowActive,
            "captureActive": captureActive,
            "sessionActive": sessionActive,
            "manualGlow": manualGlow,
            "gameMode": cfg.gameMode,
            "turboOverlay": cfg.turboOverlay,
            "voiceMode": cfg.voiceMode,
            "heldKeys": GameEngine.shared.heldKeys(),
            "showBadge": cfg.showBadge,
            "showTrail": cfg.showTrail,
            "showRipples": cfg.showRipples,
            "glowIntensity": cfg.glowIntensity,
            "themeID": cfg.themeID,
            "holdSeconds": cfg.holdSeconds,
            "lastActionMsAgo": lastMs,
            "frameDiffPct": ScreenCapturer.shared.lastFrameDiffPct(),
            "voiceListening": AudioAndVoiceEngine.shared.isListening,
            "systemAudioLevel": AudioAndVoiceEngine.shared.systemAudioLevel,
            "frontmostApp": [
                "name": front?.localizedName ?? "Unknown",
                "bundleId": front?.bundleIdentifier ?? ""
            ],
            "cursor": [
                "x": round(Double(currentCursor.x) * 10) / 10,
                "y": round(Double(currentCursor.y) * 10) / 10
            ],
            "mainDisplay": [
                "id": mainID,
                "x": mainBounds.origin.x,
                "y": mainBounds.origin.y,
                "width": mainBounds.size.width,
                "height": mainBounds.size.height
            ],
            "displays": displays,
            "permissions": [
                "accessibility": perms.accessibility,
                "screenRecording": perms.screenRecording,
                "microphone": AudioAndVoiceEngine.shared.micAuthorized,
                "speech": AudioAndVoiceEngine.shared.speechAuthorized
            ],
            "recentActions": actions,
            "killSwitch": "Control + Option + Command + Escape"
        ]
    }
}
