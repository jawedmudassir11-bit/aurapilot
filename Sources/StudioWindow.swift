import SwiftUI
import AppKit
import Combine
import CoreGraphics

enum StudioSection: String, CaseIterable, Identifiable {
    case overview = "Overview"
    case aura = "Lumen Aura"
    case live = "Live View"
    case game = "Game Mode"
    case voice = "Voice & Audio"
    case apps = "Work & Apps"
    case safety = "Safety & MCP"

    var id: String { rawValue }
    var icon: String {
        switch self {
        case .overview: return "sparkles"
        case .aura: return "paintpalette.fill"
        case .live: return "display"
        case .game: return "gamecontroller.fill"
        case .voice: return "waveform.circle.fill"
        case .apps: return "square.grid.2x2.fill"
        case .safety: return "shield.checkered"
        }
    }
}

final class StudioViewModel: ObservableObject {
    @Published var mode: String = "idle"
    @Published var statusText: String = "Idle"
    @Published var paused: Bool = false
    @Published var glowActive: Bool = false
    @Published var manualGlow: Bool = false
    @Published var cursorX: Double = 0
    @Published var cursorY: Double = 0
    @Published var frontApp: String = "—"
    @Published var displaysCount: Int = 1
    @Published var displays: [(id: CGDirectDisplayID, label: String)] = []
    @Published var selectedDisplayID: CGDirectDisplayID = CGMainDisplayID()
    @Published var recentActions: [ActionLogEntry] = []
    @Published var heldKeys: [String] = []
    @Published var frameDiffPct: Double = 0
    @Published var permAX: Bool = false
    @Published var permSR: Bool = false
    @Published var runningApps: [RunningAppInfo] = []
    @Published var windows: [WindowInfo] = []
    @Published var clipboardText: String = ""
    @Published var liveImage: NSImage?
    @Published var liveStreaming: Bool = false

    private var pollTimer: Timer?
    private var liveTimer: Timer?
    private var liveInFlight = false

    init() {
        refresh()
        pollTimer = Timer.scheduledTimer(withTimeInterval: 1.2, repeats: true) { [weak self] _ in
            self?.refresh()
        }
        GameEngine.shared.onHeldKeysChanged = { [weak self] keys in
            DispatchQueue.main.async { self?.heldKeys = keys }
        }
    }

    deinit {
        pollTimer?.invalidate()
        liveTimer?.invalidate()
    }

    func refresh() {
        let p = Permissions.status()
        permAX = p.accessibility
        permSR = p.screenRecording
        AudioAndVoiceEngine.shared.refreshPermissions()

        mode = AppState.shared.currentMode.rawValue
        statusText = AppState.shared.currentStatusText
        paused = AppState.shared.isPaused
        glowActive = AppState.shared.isGlowVisible
        manualGlow = AppState.shared.manualGlow
        let cur = InputController.shared.currentCursor()
        cursorX = Double(cur.x)
        cursorY = Double(cur.y)
        frontApp = NSWorkspace.shared.frontmostApplication?.localizedName ?? "—"
        recentActions = Array(AppState.shared.recentActionsSnapshot.suffix(20).reversed())
        heldKeys = GameEngine.shared.heldKeys()
        frameDiffPct = ScreenCapturer.shared.lastFrameDiffPct()

        var list: [(CGDirectDisplayID, String)] = []
        var cnt: UInt32 = 0
        CGGetActiveDisplayList(0, nil, &cnt)
        if cnt > 0 {
            var ids = [CGDirectDisplayID](repeating: 0, count: Int(cnt))
            CGGetActiveDisplayList(cnt, &ids, &cnt)
            for (idx, id) in ids.enumerated() {
                let b = CGDisplayBounds(id)
                let mainTag = (id == CGMainDisplayID()) ? "Main" : "Ext \(idx)"
                list.append((id, "\(mainTag) · \(Int(b.width))×\(Int(b.height))"))
            }
        }
        displays = list
        displaysCount = list.count
        if !list.contains(where: { $0.0 == selectedDisplayID }), let first = list.first {
            selectedDisplayID = first.0
        }
    }

    func refreshAppsAndWindows() {
        runningApps = AppManager.shared.runningApps()
        windows = AppManager.shared.visibleWindows()
        clipboardText = AppManager.shared.readClipboard()
    }

    func setLiveStreaming(_ on: Bool) {
        liveStreaming = on
        liveTimer?.invalidate()
        liveTimer = nil
        if on {
            let interval = max(0.08, 1.0 / max(1.0, min(15.0, AuraConfig.shared.streamFPS)))
            liveTimer = Timer.scheduledTimer(withTimeInterval: interval, repeats: true) { [weak self] _ in
                self?.captureLiveOnce()
            }
            captureLiveOnce()
        }
    }

    func captureLiveOnce() {
        guard !liveInFlight, Permissions.status().screenRecording else { return }
        liveInFlight = true
        let targetID = selectedDisplayID
        ScreenCapturer.shared.captureFrame(
            format: "jpeg",
            maxWidth: 960,
            quality: 0.72,
            includeOverlay: true,
            displayID: targetID
        ) { [weak self] res in
            defer { self?.liveInFlight = false }
            if case .success(let (data, _)) = res, let img = NSImage(data: data) {
                DispatchQueue.main.async { self?.liveImage = img }
            }
        }
    }
}

final class StudioWindowController {
    static let shared = StudioWindowController()
    private var window: NSWindow?

    private init() {}

    func show() {
        DispatchQueue.main.async {
            if let existing = self.window {
                existing.makeKeyAndOrderFront(nil)
                NSApp.activate(ignoringOtherApps: true)
                return
            }
            let root = StudioRootView()
            let hosting = NSHostingController(rootView: root)
            let win = NSWindow(
                contentRect: NSRect(x: 0, y: 0, width: 1020, height: 700),
                styleMask: [.titled, .closable, .miniaturizable, .resizable, .fullSizeContentView],
                backing: .buffered,
                defer: false
            )
            win.title = "LumenDesk Studio"
            win.titlebarAppearsTransparent = true
            win.isReleasedWhenClosed = false
            win.minSize = NSSize(width: 900, height: 600)
            win.center()
            win.contentViewController = hosting
            win.backgroundColor = NSColor(srgbRed: 0.06, green: 0.085, blue: 0.13, alpha: 1.0)
            self.window = win
            win.makeKeyAndOrderFront(nil)
            NSApp.activate(ignoringOtherApps: true)
        }
    }
}

private func colorFromHex(_ hex: String) -> Color {
    Color(nsColor: NSColor.fromHex(hex))
}

