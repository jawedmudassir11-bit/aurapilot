import AppKit
import Foundation

final class AppDelegate: NSObject, NSApplicationDelegate {
    private var statusItem: NSStatusItem?
    private var statusMenuItem: NSMenuItem?
    private var glowMenuItem: NSMenuItem?
    private var gameMenuItem: NSMenuItem?
    private var voiceMenuItem: NSMenuItem?
    private var pauseMenuItem: NSMenuItem?
    private var permAXItem: NSMenuItem?
    private var permSRItem: NSMenuItem?

    func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.setActivationPolicy(.accessory)

        AuraConfig.shared.onConfigChanged = {
            GlowOverlayManager.shared.refreshTheme()
        }

        GlowOverlayManager.shared.start()

        AppState.shared.onStateChanged = { [weak self] mode, text, glowActive in
            GlowOverlayManager.shared.applyState(mode: mode, text: text, active: glowActive)
            self?.updateStatusItem(mode: mode, text: text, glowActive: glowActive)
        }

        AppState.shared.onEmergencyStop = {
            GameEngine.shared.releaseAllKeys()
            NSSound.beep()
        }

        HotkeyMonitor.shared.start {
            let currentlyPaused = AppState.shared.isPaused
            AppState.shared.setPaused(!currentlyPaused, reason: currentlyPaused ? nil : "Stopped via ⌃⌥⌘⎋")
        }

        setupMenuBar()

        do {
            try HTTPServer.shared.start(port: AppState.shared.port)
            NSLog("LumenDesk 2.0 listening on http://127.0.0.1:\(AppState.shared.port)")
        } catch {
            NSLog("Failed to start LumenDesk HTTP server: \(error.localizedDescription)")
        }

        let infoURL = AppState.shared.configDir.appendingPathComponent("server.json")
        let info: [String: Any] = [
            "pid": ProcessInfo.processInfo.processIdentifier,
            "port": Int(AppState.shared.port),
            "version": DesktopUpdater.localVersionName,
            "url": "http://127.0.0.1:\(AppState.shared.port)"
        ]
        if let data = try? JSONSerialization.data(withJSONObject: info, options: [.prettyPrinted]) {
            try? data.write(to: infoURL)
        }

