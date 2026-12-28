import Foundation
import CoreGraphics
import AppKit

enum ControlMode: String, Codable {
    case idle
    case active
    case moving
    case clicking
    case typing
    case capturing
    case paused
}

struct ActionLogEntry: Codable {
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
    private var _showBadge: Bool = true
    private var _showTrail: Bool = true
    private var _showRipples: Bool = true
    private var _glowIntensity: Double = 1.0
    private var _holdSeconds: Double = 2.0
    private var _lastActionTime: Date = .distantPast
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
        let envPort = ProcessInfo.processInfo.environment["AURAPILOT_PORT"]
        self.port = envPort.flatMap(UInt16.init) ?? 47921

        let home = FileManager.default.homeDirectoryForCurrentUser
        self.configDir = home.appendingPathComponent(".aurapilot", isDirectory: true)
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
        get { lock.lock(); defer { lock.unlock() }; return _showBadge }
        set {
            lock.lock(); _showBadge = newValue; lock.unlock()
            notifyOverlay()
        }
    }

    var showTrail: Bool {
        get { lock.lock(); defer { lock.unlock() }; return _showTrail }
        set { lock.lock(); _showTrail = newValue; lock.unlock() }
    }

    var showRipples: Bool {
        get { lock.lock(); defer { lock.unlock() }; return _showRipples }
        set { lock.lock(); _showRipples = newValue; lock.unlock() }
    }

    var glowIntensity: Double {
        get { lock.lock(); defer { lock.unlock() }; return _glowIntensity }
        set {
            let clamped = max(0.15, min(1.5, newValue))
            lock.lock(); _glowIntensity = clamped; lock.unlock()
            notifyOverlay()
        }
    }

    var manualGlow: Bool {
        lock.lock(); defer { lock.unlock() }
        return _manualGlow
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
        return _mode != .idle && Date().timeIntervalSince(_lastActionTime) <= _holdSeconds
    }

    func setPaused(_ paused: Bool, reason: String? = nil) {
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
            DispatchQueue.main.async {
                self.onEmergencyStop?()
            }
        }
    }

    func setSession(active: Bool, durationSeconds: Double? = nil, label: String? = nil) {
        lock.lock()
        if active && _paused {
            lock.unlock()
            return
        }
        _sessionActive = active
        if active {
            _sessionUntil = durationSeconds.map { Date().addingTimeInterval(max(1.0, $0)) }
            _mode = .active
            _statusText = label ?? "AI Control Active"
            _lastActionTime = Date()
        } else {
            _sessionUntil = nil
            if !_manualGlow {
                _mode = .idle
                _statusText = "Idle"
            }
        }
        lock.unlock()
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
            _mode = .active
            _statusText = label ?? "Blue Aura Preview"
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
        if let h = holdSeconds {
            _holdSeconds = max(0.5, min(30.0, h))
        }
        _actionCounter += 1
        appendLogLocked(ActionLogEntry(
            id: _actionCounter,
            timestamp: isoFormatter.string(from: Date()),
            action: action,
            detail: detail,
            mode: mode.rawValue
        ))
        let currentHold = _holdSeconds
        lock.unlock()
        notifyOverlay()
        scheduleIdleCheck(after: currentHold + 0.15)
    }

    func touchActionHold(extendHold: Double? = nil) {
        lock.lock()
        _lastActionTime = Date()
        if let h = extendHold {
            _holdSeconds = max(0.5, min(30.0, h))
        }
        let currentHold = _holdSeconds
        let activeMode = _mode
        lock.unlock()
        if activeMode != .idle {
            scheduleIdleCheck(after: currentHold + 0.15)
        }
    }

    func updateCursorPoint(_ point: CGPoint) {
        lock.lock()
        _cursorPoint = point
        lock.unlock()
    }

    private func appendLogLocked(_ entry: ActionLogEntry) {
        _recentActions.append(entry)
        if _recentActions.count > 120 {
            _recentActions.removeFirst(_recentActions.count - 120)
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
                if _mode != .active && Date().timeIntervalSince(_lastActionTime) >= _holdSeconds {
                    _mode = .active
                    _statusText = _manualGlow ? "Blue Aura Preview" : "AI Control Active"
                    shouldNotify = true
                } else if _mode != .active {
                    nextDelay = max(0.15, _holdSeconds - Date().timeIntervalSince(_lastActionTime) + 0.05)
                }
            } else {
                let elapsed = Date().timeIntervalSince(_lastActionTime)
                if elapsed >= _holdSeconds && _mode != .idle {
                    _mode = .idle
                    _statusText = "Idle"
                    shouldNotify = true
                } else if _mode != .idle {
                    nextDelay = max(0.15, _holdSeconds - elapsed + 0.05)
                }
            }
        }
        lock.unlock()

        if shouldNotify {
            notifyOverlay()
        }
        if let d = nextDelay {
            scheduleIdleCheck(after: d)
        }
    }

    func notifyOverlay() {
        lock.lock()
        let mode = _mode
        let text = _statusText
        let glow: Bool
        if _paused {
            glow = false
        } else if _manualGlow {
            glow = true
        } else if _sessionActive {
            if let until = _sessionUntil, Date() > until {
                _sessionActive = false
                _sessionUntil = nil
                glow = mode != .idle && Date().timeIntervalSince(_lastActionTime) <= _holdSeconds
            } else {
                glow = true
            }
        } else {
            glow = mode != .idle && Date().timeIntervalSince(_lastActionTime) <= _holdSeconds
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

        lock.lock()
        let mode = _mode.rawValue
        let statusText = _statusText
        let paused = _paused
        let sessionActive = _sessionActive
        let manualGlow = _manualGlow
        let showBadge = _showBadge
        let showTrail = _showTrail
        let showRipples = _showRipples
        let glowIntensity = _glowIntensity
        let holdSeconds = _holdSeconds
        let lastMs = _lastActionTime == .distantPast ? -1 : Int(Date().timeIntervalSince(_lastActionTime) * 1000)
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

        let glowActive = !paused && (manualGlow || sessionActive || (mode != "idle" && lastMs >= 0 && Double(lastMs) / 1000.0 <= holdSeconds))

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
            "name": "AuraPilot",
            "version": "1.0.0",
            "port": Int(port),
            "mode": mode,
            "statusText": statusText,
            "paused": paused,
            "glowActive": glowActive,
            "sessionActive": sessionActive,
            "manualGlow": manualGlow,
            "showBadge": showBadge,
            "showTrail": showTrail,
            "showRipples": showRipples,
            "glowIntensity": glowIntensity,
            "holdSeconds": holdSeconds,
            "lastActionMsAgo": lastMs,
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
                "screenRecording": perms.screenRecording
            ],
            "recentActions": actions,
            "killSwitch": "Control + Option + Command + Escape"
        ]
    }
}