private let ldIndigo = Color(nsColor: NSColor(srgbRed: 0.22, green: 0.38, blue: 0.91, alpha: 1.0)) // #3861E8
private let ldBlue = Color(nsColor: NSColor(srgbRed: 0.094, green: 0.58, blue: 0.96, alpha: 1.0))  // #1894F5
private let ldCyan = Color(nsColor: NSColor(srgbRed: 0.129, green: 0.847, blue: 0.969, alpha: 1.0)) // #21D8F7
private let ldSky = Color(nsColor: NSColor(srgbRed: 0.537, green: 0.788, blue: 0.973, alpha: 1.0))  // #89C9F8
private var ldGradient: LinearGradient {
    LinearGradient(colors: [ldIndigo, ldBlue, ldCyan], startPoint: .bottomLeading, endPoint: .topTrailing)
}

/// Exact LumenDesk logo mark rendered natively in SwiftUI (rounded open frame + 4-point sparkle)
private struct LumenLogoMark: View {
    var size: CGFloat = 28

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: size * 0.25, style: .continuous)
                .trim(from: 0.0, to: 0.83)
                .rotation(.degrees(26))
                .stroke(ldGradient, style: StrokeStyle(lineWidth: max(2.2, size * 0.105), lineCap: .round, lineJoin: .round))
                .frame(width: size * 0.72, height: size * 0.62)
                .offset(x: -size * 0.05, y: size * 0.07)

            Image(systemName: "sparkle")
                .font(.system(size: size * 0.42, weight: .bold))
                .foregroundStyle(ldGradient)
                .offset(x: size * 0.27, y: -size * 0.24)
        }
        .frame(width: size, height: size)
    }
}

struct StudioRootView: View {
    @StateObject private var vm = StudioViewModel()
    @ObservedObject private var cfg = AuraConfig.shared
    @ObservedObject private var voice = AudioAndVoiceEngine.shared
    @State private var selection: StudioSection = .overview

    var body: some View {
        NavigationSplitView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 11) {
                    ZStack {
                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                            .fill(Color(nsColor: NSColor(srgbRed: 0.09, green: 0.11, blue: 0.15, alpha: 1.0)))
                            .overlay(RoundedRectangle(cornerRadius: 10, style: .continuous).stroke(ldSky.opacity(0.22), lineWidth: 0.8))
                        LumenLogoMark(size: 26)
                    }
                    .frame(width: 36, height: 36)
                    VStack(alignment: .leading, spacing: 1) {
                        HStack(spacing: 0) {
                            Text("Lumen").foregroundStyle(.white)
                            Text("Desk").foregroundStyle(ldSky)
                        }
                        .font(.system(size: 14.5, weight: .bold))
                        Text("Studio Control")
                            .font(.system(size: 10.5))
                            .foregroundStyle(.secondary)
                    }
                    Spacer()
                }
                .padding(.horizontal, 14)
                .padding(.top, 10)
                .padding(.bottom, 16)

                VStack(spacing: 4) {
                    ForEach(StudioSection.allCases) { section in
                        let active = (selection == section)
                        Button {
                            selection = section
                        } label: {
                            HStack(spacing: 10) {
                                Image(systemName: section.icon)
                                    .font(.system(size: 13.5, weight: active ? .semibold : .regular))
                                    .foregroundStyle(active ? ldCyan : Color.white.opacity(0.76))
                                    .frame(width: 18)
                                Text(section.rawValue)
                                    .font(.system(size: 13, weight: active ? .semibold : .medium))
                                    .foregroundStyle(active ? .white : Color.white.opacity(0.80))
                                Spacer()
                            }
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8.5)
                            .background(
                                Group {
                                    if active {
                                        RoundedRectangle(cornerRadius: 10, style: .continuous)
                                            .fill(LinearGradient(colors: [ldIndigo.opacity(0.32), ldBlue.opacity(0.26)], startPoint: .leading, endPoint: .trailing))
                                            .overlay(
                                                RoundedRectangle(cornerRadius: 10, style: .continuous)
                                                    .stroke(LinearGradient(colors: [ldCyan.opacity(0.65), ldBlue.opacity(0.35)], startPoint: .topLeading, endPoint: .bottomTrailing), lineWidth: 1.0)
                                            )
                                            .shadow(color: ldBlue.opacity(0.26), radius: 8)
                                    } else {
                                        Color.clear
                                    }
                                }
                            )
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, 10)

                Spacer()

                Divider().opacity(0.18).padding(.horizontal, 12).padding(.bottom, 10)

                VStack(alignment: .leading, spacing: 9) {
                    HStack(spacing: 7) {
                        Circle()
                            .fill(vm.paused ? Color.red : Color(nsColor: NSColor(srgbRed: 0.19, green: 0.82, blue: 0.35, alpha: 1.0)))
                            .frame(width: 7.5, height: 7.5)
                        Text(vm.paused ? "STOPPED" : (vm.glowActive ? vm.mode.uppercased() : "READY"))
                            .font(.system(size: 10.5, weight: .semibold))
                            .tracking(0.6)
                            .foregroundStyle(.secondary)
                        Spacer()
                    }
                    Button {
                        AppState.shared.setPaused(!vm.paused)
                    } label: {
                        HStack(spacing: 7) {
                            Image(systemName: vm.paused ? "play.fill" : "stop.fill")
                                .font(.system(size: 10.5, weight: .bold))
                            Text(vm.paused ? "Resume Control" : "Emergency Stop")
                                .font(.system(size: 12.5, weight: .semibold))
                        }
                        .foregroundStyle(.white)
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 9)
                        .background(
                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                .fill(vm.paused
                                    ? LinearGradient(colors: [Color.green.opacity(0.85), Color.green.opacity(0.70)], startPoint: .top, endPoint: .bottom)
                                    : LinearGradient(colors: [Color(nsColor: NSColor(srgbRed: 0.90, green: 0.27, blue: 0.23, alpha: 1.0)), Color(nsColor: NSColor(srgbRed: 0.72, green: 0.19, blue: 0.17, alpha: 1.0))], startPoint: .top, endPoint: .bottom))
                        )
                    }
                    .buttonStyle(.plain)
                }
                .padding(.horizontal, 12)
                .padding(.bottom, 14)
            }
            .background(
                ZStack {
                    Rectangle().fill(.ultraThinMaterial)
                    LinearGradient(
                        colors: [
                            Color(nsColor: NSColor(srgbRed: 0.082, green: 0.115, blue: 0.165, alpha: 0.72)),
                            Color(nsColor: NSColor(srgbRed: 0.068, green: 0.092, blue: 0.132, alpha: 0.80))
                        ],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                }
            )
            .navigationSplitViewColumnWidth(min: 196, ideal: 214, max: 236)
        } detail: {
            ZStack {
                Color(nsColor: NSColor(srgbRed: 0.072, green: 0.095, blue: 0.135, alpha: 1.0))
                    .ignoresSafeArea()
                RadialGradient(colors: [ldBlue.opacity(0.14), Color.clear], center: .topTrailing, startRadius: 40, endRadius: 520)
                    .ignoresSafeArea()
                RadialGradient(colors: [ldIndigo.opacity(0.12), Color.clear], center: .bottomLeading, startRadius: 40, endRadius: 480)
                    .ignoresSafeArea()

                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        switch selection {
                        case .overview: OverviewView(vm: vm, cfg: cfg, voice: voice, onOpenSafety: { selection = .safety })
                        case .aura: AuraStudioView(vm: vm, cfg: cfg)
                        case .live: LiveViewPanel(vm: vm, cfg: cfg)
                        case .game: GameModeView(vm: vm, cfg: cfg)
                        case .voice: VoiceAudioView(cfg: cfg, voice: voice)
                        case .apps: WorkAppsView(vm: vm, cfg: cfg)
                        case .safety: SafetyMCPView(vm: vm, voice: voice)
                        }
                    }
                    .padding(20)
                }
            }
        }
        .preferredColorScheme(.dark)
        .onChange(of: selection) { _, newVal in
            if newVal == .apps { vm.refreshAppsAndWindows() }
            if newVal == .live { vm.setLiveStreaming(true) }
            else { vm.setLiveStreaming(false) }
        }
    }
}