        AppState.shared.notifyOverlay()
        StudioWindowController.shared.show()
    }

    func applicationWillTerminate(_ notification: Notification) {
        GameEngine.shared.releaseAllKeys()
        AudioAndVoiceEngine.shared.stopListening()
        AudioAndVoiceEngine.shared.stopSystemAudioMonitor()
        HotkeyMonitor.shared.stop()
        HTTPServer.shared.stop()
    }

    private func setupMenuBar() {
        let item = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
        if let btn = item.button {
            if let img = NSImage(systemSymbolName: "cursorarrow.motionlines", accessibilityDescription: "LumenDesk") {
                img.isTemplate = true
                btn.image = img
            } else {
                btn.title = "AP"
            }
        }

        let menu = NSMenu()
        let titleItem = NSMenuItem(title: "LumenDesk \(DesktopUpdater.localVersionName)", action: nil, keyEquivalent: "")
        titleItem.isEnabled = false
        menu.addItem(titleItem)

        let st = NSMenuItem(title: "Status: Idle", action: nil, keyEquivalent: "")
        st.isEnabled = false
        statusMenuItem = st
        menu.addItem(st)

        menu.addItem(NSMenuItem.separator())

        let studioItem = NSMenuItem(title: "Open LumenDesk Studio…", action: #selector(openStudio), keyEquivalent: ",")
        studioItem.target = self
        menu.addItem(studioItem)

        let liveItem = NSMenuItem(title: "Open Live Web HUD…", action: #selector(openLiveView), keyEquivalent: "l")
        liveItem.target = self
        menu.addItem(liveItem)

        let glowItem = NSMenuItem(title: "Preview Border Aura", action: #selector(toggleGlowPreview), keyEquivalent: "g")
        glowItem.target = self
        glowMenuItem = glowItem
        menu.addItem(glowItem)

        let gameItem = NSMenuItem(title: "Toggle Game Mode", action: #selector(toggleGameMode), keyEquivalent: "m")
        gameItem.target = self
        gameMenuItem = gameItem
        menu.addItem(gameItem)

        let voiceItem = NSMenuItem(title: "Start Voice Control", action: #selector(toggleVoice), keyEquivalent: "v")
        voiceItem.target = self
        voiceMenuItem = voiceItem
        menu.addItem(voiceItem)

        menu.addItem(NSMenuItem.separator())

        let pauseItem = NSMenuItem(title: "Emergency Stop (⌃⌥⌘⎋)", action: #selector(togglePause), keyEquivalent: "")
        pauseItem.target = self
        pauseMenuItem = pauseItem
        menu.addItem(pauseItem)

        menu.addItem(NSMenuItem.separator())

        let axItem = NSMenuItem(title: "Grant Accessibility Permission…", action: #selector(requestAX), keyEquivalent: "")
        axItem.target = self
        permAXItem = axItem
        menu.addItem(axItem)

        let srItem = NSMenuItem(title: "Grant Screen & Audio Permission…", action: #selector(requestSR), keyEquivalent: "")
        srItem.target = self
        permSRItem = srItem
        menu.addItem(srItem)

        let revealItem = NSMenuItem(title: "Reveal LumenDesk.app in Finder", action: #selector(revealApp), keyEquivalent: "")
        revealItem.target = self
        menu.addItem(revealItem)

        let relaunchItem = NSMenuItem(title: "Relaunch LumenDesk", action: #selector(relaunchApp), keyEquivalent: "r")
        relaunchItem.target = self
        menu.addItem(relaunchItem)

        menu.addItem(NSMenuItem.separator())

        let quitItem = NSMenuItem(title: "Quit LumenDesk", action: #selector(quitApp), keyEquivalent: "q")
        quitItem.target = self
        menu.addItem(quitItem)

        item.menu = menu
        statusItem = item
        refreshPermMenuLabels()
    }

    private func refreshPermMenuLabels() {
        let p = Permissions.status()
        permAXItem?.title = p.accessibility ? "Accessibility: Granted ✓" : "Grant Accessibility Permission…"
        permSRItem?.title = p.screenRecording ? "Screen & Audio: Granted ✓" : "Grant Screen & Audio Permission…"
    }

    private func updateStatusItem(mode: ControlMode, text: String, glowActive: Bool) {
        statusMenuItem?.title = "Status: \(mode.rawValue.capitalized) · \(text)"
        glowMenuItem?.title = AppState.shared.manualGlow ? "Turn Off Border Aura" : "Preview Border Aura"
        gameMenuItem?.title = AuraConfig.shared.gameMode ? "Game Mode: ON (Turn Off)" : "Enable Game Mode"
        voiceMenuItem?.title = AudioAndVoiceEngine.shared.isListening ? "Stop Voice Control" : "Start Voice Control"
        pauseMenuItem?.title = AppState.shared.isPaused ? "Resume AI Control (⌃⌥⌘⎋)" : "Emergency Stop (⌃⌥⌘⎋)"
        refreshPermMenuLabels()

        if let btn = statusItem?.button {
            let symbolName: String
            if AppState.shared.isPaused {
                symbolName = "pause.circle.fill"
            } else if AuraConfig.shared.gameMode && glowActive {
                symbolName = "gamecontroller.fill"
            } else if glowActive {
                symbolName = "sparkles"
            } else {
                symbolName = "cursorarrow.motionlines"
            }
            if let img = NSImage(systemSymbolName: symbolName, accessibilityDescription: "LumenDesk") {
                img.isTemplate = !glowActive
                btn.image = img
                btn.contentTintColor = glowActive ? NSColor.fromHex(AuraConfig.shared.primaryHex) : nil
            }
        }
    }

    @objc private func openStudio() { StudioWindowController.shared.show() }

    @objc private func openLiveView() {
        let urlStr = "http://127.0.0.1:\(AppState.shared.port)/live?token=\(AppState.shared.token)"
        if let url = URL(string: urlStr) { NSWorkspace.shared.open(url) }
    }

    @objc private func toggleGlowPreview() { AppState.shared.setManualGlow(!AppState.shared.manualGlow) }
    @objc private func toggleGameMode() { AuraConfig.shared.applyUpdates(["gameMode": !AuraConfig.shared.gameMode]) }
    @objc private func toggleVoice() {
        if AudioAndVoiceEngine.shared.isListening { AudioAndVoiceEngine.shared.stopListening() }
        else { AudioAndVoiceEngine.shared.startListening() }
    }
    @objc private func togglePause() { AppState.shared.setPaused(!AppState.shared.isPaused) }
    @objc private func requestAX() { Permissions.requestAccessibilityPrompt(); DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { Permissions.openAccessibilitySettings() }; refreshPermMenuLabels() }
    @objc private func requestSR() { Permissions.requestScreenRecordingPrompt(); DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { Permissions.openScreenRecordingSettings() }; refreshPermMenuLabels() }
    @objc private func revealApp() { Permissions.revealAppInFinder() }
    @objc private func relaunchApp() { Permissions.relaunchApp() }
    @objc private func quitApp() { NSApp.terminate(nil) }
}
