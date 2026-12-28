import AppKit
import Foundation

final class AppDelegate: NSObject, NSApplicationDelegate {
    private var statusItem: NSStatusItem?
    private var statusMenuItem: NSMenuItem?
    private var glowMenuItem: NSMenuItem?
    private var pauseMenuItem: NSMenuItem?
    private var permAXItem: NSMenuItem?
    private var permSRItem: NSMenuItem?

    func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.setActivationPolicy(.accessory)

        GlowOverlayManager.shared.start()

        AppState.shared.onStateChanged = { [weak self] mode, text, glowActive in
            GlowOverlayManager.shared.applyState(mode: mode, text: text, active: glowActive)
            self?.updateStatusItem(mode: mode, text: text, glowActive: glowActive)
        }

        AppState.shared.onEmergencyStop = { NSSound.beep() }

        HotkeyMonitor.shared.start {
            let currentlyPaused = AppState.shared.isPaused
            AppState.shared.setPaused(!currentlyPaused, reason: currentlyPaused ? nil : "Stopped via ⌃⌥⌘⎋")
        }

        setupMenuBar()

        do {
            try HTTPServer.shared.start(port: AppState.shared.port)
            NSLog("AuraPilot listening on http://127.0.0.1:\(AppState.shared.port)")
        } catch {
            NSLog("Failed to start AuraPilot HTTP server: \(error.localizedDescription)")
        }

        let infoURL = AppState.shared.configDir.appendingPathComponent("server.json")
        let info: [String: Any] = [
            "pid": ProcessInfo.processInfo.processIdentifier,
            "port": Int(AppState.shared.port),
            "url": "http://127.0.0.1:\(AppState.shared.port)"
        ]
        if let data = try? JSONSerialization.data(withJSONObject: info, options: [.prettyPrinted]) {
            try? data.write(to: infoURL)
        }

        AppState.shared.notifyOverlay()
    }

    func applicationWillTerminate(_ notification: Notification) {
        HotkeyMonitor.shared.stop()
        HTTPServer.shared.stop()
    }

    private func setupMenuBar() {
        let item = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
        if let btn = item.button {
            if let img = NSImage(systemSymbolName: "cursorarrow.motionlines", accessibilityDescription: "AuraPilot") {
                img.isTemplate = true
                btn.image = img
            } else {
                btn.title = "AP"
            }
        }

        let menu = NSMenu()
        let titleItem = NSMenuItem(title: "AuraPilot", action: nil, keyEquivalent: "")
        titleItem.isEnabled = false
        menu.addItem(titleItem)

        let st = NSMenuItem(title: "Status: Idle", action: nil, keyEquivalent: "")
        st.isEnabled = false
        statusMenuItem = st
        menu.addItem(st)

        menu.addItem(NSMenuItem.separator())

        let liveItem = NSMenuItem(title: "Open Live Screen View…", action: #selector(openLiveView), keyEquivalent: "l")
        liveItem.target = self
        menu.addItem(liveItem)

        let glowItem = NSMenuItem(title: "Preview Blue Aura Glow", action: #selector(toggleGlowPreview), keyEquivalent: "g")
        glowItem.target = self
        glowMenuItem = glowItem
        menu.addItem(glowItem)

        let pauseItem = NSMenuItem(title: "Emergency Stop (⌃⌥⌘⎋)", action: #selector(togglePause), keyEquivalent: "")
        pauseItem.target = self
        pauseMenuItem = pauseItem
        menu.addItem(pauseItem)

        menu.addItem(NSMenuItem.separator())

        let axItem = NSMenuItem(title: "Grant Accessibility Permission…", action: #selector(requestAX), keyEquivalent: "")
        axItem.target = self
        permAXItem = axItem
        menu.addItem(axItem)

        let srItem = NSMenuItem(title: "Grant Screen Recording Permission…", action: #selector(requestSR), keyEquivalent: "")
        srItem.target = self
        permSRItem = srItem
        menu.addItem(srItem)

        menu.addItem(NSMenuItem.separator())

        let quitItem = NSMenuItem(title: "Quit AuraPilot", action: #selector(quitApp), keyEquivalent: "q")
        quitItem.target = self
        menu.addItem(quitItem)

        item.menu = menu
        statusItem = item
        refreshPermMenuLabels()
    }

    private func refreshPermMenuLabels() {
        let p = Permissions.status()
        permAXItem?.title = p.accessibility ? "Accessibility: Granted ✓" : "Grant Accessibility Permission…"
        permSRItem?.title = p.screenRecording ? "Screen Recording: Granted ✓" : "Grant Screen Recording Permission…"
    }

    private func updateStatusItem(mode: ControlMode, text: String, glowActive: Bool) {
        statusMenuItem?.title = "Status: \(mode.rawValue.capitalized) · \(text)"
        glowMenuItem?.title = AppState.shared.manualGlow ? "Turn Off Blue Aura Glow" : "Preview Blue Aura Glow"
        pauseMenuItem?.title = AppState.shared.isPaused ? "Resume AI Control (⌃⌥⌘⎋)" : "Emergency Stop (⌃⌥⌘⎋)"
        refreshPermMenuLabels()

        if let btn = statusItem?.button {
            let symbolName = AppState.shared.isPaused ? "pause.circle.fill" : (glowActive ? "sparkles" : "cursorarrow.motionlines")
            if let img = NSImage(systemSymbolName: symbolName, accessibilityDescription: "AuraPilot") {
                img.isTemplate = !glowActive
                btn.image = img
                btn.contentTintColor = glowActive ? NSColor(srgbRed: 0.05, green: 0.74, blue: 1.0, alpha: 1.0) : nil
            }
        }
    }

    @objc private func openLiveView() {
        let urlStr = "http://127.0.0.1:\(AppState.shared.port)/live?token=\(AppState.shared.token)"
        if let url = URL(string: urlStr) { NSWorkspace.shared.open(url) }
    }

    @objc private func toggleGlowPreview() {
        AppState.shared.setManualGlow(!AppState.shared.manualGlow)
    }

    @objc private func togglePause() {
        AppState.shared.setPaused(!AppState.shared.isPaused)
    }

    @objc private func requestAX() {
        Permissions.requestAccessibilityPrompt()
        Permissions.openAccessibilitySettings()
        refreshPermMenuLabels()
    }

    @objc private func requestSR() {
        Permissions.requestScreenRecordingPrompt()
        Permissions.openScreenRecordingSettings()
        refreshPermMenuLabels()
    }

    @objc private func quitApp() {
        NSApp.terminate(nil)
    }
}