private struct CardBox<Content: View>: View {
    let title: String
    let icon: String
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 7) {
                Image(systemName: icon)
                    .foregroundStyle(ldSky)
                    .font(.system(size: 11.5, weight: .semibold))
                Text(title)
                    .font(.system(size: 10.5, weight: .semibold))
                    .textCase(.uppercase)
                    .tracking(0.65)
                    .foregroundStyle(Color.white.opacity(0.62))
            }
            content
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.white.opacity(0.042), in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).stroke(ldSky.opacity(0.16), lineWidth: 0.9))
    }
}

private struct OverviewView: View {
    @ObservedObject var vm: StudioViewModel
    @ObservedObject var cfg: AuraConfig
    @ObservedObject var voice: AudioAndVoiceEngine
    var onOpenSafety: () -> Void

    var body: some View {
        HStack(spacing: 18) {
            ZStack {
                Circle()
                    .fill(RadialGradient(colors: [ldBlue.opacity(0.28), ldIndigo.opacity(0.06), Color.clear], center: .center, startRadius: 8, endRadius: 42))
                    .frame(width: 78, height: 78)
                Circle()
                    .stroke(ldGradient, lineWidth: 2.2)
                    .frame(width: 68, height: 68)
                    .shadow(color: ldBlue.opacity(0.45), radius: 10)
                Circle()
                    .fill(Color(nsColor: NSColor(srgbRed: 0.08, green: 0.11, blue: 0.16, alpha: 0.92)))
                    .frame(width: 62, height: 62)
                LumenLogoMark(size: 38)
            }
            VStack(alignment: .leading, spacing: 5) {
                HStack(spacing: 0) {
                    Text("Lumen").foregroundStyle(.white)
                    Text("Desk").foregroundStyle(ldSky)
                    Text(" \(DesktopUpdater.localVersionName) · Liquid Glass").foregroundStyle(.white)
                }
                .font(.system(size: 19, weight: .bold))
                Text(vm.paused ? "Paused — press ⌃⌥⌘⎋ or click Resume" : "\(vm.mode.capitalized) · \(vm.statusText)")
                    .font(.system(size: 12.5))
                    .foregroundStyle(Color.white.opacity(0.68))
                HStack(spacing: 8) {
                    StatusPill(label: "Accessibility", icon: "figure.stand", ok: vm.permAX, action: onOpenSafety)
                    StatusPill(label: "Screen & Audio", icon: "display", ok: vm.permSR, action: onOpenSafety)
                    StatusPill(label: "Mic", icon: "mic", ok: voice.micAuthorized, action: onOpenSafety)
                    StatusPill(label: "Speech", icon: "waveform", ok: voice.speechAuthorized, action: onOpenSafety)
                }
                .padding(.top, 3)
            }
            Spacer()
        }
        .padding(.horizontal, 20)
        .padding(.vertical, 16)
        .background(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .fill(LinearGradient(colors: [ldIndigo.opacity(0.11), Color.white.opacity(0.035), ldCyan.opacity(0.07)], startPoint: .leading, endPoint: .trailing))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 18, style: .continuous)
                .stroke(LinearGradient(colors: [ldBlue.opacity(0.40), ldSky.opacity(0.18), ldCyan.opacity(0.35)], startPoint: .leading, endPoint: .trailing), lineWidth: 1.0)
        )

        CardBox(title: "Instant Reflex Command Bar (< 10ms)", icon: "bolt.fill") {
            InstantReflexBar()
        }

        CardBox(title: "Quick Actions", icon: "bolt.fill") {
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10), GridItem(.flexible(), spacing: 10)], spacing: 10) {
                QuickTileButton(title: vm.manualGlow ? "Border Aura: ON" : "Preview Border Aura", icon: "light.ribbon", highlighted: vm.manualGlow) {
                    AppState.shared.setManualGlow(!vm.manualGlow)
                }
                QuickTileButton(title: cfg.gameMode ? "Game Mode: ON" : "Enable Game Mode", icon: "gamecontroller", highlighted: cfg.gameMode) {
                    cfg.applyUpdates(["gameMode": !cfg.gameMode])
                }
                QuickTileButton(title: voice.isListening ? "Stop Voice Mic" : "Start Voice Mic", icon: voice.isListening ? "mic.slash" : "mic", highlighted: voice.isListening) {
                    if voice.isListening { voice.stopListening() } else { voice.startListening() }
                }
                QuickTileButton(title: "Speak Greeting", icon: "waveform", highlighted: false) {
                    AudioAndVoiceEngine.shared.speak("LumenDesk Studio \(DesktopUpdater.localVersionName) is ready.")
                }
                QuickTileButton(title: "Open Web HUD", icon: "macwindow", highlighted: false) {
                    let urlStr = "http://127.0.0.1:\(AppState.shared.port)/live?token=\(AppState.shared.token)"
                    if let url = URL(string: urlStr) { NSWorkspace.shared.open(url) }
                }
                QuickTileButton(title: "Release All Keys", icon: "keyboard", highlighted: false) {
                    GameEngine.shared.releaseAllKeys()
                }
            }
        }

        HStack(alignment: .top, spacing: 14) {
            CardBox(title: "Live Telemetry", icon: "circle.slash") {
                TelemetryRow(label: "Cursor", value: String(format: "(%.0f, %.0f)", vm.cursorX, vm.cursorY), on: true)
                TelemetryRow(label: "Frontmost App", value: vm.frontApp, on: true)
                TelemetryRow(label: "Displays Connected", value: "\(vm.displaysCount)", on: vm.displaysCount > 0)
            }
            .frame(maxWidth: .infinity)

            CardBox(title: "Recent Activity", icon: "list.bullet.rectangle") {
                if vm.recentActions.isEmpty {
                    Text("No actions yet — waiting for AI, voice, or clicks.")
                        .foregroundStyle(Color.white.opacity(0.54))
                        .font(.system(size: 12))
                        .padding(.vertical, 8)
                } else {
                    ForEach(vm.recentActions.prefix(5)) { item in
                        HStack {
                            Text(item.action).font(.caption.monospaced().bold()).foregroundStyle(ldCyan)
                            Text(item.detail).font(.caption).lineLimit(1).foregroundStyle(.white.opacity(0.85))
                            Spacer()
                        }
                    }
                }
            }
            .frame(maxWidth: .infinity)
        }
    }
}

