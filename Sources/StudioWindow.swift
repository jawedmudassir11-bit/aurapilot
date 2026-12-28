import SwiftUI
import AppKit
import Combine
import CoreGraphics

enum StudioSection: String, CaseIterable, Identifiable {
    case overview = "Overview"
    case aura = "Aura Studio"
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
            win.title = "AuraPilot Studio"
            win.titlebarAppearsTransparent = true
            win.isReleasedWhenClosed = false
            win.minSize = NSSize(width: 860, height: 580)
            win.center()
            win.contentViewController = hosting
            win.backgroundColor = NSColor(srgbRed: 0.03, green: 0.05, blue: 0.11, alpha: 1.0)
            self.window = win
            win.makeKeyAndOrderFront(nil)
            NSApp.activate(ignoringOtherApps: true)
        }
    }
}

private func colorFromHex(_ hex: String) -> Color {
    Color(nsColor: NSColor.fromHex(hex))
}

struct StudioRootView: View {
    @StateObject private var vm = StudioViewModel()
    @ObservedObject private var cfg = AuraConfig.shared
    @ObservedObject private var voice = AudioAndVoiceEngine.shared
    @State private var selection: StudioSection = .overview

    var body: some View {
        NavigationSplitView {
            List(StudioSection.allCases, selection: $selection) { section in
                Label(section.rawValue, systemImage: section.icon)
                    .tag(section)
                    .padding(.vertical, 3)
            }
            .listStyle(.sidebar)
            .navigationSplitViewColumnWidth(min: 185, ideal: 205, max: 230)
            .safeAreaInset(edge: .bottom) {
                VStack(alignment: .leading, spacing: 8) {
                    HStack(spacing: 8) {
                        Circle()
                            .fill(vm.paused ? Color.red : (vm.glowActive ? colorFromHex(cfg.primaryHex) : Color.secondary.opacity(0.5)))
                            .frame(width: 8, height: 8)
                        Text(vm.paused ? "STOPPED" : (vm.glowActive ? vm.mode.uppercased() : "READY"))
                            .font(.caption.bold())
                            .foregroundStyle(.secondary)
                        Spacer()
                    }
                    Button {
                        AppState.shared.setPaused(!vm.paused)
                    } label: {
                        Label(vm.paused ? "Resume Control" : "Emergency Stop", systemImage: vm.paused ? "play.fill" : "stop.fill")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .tint(vm.paused ? .green : .red)
                }
                .padding(12)
            }
        } detail: {
            ZStack {
                LinearGradient(
                    colors: [
                        Color(nsColor: NSColor(srgbRed: 0.08, green: 0.11, blue: 0.17, alpha: 1.0)),
                        Color(nsColor: NSColor(srgbRed: 0.05, green: 0.07, blue: 0.12, alpha: 1.0))
                    ],
                    startPoint: .topLeading,
                    endPoint: .bottomTrailing
                )
                .ignoresSafeArea()

                ScrollView {
                    VStack(alignment: .leading, spacing: 16) {
                        switch selection {
                        case .overview: OverviewView(vm: vm, cfg: cfg, voice: voice)
                        case .aura: AuraStudioView(vm: vm, cfg: cfg)
                        case .live: LiveViewPanel(vm: vm, cfg: cfg)
                        case .game: GameModeView(vm: vm, cfg: cfg)
                        case .voice: VoiceAudioView(cfg: cfg, voice: voice)
                        case .apps: WorkAppsView(vm: vm, cfg: cfg)
                        case .safety: SafetyMCPView(vm: vm, voice: voice)
                        }
                    }
                    .padding(22)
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
                    .foregroundStyle(Color(nsColor: NSColor(srgbRed: 0.30, green: 0.64, blue: 1.0, alpha: 1.0)))
                    .font(.subheadline.weight(.semibold))
                Text(title)
                    .font(.caption.weight(.semibold))
                    .textCase(.uppercase)
                    .tracking(0.6)
                    .foregroundStyle(.secondary)
            }
            content
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.ultraThinMaterial, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(Color.white.opacity(0.14), lineWidth: 0.85))
    }
}

private struct OverviewView: View {
    @ObservedObject var vm: StudioViewModel
    @ObservedObject var cfg: AuraConfig
    @ObservedObject var voice: AudioAndVoiceEngine

    var body: some View {
        let primary = colorFromHex(cfg.primaryHex)
        HStack(spacing: 16) {
            ZStack {
                Circle()
                    .fill(RadialGradient(colors: [primary.opacity(0.55), primary.opacity(0.05)], center: .center, startRadius: 6, endRadius: 44))
                    .frame(width: 72, height: 72)
                Image(systemName: vm.paused ? "pause.circle.fill" : (cfg.gameMode ? "gamecontroller.fill" : "sparkles"))
                    .font(.system(size: 30, weight: .semibold))
                    .foregroundStyle(vm.paused ? .red : primary)
            }
            VStack(alignment: .leading, spacing: 4) {
                Text("AuraPilot 4.0 · Liquid Glass")
                    .font(.title2.weight(.semibold))
                Text(vm.paused ? "Paused — press ⌃⌥⌘⎋ or click Resume" : "\(vm.mode.capitalized) · \(vm.statusText)")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                HStack(spacing: 10) {
                    StatusPill(label: "Accessibility", ok: vm.permAX)
                    StatusPill(label: "Screen & Audio", ok: vm.permSR)
                    StatusPill(label: "Mic", ok: voice.micAuthorized)
                    StatusPill(label: "Speech", ok: voice.speechAuthorized)
                }
                .padding(.top, 4)
            }
            Spacer()
        }
        .padding(18)
        .background(Color.white.opacity(0.06), in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(vm.glowActive ? primary.opacity(0.75) : Color.white.opacity(0.1), lineWidth: vm.glowActive ? 1.8 : 1))

        CardBox(title: "Instant Reflex Command Bar (< 10ms)", icon: "bolt.circle.fill") {
            InstantReflexBar()
        }

        CardBox(title: "Quick Actions", icon: "bolt.fill") {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 10)], spacing: 10) {
                Button {
                    AppState.shared.setManualGlow(!vm.manualGlow)
                } label: {
                    Label(vm.manualGlow ? "Aura Preview: ON" : "Preview Border Aura", systemImage: "light.ribbon")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .tint(primary)

                Button {
                    cfg.applyUpdates(["gameMode": !cfg.gameMode])
                } label: {
                    Label(cfg.gameMode ? "Game Mode: ON" : "Enable Game Mode", systemImage: "gamecontroller")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)

                Button {
                    if voice.isListening { voice.stopListening() } else { voice.startListening() }
                } label: {
                    Label(voice.isListening ? "Stop Voice Mic" : "Start Voice Mic", systemImage: voice.isListening ? "mic.slash" : "mic.fill")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)

                Button {
                    AudioAndVoiceEngine.shared.speak("AuraPilot Studio is online and ready.")
                } label: {
                    Label("Speak Greeting", systemImage: "waveform")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)

                Button {
                    let urlStr = "http://127.0.0.1:\(AppState.shared.port)/live?token=\(AppState.shared.token)"
                    if let url = URL(string: urlStr) { NSWorkspace.shared.open(url) }
                } label: {
                    Label("Open Web HUD", systemImage: "safari")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)

                Button {
                    GameEngine.shared.releaseAllKeys()
                } label: {
                    Label("Release All Keys", systemImage: "keyboard")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
            }
        }

        HStack(spacing: 14) {
            CardBox(title: "Live Telemetry", icon: "gauge.with.dots.needle.33percent") {
                LabeledContent("Cursor", value: String(format: "(%.0f, %.0f)", vm.cursorX, vm.cursorY))
                LabeledContent("Frontmost App", value: vm.frontApp)
                LabeledContent("Displays Connected", value: "\(vm.displaysCount)")
                LabeledContent("Screen Motion Diff", value: String(format: "%.2f%%", vm.frameDiffPct))
                LabeledContent("Server Endpoint", value: "127.0.0.1:\(AppState.shared.port)")
            }
            CardBox(title: "Recent Activity", icon: "list.bullet.rectangle") {
                if vm.recentActions.isEmpty {
                    Text("No actions yet — waiting for AI, voice, or clicks.")
                        .foregroundStyle(.secondary)
                        .font(.caption)
                } else {
                    ForEach(vm.recentActions.prefix(6)) { item in
                        HStack {
                            Text(item.action).font(.caption.monospaced().bold()).foregroundStyle(primary)
                            Text(item.detail).font(.caption).lineLimit(1)
                            Spacer()
                        }
                    }
                }
            }
        }
    }
}

private struct InstantReflexBar: View {
    @State private var cmdText: String = ""
    @State private var lastStatus: String = "Try: walk forward · stop walking · turn left · open Safari · purple theme · copy"

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                TextField("Instant command (executes locally in <10ms)…", text: $cmdText)
                    .textFieldStyle(.roundedBorder)
                    .onSubmit(run)
                Button("Execute", action: run)
                    .buttonStyle(.borderedProminent)
            }
            Text(lastStatus)
                .font(.caption.monospaced())
                .foregroundStyle(.cyan)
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
    let ok: Bool
    var body: some View {
        HStack(spacing: 4) {
            Image(systemName: ok ? "checkmark.circle.fill" : "exclamationmark.circle.fill")
                .font(.caption2)
            Text(label).font(.caption2.bold())
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 3)
        .foregroundStyle(ok ? .green : .yellow)
        .background((ok ? Color.green : Color.yellow).opacity(0.14), in: Capsule())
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
                        Text("AuraPilot · Live Border Preview")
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
                        Text("Click Start Game — then play yourself OR tell AuraPilot to spot & click the glowing orb!")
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
    @State private var ttsInput: String = "Hey! AuraPilot voice output is working great."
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
                TextField("What should AuraPilot say aloud?", text: $ttsInput)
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
    @State private var copied = false

    var body: some View {
        CardBox(title: "macOS Permissions", icon: "lock.shield.fill") {
            PermRow(title: "Accessibility", desc: "Mouse, clicks, drags, typing, and Game Mode key holds", ok: vm.permAX) {
                Permissions.requestAccessibilityPrompt()
                Permissions.openAccessibilitySettings()
            }
            PermRow(title: "Screen & System Audio Recording", desc: "Live view, screenshots, frame diff, and audio-reactive aura", ok: vm.permSR) {
                Permissions.requestScreenRecordingPrompt()
                Permissions.openScreenRecordingSettings()
            }
            PermRow(title: "Microphone", desc: "Live voice commands and dictation", ok: voice.micAuthorized) {
                voice.requestVoicePermissions()
            }
            PermRow(title: "Speech Recognition", desc: "On-device / Apple speech-to-text command routing", ok: voice.speechAuthorized) {
                voice.requestVoicePermissions()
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
            Text("AuraPilot exposes 24 native MCP tools (vision, mouse, keyboard, Game Mode, voice, audio, windows, apps, clipboard, and live aura customization).")
                .font(.caption)
                .foregroundStyle(.secondary)
            HStack {
                Button(copied ? "Copied MCP Snippet!" : "Copy MCP JSON Config") {
                    let snippet = """
                    {
                      "mcpServers": {
                        "aurapilot": {
                          "command": "/usr/bin/python3",
                          "args": ["<path-to-aurapilot>/mcp/aurapilot_mcp.py"]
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