private struct QuickTileButton: View {
    let title: String
    let icon: String
    let highlighted: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                Image(systemName: icon)
                    .font(.system(size: 12.5))
                    .foregroundStyle(highlighted ? ldCyan : Color.white.opacity(0.75))
                Text(title)
                    .font(.system(size: 12, weight: highlighted ? .semibold : .medium))
                    .foregroundStyle(.white)
                    .lineLimit(1)
                Spacer()
            }
            .padding(.horizontal, 12)
            .padding(.vertical, 10)
            .background(
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .fill(highlighted
                        ? LinearGradient(colors: [ldIndigo.opacity(0.32), ldBlue.opacity(0.28)], startPoint: .leading, endPoint: .trailing)
                        : LinearGradient(colors: [Color.white.opacity(0.05), Color.white.opacity(0.03)], startPoint: .top, endPoint: .bottom))
            )
            .overlay(
                RoundedRectangle(cornerRadius: 10, style: .continuous)
                    .stroke(highlighted ? ldCyan.opacity(0.65) : ldSky.opacity(0.16), lineWidth: highlighted ? 1.1 : 0.8)
            )
            .shadow(color: highlighted ? ldBlue.opacity(0.28) : .clear, radius: 7)
        }
        .buttonStyle(.plain)
    }
}

private struct TelemetryRow: View {
    let label: String
    let value: String
    let on: Bool

    var body: some View {
        HStack {
            Text(label).font(.system(size: 12.5)).foregroundStyle(Color.white.opacity(0.68))
            Text(value).font(.system(size: 12.5, weight: .semibold)).foregroundStyle(.white).lineLimit(1)
            Spacer()
            Capsule()
                .fill(Color.white.opacity(0.10))
                .frame(width: 24, height: 6)
                .overlay(alignment: on ? .trailing : .leading) {
                    Capsule().fill(on ? ldSky : Color.gray).frame(width: 11, height: 6)
                }
        }
        .padding(.vertical, 2)
    }
}

private struct InstantReflexBar: View {
    @State private var cmdText: String = ""
    @State private var lastStatus: String = "Try: walk forward · stop walking · turn left · open Safari · lumen theme · copy"

    var body: some View {
        VStack(alignment: .leading, spacing: 9) {
            HStack(spacing: 10) {
                TextField("Instant command (executes locally in <10ms)…", text: $cmdText)
                    .textFieldStyle(.plain)
                    .font(.system(size: 12.5))
                    .padding(.horizontal, 14)
                    .padding(.vertical, 9.5)
                    .background(Color.black.opacity(0.26), in: Capsule())
                    .overlay(Capsule().stroke(ldSky.opacity(0.18), lineWidth: 0.9))
                    .onSubmit(run)
                Button(action: run) {
                    Text("Execute")
                        .font(.system(size: 12.5, weight: .semibold))
                        .foregroundStyle(.white)
                        .padding(.horizontal, 20)
                        .padding(.vertical, 9.5)
                        .background(ldGradient, in: Capsule())
                        .shadow(color: ldBlue.opacity(0.32), radius: 8)
                }
                .buttonStyle(.plain)
            }
            Text(lastStatus)
                .font(.system(size: 10.5, design: .monospaced))
                .foregroundStyle(Color.white.opacity(0.60))
        }
    }

    private func run() {
        let q = cmdText
        cmdText = ""
        let res = ReflexEngine.shared.execute(q)
        lastStatus = res.executed
            ? "✓ \(res.detail) (\(String(format: "%.1f", res.latencyMs))ms)"
            : "No match: \(q)"
    }
}

private struct StatusPill: View {
    let label: String
    var icon: String = "circle.fill"
    let ok: Bool
    var action: () -> Void = {}

    var body: some View {
        Button(action: action) {
            HStack(spacing: 5) {
                Image(systemName: ok ? "checkmark.circle.fill" : icon)
                    .font(.system(size: 10))
                    .foregroundStyle(ok ? Color(nsColor: NSColor(srgbRed: 0.19, green: 0.82, blue: 0.35, alpha: 1.0)) : ldSky)
                Text(label)
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(Color.white.opacity(0.86))
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 4.5)
            .background(Color.white.opacity(0.06), in: Capsule())
            .overlay(Capsule().stroke(ok ? Color.green.opacity(0.45) : ldSky.opacity(0.20), lineWidth: 0.8))
        }
        .buttonStyle(.plain)
    }
}

private struct AuraStudioView: View {
    @ObservedObject var vm: StudioViewModel
    @ObservedObject var cfg: AuraConfig

    var body: some View {
        let p = colorFromHex(cfg.primaryHex)
        let s = colorFromHex(cfg.secondaryHex)
        let a = colorFromHex(cfg.accentHex)

        // Live preview card simulating the glowing monitor border
        ZStack {
            RoundedRectangle(cornerRadius: max(6, cfg.cornerRadius))
                .fill(Color.black.opacity(0.65))
                .frame(height: 140)
            RoundedRectangle(cornerRadius: max(6, cfg.cornerRadius))
                .stroke(
                    AngularGradient(colors: [p, s, a, p], center: .center),
                    lineWidth: max(2, min(14, cfg.borderThickness))
                )
                .shadow(color: p.opacity(0.85 * cfg.glowIntensity), radius: min(26, cfg.edgeGlowDepth * 0.35))
                .frame(height: 140)
            VStack(spacing: 6) {
                if cfg.showBadge {
                    HStack(spacing: 6) {
                        Circle().fill(p).frame(width: 7, height: 7)
                        Text("LumenDesk · Live Border Preview")
                            .font(.caption.bold())
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(Color.black.opacity(0.75), in: Capsule())
                    .overlay(Capsule().stroke(p.opacity(0.7), lineWidth: 1))
                }
                Text("Changes apply immediately to your real screen border")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(.horizontal, 4)

        CardBox(title: "Theme Presets", icon: "paintpalette.fill") {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 135), spacing: 10)], spacing: 10) {
                ForEach(AuraThemePreset.presets) { preset in
                    Button {
                        cfg.applyPreset(preset)
                        AppState.shared.setManualGlow(true, label: "\(preset.name) Preview")
                    } label: {
                        HStack(spacing: 8) {
                            LinearGradient(
                                colors: [colorFromHex(preset.primaryHex), colorFromHex(preset.secondaryHex)],
                                startPoint: .topLeading,
                                endPoint: .bottomTrailing
                            )
                            .frame(width: 22, height: 22)
                            .clipShape(Circle())
                            Text(preset.name).font(.caption.bold())
                            Spacer()
                        }
                        .padding(8)
                        .background(
                            cfg.themeID == preset.id ? colorFromHex(preset.primaryHex).opacity(0.22) : Color.white.opacity(0.05),
                            in: RoundedRectangle(cornerRadius: 10)
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 10)
                                .stroke(cfg.themeID == preset.id ? colorFromHex(preset.primaryHex) : Color.white.opacity(0.08), lineWidth: 1.5)
                        )
                    }
                    .buttonStyle(.plain)
                }
            }

            HStack(spacing: 22) {
                ColorPicker("Primary", selection: Binding(
                    get: { colorFromHex(cfg.primaryHex) },
                    set: { cfg.primaryHex = NSColor($0).toHex(); cfg.themeID = "custom" }
                ))
                ColorPicker("Secondary", selection: Binding(
                    get: { colorFromHex(cfg.secondaryHex) },
                    set: { cfg.secondaryHex = NSColor($0).toHex(); cfg.themeID = "custom" }
                ))
                ColorPicker("Accent", selection: Binding(
                    get: { colorFromHex(cfg.accentHex) },
                    set: { cfg.accentHex = NSColor($0).toHex(); cfg.themeID = "custom" }
                ))
                Spacer()
                Button(vm.manualGlow ? "Hide Preview" : "Show on Screen") {
                    AppState.shared.setManualGlow(!vm.manualGlow)
                }
                .buttonStyle(.borderedProminent)
            }
        }

        CardBox(title: "Geometry & Animation", icon: "slider.horizontal.3") {
            SliderRow(label: "Glow Intensity", value: $cfg.glowIntensity, range: 0.2...1.5, fmt: "%.2f")
            SliderRow(label: "Border Thickness", value: $cfg.borderThickness, range: 2...16, fmt: "%.1f pt")
            SliderRow(label: "Edge Glow Depth", value: $cfg.edgeGlowDepth, range: 24...120, fmt: "%.0f pt")
            SliderRow(label: "Orbit Speed (sec/lap)", value: $cfg.orbitSpeed, range: 1.2...9.0, fmt: "%.1f s")
            SliderRow(label: "Corner Radius", value: $cfg.cornerRadius, range: 0...34, fmt: "%.0f pt")
            SliderRow(label: "Fade Hold Time", value: $cfg.holdSeconds, range: 0.5...12.0, fmt: "%.1f s")
        }

        CardBox(title: "Visual & Audio Effects", icon: "sparkles") {
            Toggle("Turbo Zero-Lag Border (No FPS Drop in Games!)", isOn: $cfg.turboOverlay)
            Toggle("Floating Status Pill Badge", isOn: $cfg.showBadge)
            Toggle("Fading Cursor Trail", isOn: $cfg.showTrail)
            Toggle("Expanding Click Ripples", isOn: $cfg.showRipples)
            Toggle("Glow Across All Connected Displays", isOn: $cfg.multiDisplayGlow)
            Toggle("Audio-Reactive Aura Pulse (uses System Audio)", isOn: $cfg.audioReactive)
                .onChange(of: cfg.audioReactive) { _, on in
                    if on { AudioAndVoiceEngine.shared.startSystemAudioMonitor() }
                }
            Toggle("Subtle UI Sound Effects", isOn: $cfg.soundFX)
        }
    }
}

private struct SliderRow: View {
    let label: String
    @Binding var value: Double
    let range: ClosedRange<Double>
    let fmt: String

    var body: some View {
        HStack {
            Text(label).frame(width: 170, alignment: .leading).font(.callout)
            Slider(value: $value, in: range)
            Text(String(format: fmt, value))
                .font(.caption.monospacedDigit())
                .foregroundStyle(.secondary)
                .frame(width: 60, alignment: .trailing)
        }
    }
}

private struct LiveViewPanel: View {
    @ObservedObject var vm: StudioViewModel
    @ObservedObject var cfg: AuraConfig

    var body: some View {
        CardBox(title: "Native Live Screen Preview", icon: "display") {
            HStack {
                Picker("Display", selection: $vm.selectedDisplayID) {
                    ForEach(vm.displays, id: \.id) { d in
                        Text(d.label).tag(d.id)
                    }
                }
                .frame(maxWidth: 260)
                Spacer()
                Text("Motion: \(String(format: "%.1f%%", vm.frameDiffPct))")
                    .font(.caption.monospacedDigit())
                    .foregroundStyle(.cyan)
                Button(vm.liveStreaming ? "Pause Feed" : "Resume Feed") {
                    vm.setLiveStreaming(!vm.liveStreaming)
                }
                Button("Snap Frame") { vm.captureLiveOnce() }
            }

            SliderRow(label: "Stream FPS", value: $cfg.streamFPS, range: 1...15, fmt: "%.0f fps")
                .onChange(of: cfg.streamFPS) { _, _ in
                    if vm.liveStreaming { vm.setLiveStreaming(true) }
                }

            ZStack {
                RoundedRectangle(cornerRadius: 12)
                    .fill(Color.black.opacity(0.75))
                    .frame(minHeight: 340)
                if let img = vm.liveImage {
                    Image(nsImage: img)
                        .resizable()
                        .aspectRatio(contentMode: .fit)
                        .cornerRadius(10)
                        .overlay(
                            RoundedRectangle(cornerRadius: 10)
                                .stroke(vm.glowActive ? colorFromHex(cfg.primaryHex) : Color.white.opacity(0.12), lineWidth: vm.glowActive ? 2.5 : 1)
                        )
                } else {
                    VStack(spacing: 8) {
                        Image(systemName: vm.permSR ? "video.fill" : "exclamationmark.triangle.fill")
                            .font(.largeTitle)
                            .foregroundStyle(vm.permSR ? .cyan : .yellow)
                        Text(vm.permSR ? "Starting live capture…" : "Grant Screen & System Audio Recording permission to view live screen.")
                            .foregroundStyle(.secondary)
                    }
                }
            }
        }
    }
}

private struct GameModeView: View {
    @ObservedObject var vm: StudioViewModel
    @ObservedObject var cfg: AuraConfig
    @State private var score: Int = 0
    @State private var streak: Int = 0
    @State private var targetPos: CGPoint = CGPoint(x: 0.5, y: 0.5)
    @State private var gameRunning: Bool = false

    var body: some View {
        CardBox(title: "Game Mode Engine", icon: "gamecontroller.fill") {
            HStack {
                Toggle("Enable Game Mode (High-Speed Input + Raw Key Holds)", isOn: $cfg.gameMode)
                    .font(.headline)
                Spacer()
                Button("Release All Keys", role: .destructive) {
                    GameEngine.shared.releaseAllKeys()
                }
                .buttonStyle(.borderedProminent)
                .tint(.red)
            }
            SliderRow(label: "Relative Mouse Sensitivity", value: $cfg.gameMouseSensitivity, range: 0.3...3.0, fmt: "%.2fx")

            VStack(alignment: .leading, spacing: 6) {
                Text("Live Held Keys").font(.caption.bold()).foregroundStyle(.secondary)
                HStack(spacing: 8) {
                    ForEach(["w", "a", "s", "d", "shift", "space", "e", "q", "f"], id: \.self) { k in
                        let held = vm.heldKeys.contains(k)
                        Text(k.uppercased())
                            .font(.caption.monospaced().bold())
                            .padding(.horizontal, 12)
                            .padding(.vertical, 7)
                            .background(held ? colorFromHex(cfg.primaryHex) : Color.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 8))
                            .foregroundStyle(held ? .black : .white)
                    }
                }
            }

            HStack(spacing: 10) {
                Button("Test W Hold (0.4s)") {
                    DispatchQueue.global(qos: .userInitiated).async {
                        try? GameEngine.shared.keyHold("w", durationMs: 400)
                    }
                }
                .buttonStyle(.bordered)
                Button("Test Space Tap") {
                    DispatchQueue.global(qos: .userInitiated).async {
                        try? GameEngine.shared.keyHold("space", durationMs: 120)
                    }
                }
                .buttonStyle(.bordered)
                Button("Rapid Click Test (×3)") {
                    DispatchQueue.global(qos: .userInitiated).async {
                        try? GameEngine.shared.rapidClick(at: nil, button: "left", count: 3, intervalMs: 65)
                    }
                }
                .buttonStyle(.bordered)
            }
        }

        CardBox(title: "Aura Reflex Arena (Playable Target Game)", icon: "scope") {
            HStack {
                Text("Score: \(score)").font(.title3.bold()).foregroundStyle(colorFromHex(cfg.primaryHex))
                Text("Streak: \(streak)").font(.subheadline).foregroundStyle(.secondary)
                Spacer()
                Button(gameRunning ? "Reset Game" : "Start Game") {
                    score = 0; streak = 0; gameRunning = true
                    respawnTarget()
                }
                .buttonStyle(.borderedProminent)
            }
            GeometryReader { geo in
                ZStack {
                    RoundedRectangle(cornerRadius: 12)
                        .fill(Color.black.opacity(0.65))
                        .overlay(RoundedRectangle(cornerRadius: 12).stroke(colorFromHex(cfg.primaryHex).opacity(0.4), lineWidth: 1))
                    if gameRunning {
                        Circle()
                            .fill(RadialGradient(colors: [.white, colorFromHex(cfg.primaryHex), colorFromHex(cfg.accentHex)], center: .center, startRadius: 4, endRadius: 28))
                            .frame(width: 52, height: 52)
                            .shadow(color: colorFromHex(cfg.primaryHex), radius: 14)
                            .position(x: geo.size.width * targetPos.x, y: geo.size.height * targetPos.y)
                            .onTapGesture {
                                score += 10
                                streak += 1
                                AudioAndVoiceEngine.shared.playSound(.action)
                                respawnTarget()
                            }
                    } else {
                        Text("Click Start Game — then play yourself OR tell LumenDesk to spot & click the glowing orb!")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                            .padding()
                    }
                }
            }
            .frame(height: 220)
        }
    }

    private func respawnTarget() {
        targetPos = CGPoint(x: Double.random(in: 0.14...0.86), y: Double.random(in: 0.18...0.82))
    }
}

private struct VoiceAudioView: View {
    @ObservedObject var cfg: AuraConfig
    @ObservedObject var voice: AudioAndVoiceEngine
    @State private var ttsInput: String = "Hey! LumenDesk voice output is working great."
    @State private var newPhrase: String = ""
    @State private var newArg: String = ""
    @State private var newAction: String = "open_app"

    var body: some View {
        CardBox(title: "Voice Control (Microphone + Speech)", icon: "mic.fill") {
            HStack {
                Button {
                    if voice.isListening { voice.stopListening() } else { voice.startListening() }
                } label: {
                    Label(voice.isListening ? "Stop Listening" : "Start Voice Listening", systemImage: voice.isListening ? "mic.slash.fill" : "mic.fill")
                }
                .buttonStyle(.borderedProminent)
                .tint(voice.isListening ? .red : colorFromHex(cfg.primaryHex))

                Button("Grant Mic & Speech Permissions") {
                    voice.requestVoicePermissions()
                }
                .buttonStyle(.bordered)
                Spacer()
                StatusPill(label: "Mic", ok: voice.micAuthorized)
                StatusPill(label: "Speech", ok: voice.speechAuthorized)
            }

            HStack {
                Text("Mic Level").font(.caption).frame(width: 78, alignment: .leading)
                ProgressView(value: Double(voice.micLevel))
                    .tint(colorFromHex(cfg.primaryHex))
            }

            if !voice.lastTranscript.isEmpty {
                Text("Heard: \"\(voice.lastTranscript)\"").font(.callout).foregroundStyle(.cyan)
            }
            if !voice.lastCommandExecuted.isEmpty {
                Text("Last Action: \(voice.lastCommandExecuted)").font(.caption).foregroundStyle(.green)
            }
            if !voice.lastError.isEmpty {
                Text(voice.lastError).font(.caption).foregroundStyle(.yellow)
            }

            Picker("Voice Mode", selection: $cfg.voiceMode) {
                Text("Reflex (<10ms)").tag("reflex")
                Text("Live Dictation").tag("dictation")
                Text("Hybrid (AI Queue)").tag("hybrid")
            }
            .pickerStyle(.segmented)

            Toggle("Require Wake Phrase", isOn: $cfg.useWakePhrase)
            if cfg.useWakePhrase {
                TextField("Wake phrase (e.g., aura)", text: $cfg.wakePhrase)
                    .textFieldStyle(.roundedBorder)
            }
            Toggle("Auto-Speak Confirmations", isOn: $cfg.autoSpeakResponses)
        }

        CardBox(title: "Text-to-Speech Voice Output", icon: "waveform") {
            HStack {
                TextField("What should LumenDesk say aloud?", text: $ttsInput)
                    .textFieldStyle(.roundedBorder)
                Button("Speak") { voice.speak(ttsInput) }
                    .buttonStyle(.borderedProminent)
            }
        }

        CardBox(title: "System Audio Monitor", icon: "speaker.wave.3.fill") {
            HStack {
                Button(voice.isMonitoringSystemAudio ? "Stop Audio Monitor" : "Monitor System Audio") {
                    if voice.isMonitoringSystemAudio { voice.stopSystemAudioMonitor() }
                    else { voice.startSystemAudioMonitor() }
                }
                .buttonStyle(.bordered)
                Toggle("Pulse Aura Border with System Audio", isOn: $cfg.audioReactive)
                Spacer()
            }
            HStack {
                Text("System Audio").font(.caption).frame(width: 90, alignment: .leading)
                ProgressView(value: Double(voice.systemAudioLevel))
                    .tint(.green)
            }
        }

        CardBox(title: "Custom Voice Commands", icon: "text.bubble.fill") {
            ForEach(cfg.voiceCommands) { rule in
                HStack {
                    Text("\"\(rule.phrase)\"").font(.caption.bold()).foregroundStyle(.cyan)
                    Text("→ \(rule.action) \(rule.argument)").font(.caption).foregroundStyle(.secondary)
                    Spacer()
                    Button(role: .destructive) {
                        cfg.voiceCommands.removeAll { $0.id == rule.id }
                    } label: { Image(systemName: "trash") }
                    .buttonStyle(.borderless)
                }
            }
            HStack {
                TextField("Spoken phrase", text: $newPhrase).textFieldStyle(.roundedBorder)
                Picker("", selection: $newAction) {
                    Text("Open App").tag("open_app")
                    Text("Type Text").tag("type_text")
                    Text("Game ON").tag("game_on")
                    Text("Game OFF").tag("game_off")
                    Text("Aura ON").tag("glow_on")
                    Text("Aura OFF").tag("glow_off")
                }
                .frame(width: 115)
                TextField("App / text", text: $newArg).textFieldStyle(.roundedBorder)
                Button("Add") {
                    guard !newPhrase.trimmingCharacters(in: .whitespaces).isEmpty else { return }
                    cfg.voiceCommands.append(VoiceCommandRule(phrase: newPhrase.lowercased(), action: newAction, argument: newArg))
                    newPhrase = ""; newArg = ""
                }
            }
        }
    }
}

private struct WorkAppsView: View {
    @ObservedObject var vm: StudioViewModel
    @ObservedObject var cfg: AuraConfig
    @State private var launchName: String = "Journal"

    var body: some View {
        CardBox(title: "Quick Macros", icon: "command") {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 180), spacing: 10)], spacing: 10) {
                ForEach(cfg.macros) { macro in
                    Button {
                        AppManager.shared.runMacro(macro)
                    } label: {
                        HStack(spacing: 10) {
                            Image(systemName: macro.icon).foregroundStyle(.cyan)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(macro.name).font(.caption.bold())
                                Text(macro.description).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                            }
                            Spacer()
                        }
                        .padding(8)
                    }
                    .buttonStyle(.bordered)
                }
            }
        }

        CardBox(title: "App Launcher & Clipboard", icon: "app.badge") {
            HStack {
                TextField("App name (e.g., Journal, Notes, Safari)", text: $launchName)
                    .textFieldStyle(.roundedBorder)
                Button("Open") {
                    try? InputController.shared.openApp(launchName)
                }
                .buttonStyle(.borderedProminent)
                Button("Refresh Lists") { vm.refreshAppsAndWindows() }
                    .buttonStyle(.bordered)
            }
            HStack {
                TextField("Clipboard", text: $vm.clipboardText).textFieldStyle(.roundedBorder)
                Button("Set Clipboard") { AppManager.shared.writeClipboard(vm.clipboardText) }
            }
        }

        CardBox(title: "Running Apps (\(vm.runningApps.count))", icon: "square.grid.2x2.fill") {
            ForEach(vm.runningApps.prefix(14)) { app in
                HStack {
                    Circle().fill(app.isActive ? Color.green : Color.gray.opacity(0.4)).frame(width: 8, height: 8)
                    Text(app.name).font(.callout.bold())
                    Text(app.bundleId).font(.caption2.monospaced()).foregroundStyle(.secondary)
                    Spacer()
                    Button("Focus") { _ = try? AppManager.shared.perform(action: "focus", target: app.bundleId) }
                    Button("Hide") { _ = try? AppManager.shared.perform(action: "hide", target: app.bundleId) }
                    Button("Quit", role: .destructive) { _ = try? AppManager.shared.perform(action: "quit", target: app.bundleId) }
                }
                .font(.caption)
            }
        }

        CardBox(title: "Visible Windows (\(vm.windows.count))", icon: "macwindow.on.rectangle") {
            ForEach(vm.windows.prefix(10)) { w in
                HStack {
                    Text(w.ownerName).font(.caption.bold()).frame(width: 110, alignment: .leading)
                    Text(w.title.isEmpty ? "(Untitled)" : w.title).font(.caption).lineLimit(1)
                    Spacer()
                    Text("\(Int(w.width))×\(Int(w.height))").font(.caption2.monospacedDigit()).foregroundStyle(.secondary)
                }
            }
        }
    }
}

private struct SafetyMCPView: View {
    @ObservedObject var vm: StudioViewModel
    @ObservedObject var voice: AudioAndVoiceEngine
    @ObservedObject private var updater = DesktopUpdater.shared
    @ObservedObject private var keyPool = DesktopKeyPool.shared
    @ObservedObject private var hub = DesktopHubState.shared
    @State private var copied = false
    @State private var newKeysText = ""
    @State private var testingKeys = false

    var body: some View {
        CardBox(title: "macOS Permissions (Step-by-Step)", icon: "lock.shield.fill") {
            Text("Grant each permission below, then click Relaunch LumenDesk so Screen Recording activates immediately.")
                .font(.caption)
                .foregroundStyle(.secondary)
            PermRow(title: "1. Accessibility", desc: "Mouse, clicks, drags, typing, and Game Mode key holds", ok: vm.permAX) {
                Permissions.requestAccessibilityPrompt()
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { Permissions.openAccessibilitySettings() }
            }
            PermRow(title: "2. Screen & System Audio Recording", desc: "Live viewport, 10×10 grid, and 3× zoom-verify", ok: vm.permSR) {
                Permissions.requestScreenRecordingPrompt()
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { Permissions.openScreenRecordingSettings() }
            }
            PermRow(title: "3. Microphone", desc: "Voice commands and dictation", ok: voice.micAuthorized) {
                voice.requestVoicePermissions()
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { Permissions.openMicrophoneSettings() }
            }
            PermRow(title: "4. Speech Recognition", desc: "On-device Apple speech-to-text routing", ok: voice.speechAuthorized) {
                voice.requestVoicePermissions()
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { Permissions.openSpeechSettings() }
            }
            Divider().opacity(0.35)
            HStack(spacing: 8) {
                Button {
                    Permissions.relaunchApp()
                } label: {
                    Label("Relaunch LumenDesk", systemImage: "arrow.clockwise")
                }
                .buttonStyle(.borderedProminent)
                Button {
                    Permissions.revealAppInFinder()
                } label: {
                    Label("Reveal in Finder", systemImage: "folder")
                }
                .buttonStyle(.bordered)
                Button(role: .destructive) {
                    Permissions.resetStaleTCCAndRelaunch()
                } label: {
                    Label("Fix Stale Toggles", systemImage: "wrench.and.screwdriver")
                }
                .buttonStyle(.bordered)
            }
            Text("Tip: If LumenDesk doesn't appear in System Settings, click Reveal in Finder and drag LumenDesk.app straight into the list.")
                .font(.caption2)
                .foregroundStyle(.secondary)
        }

        CardBox(title: "In-App Auto-Updater (LumenDesk \(DesktopUpdater.localVersionName) Universal)", icon: "arrow.down.circle.fill") {
            HStack {
                Text(updater.statusText).font(.caption).foregroundStyle(.secondary)
                Spacer()
                Button("Check Updates") { updater.check(silent: false) }
                    .buttonStyle(.bordered)
                if updater.available != nil {
                    Button(updater.busy ? "Installing…" : "Update & Relaunch") {
                        updater.downloadAndInstall()
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(updater.busy)
                }
            }
            Text("4K 60 FPS SCStream ring buffer + 2×2 Motion Strip (`/api/motion_strip`) + Apple Vision OCR (`/api/ocr`) + 8 Universal Genre Brains (fair play).")
                .font(.caption2)
                .foregroundStyle(.secondary)
        }

        CardBox(title: "LumenDesk \(DesktopUpdater.localVersionName) Security, Offline AI & Multi-Device Hub", icon: "lock.shield") {
            Toggle("Privacy Shield (auto-pause banking/passwords)", isOn: $hub.privacyEnabled)
            Toggle("Safety Confirmation Gate (risky actions)", isOn: $hub.safetyGateEnabled)
            Picker("Permission Scope", selection: $hub.permissionScope) {
                Text("Full Control").tag("full")
                Text("Chrome Only").tag("chrome_only")
                Text("Read-Only Coach").tag("read_only")
                Text("No Terminal").tag("no_terminal")
            }
            Picker("Voice Style", selection: $hub.voiceStyle) {
                Text("Balanced").tag("balanced")
                Text("Gaming Callout").tag("gaming")
                Text("Study Detail").tag("study")
            }
            HStack {
                Text("Ollama Offline AI: \(hub.ollamaStatus)").font(.caption).foregroundStyle(.secondary)
                Spacer()
                Button("Probe Ollama") { hub.probeOllama { _ in } }.buttonStyle(.bordered)
            }
            Text("Timeline steps: \(hub.timelineCount) · API calls: \(hub.costCalls) · Pairing: `/api/pair_info` (token stays local).")
                .font(.caption2).foregroundStyle(.secondary)
        }

        CardBox(title: "API Key Pool & Latency Tester (\(keyPool.entries.count) saved)", icon: "key.fill") {
            HStack {
                TextField("Paste 1 or multiple AI Studio keys (local 0600)", text: $newKeysText)
                    .textFieldStyle(.roundedBorder)
                Button("Add") {
                    keyPool.addBulk(newKeysText)
                    newKeysText = ""
                }
                .buttonStyle(.borderedProminent)
                Button(testingKeys ? "Testing…" : "Test All") {
                    testingKeys = true
                    keyPool.benchmarkAll { testingKeys = false }
                }
                .buttonStyle(.bordered)
                .disabled(testingKeys || keyPool.entries.isEmpty)
            }
            ForEach(keyPool.entries) { e in
                HStack {
                    Text(e.masked).font(.caption.monospaced())
                    Spacer()
                    Text(e.latencyMs > 0 ? "\(e.status) · \(e.latencyMs)ms" : e.status)
                        .font(.caption2.bold())
                        .foregroundStyle(e.status == "READY" ? .cyan : .orange)
                    Button("Remove") { keyPool.remove(e.key) }.font(.caption2)
                }
            }
        }

        CardBox(title: "Universal Game Genre Brains (Zero Cheats)", icon: "gamecontroller.fill") {
            ForEach(UniversalDesktopGames.all) { g in
                HStack(alignment: .top) {
                    Text(g.title).font(.caption.bold()).frame(width: 150, alignment: .leading)
                    Text(g.summary).font(.caption2).foregroundStyle(.secondary)
                }
            }
        }

        CardBox(title: "Emergency Safety Controls", icon: "exclamationmark.octagon.fill") {
            LabeledContent("Global Kill Switch", value: "Control + Option + Command + Escape")
            LabeledContent("Alternate Kill Switch", value: "Control + Option + Command + S")
            LabeledContent("Local Loopback Only", value: "http://127.0.0.1:\(AppState.shared.port)")
            Text("Pressing the kill switch immediately stops all mouse/keyboard actions and releases any held Game Mode keys.")
                .font(.caption)
                .foregroundStyle(.secondary)
        }

        CardBox(title: "Connected AI (MCP Integration)", icon: "cable.connector") {
            Text("LumenDesk exposes 26 native MCP tools (vision, precision grid, zoom-verify, mouse, keyboard, Game Mode, reflexes, voice, apps, clipboard, and live ring customization).")
                .font(.caption)
                .foregroundStyle(.secondary)
            HStack {
                Button(copied ? "Copied MCP Snippet!" : "Copy MCP JSON Config") {
                    let snippet = """
                    {
                      "mcpServers": {
                        "lumendesk": {
                          "command": "/usr/bin/python3",
                          "args": ["<path-to-lumendesk>/mcp/lumendesk_mcp.py"]
                        }
                      }
                    }
                    """
                    AppManager.shared.writeClipboard(snippet)
                    copied = true
                    DispatchQueue.main.asyncAfter(deadline: .now() + 2.0) { copied = false }
                }
                .buttonStyle(.borderedProminent)

                Button("Open GitHub Repo") {
                    if let url = URL(string: "https://github.com/jawedmudassir11-bit/aurapilot") {
                        NSWorkspace.shared.open(url)
                    }
                }
                .buttonStyle(.bordered)
            }
        }
    }
}

private struct PermRow: View {
    let title: String
    let desc: String
    let ok: Bool
    let action: () -> Void

    var body: some View {
        HStack {
            Image(systemName: ok ? "checkmark.seal.fill" : "exclamationmark.triangle.fill")
                .foregroundStyle(ok ? .green : .yellow)
                .font(.title3)
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.callout.bold())
                Text(desc).font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            Button(ok ? "Open Settings" : "Grant Access", action: action)
                .buttonStyle(.bordered)
        }
    }
}
