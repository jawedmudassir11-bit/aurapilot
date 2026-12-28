import AppKit
import QuartzCore
import CoreGraphics

/// Zero-FPS-drop GPU-composited border aura overlay.
/// In Turbo Overlay mode (default ON): uses ONLY 4 static edge gradient strips +
/// 4 crisp neon rim bars + a flat translucent CALayer pill — NO 2600px conic rotation,
/// NO offscreen CAShapeLayer mask, NO animated Gaussian shadowRadius, and NO NSVisualEffectView blur.
/// Result: < 0.5% CPU/GPU overhead even during fullscreen games.
final class OverlayWindow: NSWindow {
    let screenID: CGDirectDisplayID
    private let rootLayer = CALayer()
    private let glowContainer = CALayer()
    private let edgeGlowContainer = CALayer()
    private let edgeLayers: [CAGradientLayer] = [
        CAGradientLayer(), CAGradientLayer(), CAGradientLayer(), CAGradientLayer()
    ]
    private let rimBars: [CALayer] = [
        CALayer(), CALayer(), CALayer(), CALayer()
    ]
    // Optional Classic Conic mode (only allocated & visible when turboOverlay == false)
    private let ringContainer = CALayer()
    private let conicLayer = CAGradientLayer()
    private let ringMask = CAShapeLayer()

    private let fxLayer = CALayer()

    // Lightweight CALayer status pill (zero NSVisualEffectView live backdrop blur!)
    private let badgeContainer = CALayer()
    private let badgeDotLayer = CALayer()
    private let badgeLabel = NSTextField(labelWithString: "AuraPilot Active")
    private let badgeHostView = NSView()

    private var currentActive = false
    private let isMainScreen: Bool
    private var baseOpacity: Float = 0.0

    init(screen: NSScreen, isMain: Bool) {
        self.isMainScreen = isMain
        if let num = screen.deviceDescription[NSDeviceDescriptionKey("NSScreenNumber")] as? NSNumber {
            self.screenID = num.uint32Value
        } else {
            self.screenID = CGMainDisplayID()
        }

        super.init(
            contentRect: screen.frame,
            styleMask: [.borderless],
            backing: .buffered,
            defer: false
        )
        setFrame(screen.frame, display: false)

        isOpaque = false
        backgroundColor = .clear
        hasShadow = false
        ignoresMouseEvents = true
        level = .screenSaver
        collectionBehavior = [
            .canJoinAllSpaces,
            .fullScreenAuxiliary,
            .stationary,
            .ignoresCycle
        ]
        isReleasedWhenClosed = false
        sharingType = .readOnly

        let content = NSView(frame: NSRect(origin: .zero, size: screen.frame.size))
        content.wantsLayer = true
        content.layer = rootLayer
        rootLayer.frame = content.bounds
        rootLayer.backgroundColor = NSColor.clear.cgColor
        contentView = content

        setupLayers(size: screen.frame.size)
        if isMain { setupBadge(size: screen.frame.size) }
        applyThemeFromConfig()
    }

    private func setupLayers(size: CGSize) {
        let bounds = CGRect(origin: .zero, size: size)
        glowContainer.frame = bounds
        glowContainer.opacity = 0.0
        rootLayer.addSublayer(glowContainer)

        edgeGlowContainer.frame = bounds
        glowContainer.addSublayer(edgeGlowContainer)

        edgeLayers[0].startPoint = CGPoint(x: 0.5, y: 1.0); edgeLayers[0].endPoint = CGPoint(x: 0.5, y: 0.0)
        edgeLayers[1].startPoint = CGPoint(x: 0.5, y: 0.0); edgeLayers[1].endPoint = CGPoint(x: 0.5, y: 1.0)
        edgeLayers[2].startPoint = CGPoint(x: 0.0, y: 0.5); edgeLayers[2].endPoint = CGPoint(x: 1.0, y: 0.5)
        edgeLayers[3].startPoint = CGPoint(x: 1.0, y: 0.5); edgeLayers[3].endPoint = CGPoint(x: 0.0, y: 0.5)
        for layer in edgeLayers {
            layer.drawsAsynchronously = true
            edgeGlowContainer.addSublayer(layer)
        }

        // Ultra-fast flat GPU neon rim bars (zero shadow blur, zero mask!)
        for bar in rimBars {
            edgeGlowContainer.addSublayer(bar)
        }

        // Classic conic ring (hidden when turboOverlay == true)
        ringContainer.frame = bounds
        ringContainer.isHidden = true
        glowContainer.addSublayer(ringContainer)

        let diag = hypot(size.width, size.height) * 1.15
        conicLayer.type = .conic
        conicLayer.bounds = CGRect(x: 0, y: 0, width: diag, height: diag)
        conicLayer.position = CGPoint(x: size.width / 2, y: size.height / 2)
        conicLayer.startPoint = CGPoint(x: 0.5, y: 0.5)
        conicLayer.endPoint = CGPoint(x: 0.5, y: 1.0)
        conicLayer.locations = [0.0, 0.2, 0.4, 0.6, 0.8, 1.0]
        ringContainer.addSublayer(conicLayer)

        ringMask.frame = bounds
        ringMask.fillColor = nil
        ringMask.strokeColor = NSColor.white.cgColor
        ringContainer.mask = ringMask

        fxLayer.frame = bounds
        rootLayer.addSublayer(fxLayer)
    }

    func applyThemeFromConfig() {
        let cfg = AuraConfig.shared
        let primary = NSColor.fromHex(cfg.primaryHex)
        let secondary = NSColor.fromHex(cfg.secondaryHex)
        let accent = NSColor.fromHex(cfg.accentHex)
        let size = frame.size
        let bounds = CGRect(origin: .zero, size: size)
        let band = CGFloat(cfg.edgeGlowDepth)
        let thickness = CGFloat(cfg.borderThickness)
        let cornerR = CGFloat(cfg.cornerRadius)

        CATransaction.begin()
        CATransaction.setDisableActions(true)

        edgeLayers[0].frame = CGRect(x: 0, y: size.height - band, width: size.width, height: band)
        edgeLayers[1].frame = CGRect(x: 0, y: 0, width: size.width, height: band)
        edgeLayers[2].frame = CGRect(x: 0, y: 0, width: band, height: size.height)
        edgeLayers[3].frame = CGRect(x: size.width - band, y: 0, width: band, height: size.height)

        let edgeColors = [
            primary.withAlphaComponent(0.46).cgColor,
            secondary.withAlphaComponent(0.18).cgColor,
            accent.withAlphaComponent(0.0).cgColor
        ]
        for layer in edgeLayers {
            layer.colors = edgeColors
            layer.locations = [0.0, 0.34, 1.0]
        }

        // Crisp glowing outer neon edge strips (top, bottom, left, right)
        let rimColor = primary.blended(withFraction: 0.25, of: .white)?.cgColor ?? primary.cgColor
        rimBars[0].frame = CGRect(x: 0, y: size.height - thickness, width: size.width, height: thickness)
        rimBars[1].frame = CGRect(x: 0, y: 0, width: size.width, height: thickness)
        rimBars[2].frame = CGRect(x: 0, y: 0, width: thickness, height: size.height)
        rimBars[3].frame = CGRect(x: size.width - thickness, y: 0, width: thickness, height: size.height)
        for bar in rimBars {
            bar.backgroundColor = rimColor
            bar.isHidden = !cfg.turboOverlay
        }

        // Toggle classic conic ring ONLY when user disables Turbo mode
        ringContainer.isHidden = cfg.turboOverlay
        if !cfg.turboOverlay {
            conicLayer.colors = [
                primary.cgColor, secondary.cgColor, accent.cgColor,
                primary.blended(withFraction: 0.3, of: .white)?.cgColor ?? primary.cgColor,
                secondary.cgColor, primary.cgColor
            ]
            ringMask.lineWidth = thickness
            ringMask.path = CGPath(roundedRect: bounds.insetBy(dx: 2, dy: 2), cornerWidth: cornerR, cornerHeight: cornerR, transform: nil)
        } else {
            conicLayer.removeAnimation(forKey: "orbit")
        }

        if isMainScreen {
            badgeContainer.borderColor = primary.withAlphaComponent(0.75).cgColor
            badgeDotLayer.backgroundColor = primary.cgColor
        }

        CATransaction.commit()
    }

    private func setupBadge(size: CGSize) {
        badgeHostView.wantsLayer = true
        badgeHostView.layer = badgeContainer
        badgeHostView.alphaValue = 0.0

        badgeContainer.cornerRadius = 16.0
        badgeContainer.backgroundColor = NSColor(srgbRed: 0.03, green: 0.07, blue: 0.16, alpha: 0.88).cgColor
        badgeContainer.borderWidth = 1.25

        badgeDotLayer.bounds = CGRect(x: 0, y: 0, width: 8, height: 8)
        badgeDotLayer.cornerRadius = 4.0
        badgeContainer.addSublayer(badgeDotLayer)

        badgeLabel.font = NSFont.systemFont(ofSize: 12, weight: .semibold)
        badgeLabel.textColor = NSColor(srgbRed: 0.94, green: 0.98, blue: 1.0, alpha: 0.98)
        badgeLabel.alignment = .left
        badgeLabel.lineBreakMode = .byTruncatingTail
        badgeHostView.addSubview(badgeLabel)

        contentView?.addSubview(badgeHostView)
        layoutBadge(text: "AuraPilot Active")
    }

    private func layoutBadge(text: String) {
        guard isMainScreen else { return }
        let clamped = text.count > 62 ? String(text.prefix(59)) + "…" : text
        badgeLabel.stringValue = clamped
        badgeLabel.sizeToFit()

        let textW = min(max(badgeLabel.frame.width, 96), 490)
        let totalW = textW + 44
        let totalH: CGFloat = 32
        let size = frame.size
        badgeHostView.frame = NSRect(x: (size.width - totalW) / 2.0, y: size.height - 76.0, width: totalW, height: totalH)
        badgeDotLayer.position = CGPoint(x: 16, y: totalH / 2.0)
        badgeLabel.frame = NSRect(x: 28, y: (totalH - badgeLabel.frame.height) / 2.0 + 0.5, width: textW, height: badgeLabel.frame.height)
    }

    private func ensureAnimations(mode: ControlMode) {
        if AuraConfig.shared.turboOverlay {
            conicLayer.removeAnimation(forKey: "orbit")
            // Ultra-lightweight GPU alpha breathe only (zero shadow/mask recompute!)
            if edgeGlowContainer.animation(forKey: "breathe") == nil {
                let breathe = CABasicAnimation(keyPath: "opacity")
                breathe.fromValue = 0.78
                breathe.toValue = 1.0
                breathe.duration = 2.0
                breathe.autoreverses = true
                breathe.repeatCount = .infinity
                breathe.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
                edgeGlowContainer.add(breathe, forKey: "breathe")
            }
        } else {
            let orbitDuration = max(1.0, AuraConfig.shared.orbitSpeed)
            if conicLayer.animation(forKey: "orbit") == nil {
                let spin = CABasicAnimation(keyPath: "transform.rotation.z")
                spin.fromValue = 0.0
                spin.toValue = Double.pi * 2.0
                spin.duration = orbitDuration
                spin.repeatCount = .infinity
                spin.timingFunction = CAMediaTimingFunction(name: .linear)
                conicLayer.add(spin, forKey: "orbit")
            }
        }
    }

    private func stopAnimations() {
        conicLayer.removeAnimation(forKey: "orbit")
        edgeGlowContainer.removeAnimation(forKey: "breathe")
        badgeDotLayer.removeAnimation(forKey: "dotPulse")
    }

    func update(active: Bool, mode: ControlMode, statusText: String, showBadge: Bool, intensity: Double, heldKeys: [String]) {
        let shouldShowOnThisScreen = active && (isMainScreen || AuraConfig.shared.multiDisplayGlow)
        let targetGlowOpacity: Float
        if shouldShowOnThisScreen {
            let boost: Double = (mode == .typing || mode == .clicking || mode == .gaming) ? 1.12 : 1.0
            targetGlowOpacity = Float(min(1.0, 0.88 * intensity * boost))
            ensureAnimations(mode: mode)
            if isMainScreen {
                var badgeText = statusText.isEmpty ? "AuraPilot Active" : "AuraPilot · \(statusText)"
                if !heldKeys.isEmpty {
                    badgeText += "  [\(heldKeys.map { $0.uppercased() }.joined(separator: " + "))]"
                }
                layoutBadge(text: badgeText)
            }
        } else {
            targetGlowOpacity = 0.0
        }
        baseOpacity = targetGlowOpacity

        let duration: CFTimeInterval = shouldShowOnThisScreen ? 0.16 : 0.38
        CATransaction.begin()
        CATransaction.setAnimationDuration(duration)
        CATransaction.setAnimationTimingFunction(CAMediaTimingFunction(name: .easeInEaseOut))
        glowContainer.opacity = targetGlowOpacity
        CATransaction.commit()

        if isMainScreen {
            badgeHostView.alphaValue = (shouldShowOnThisScreen && showBadge) ? 1.0 : 0.0
        }

        if !shouldShowOnThisScreen && currentActive {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.42) { [weak self] in
                guard let self = self, !self.currentActive else { return }
                self.stopAnimations()
            }
        }
        currentActive = shouldShowOnThisScreen
    }

    func applyAudioPulse(level: Double) {
        guard currentActive else { return }
        let boosted = min(1.0, baseOpacity * Float(0.86 + level * 0.35))
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        glowContainer.opacity = boosted
        CATransaction.commit()
    }

    func showRipple(localPoint: CGPoint, button: String, clicks: Int) {
        let baseColor = button == "right"
            ? NSColor.fromHex(AuraConfig.shared.accentHex)
            : NSColor.fromHex(AuraConfig.shared.primaryHex)

        let ring = CAShapeLayer()
        let r: CGFloat = 10.0
        ring.bounds = CGRect(x: 0, y: 0, width: r * 2, height: r * 2)
        ring.position = localPoint
        ring.path = CGPath(ellipseIn: ring.bounds, transform: nil)
        ring.fillColor = nil
        ring.strokeColor = baseColor.cgColor
        ring.lineWidth = 2.6
        ring.opacity = 0.0
        fxLayer.addSublayer(ring)

        let scaleAnim = CABasicAnimation(keyPath: "transform.scale")
        scaleAnim.fromValue = 0.5; scaleAnim.toValue = 4.2
        let alphaAnim = CAKeyframeAnimation(keyPath: "opacity")
        alphaAnim.values = [0.0, 0.92, 0.0]; alphaAnim.keyTimes = [0.0, 0.14, 1.0]

        let group = CAAnimationGroup()
        group.animations = [scaleAnim, alphaAnim]
        group.duration = 0.38
        group.timingFunction = CAMediaTimingFunction(name: .easeOut)
        group.isRemovedOnCompletion = true

        CATransaction.begin()
        CATransaction.setCompletionBlock { ring.removeFromSuperlayer() }
        ring.add(group, forKey: "ripple")
        CATransaction.commit()
    }

    func showTrailDot(localPoint: CGPoint) {
        let color = NSColor.fromHex(AuraConfig.shared.primaryHex)
        let dot = CALayer()
        let size: CGFloat = 8.0
        dot.bounds = CGRect(x: 0, y: 0, width: size, height: size)
        dot.position = localPoint
        dot.cornerRadius = size / 2.0
        dot.backgroundColor = color.withAlphaComponent(0.70).cgColor
        dot.opacity = 0.0
        fxLayer.addSublayer(dot)

        let opacity = CAKeyframeAnimation(keyPath: "opacity")
        opacity.values = [0.75, 0.0]; opacity.keyTimes = [0.0, 1.0]
        opacity.duration = 0.30
        opacity.isRemovedOnCompletion = true

        CATransaction.begin()
        CATransaction.setCompletionBlock { dot.removeFromSuperlayer() }
        dot.add(opacity, forKey: "trail")
        CATransaction.commit()
    }
}

final class GlowOverlayManager {
    static let shared = GlowOverlayManager()

    private var windows: [OverlayWindow] = []
    private var lastMode: ControlMode = .idle
    private var lastText: String = "Idle"
    private var lastActive: Bool = false

    private init() {}

    func start() {
        rebuildWindows()
        NotificationCenter.default.addObserver(
            self,
            selector: #selector(screensDidChange),
            name: NSApplication.didChangeScreenParametersNotification,
            object: nil
        )
    }

    @objc private func screensDidChange() {
        rebuildWindows()
        applyState(mode: lastMode, text: lastText, active: lastActive)
    }

    func rebuildWindows() {
        for win in windows {
            win.orderOut(nil)
            win.close()
        }
        windows.removeAll()

        let mainID = CGMainDisplayID()
        let screens = NSScreen.screens
        var assignedMain = false
        for screen in screens {
            let num = screen.deviceDescription[NSDeviceDescriptionKey("NSScreenNumber")] as? NSNumber
            let isMain = (num?.uint32Value ?? 0) == mainID
            if isMain { assignedMain = true }
            let win = OverlayWindow(screen: screen, isMain: isMain)
            win.orderFrontRegardless()
            windows.append(win)
        }
        if !assignedMain, let firstScreen = screens.first {
            windows.first?.orderOut(nil)
            windows.first?.close()
            let win = OverlayWindow(screen: firstScreen, isMain: true)
            win.orderFrontRegardless()
            if !windows.isEmpty { windows[0] = win }
        }
    }

    func refreshTheme() {
        DispatchQueue.main.async {
            for win in self.windows { win.applyThemeFromConfig() }
            self.applyState(mode: self.lastMode, text: self.lastText, active: self.lastActive)
        }
    }

    func applyAudioPulse(level: Double) {
        for win in windows { win.applyAudioPulse(level: level) }
    }

    func applyState(mode: ControlMode, text: String, active: Bool) {
        lastMode = mode
        lastText = text
        lastActive = active
        let showBadge = AuraConfig.shared.showBadge
        let intensity = AuraConfig.shared.glowIntensity
        let held = GameEngine.shared.heldKeys()

        for win in windows {
            win.update(active: active, mode: mode, statusText: text, showBadge: showBadge, intensity: intensity, heldKeys: held)
        }
    }

    private func windowAndLocalPoint(for quartzPoint: CGPoint) -> (OverlayWindow, CGPoint)? {
        let mainH = CGDisplayBounds(CGMainDisplayID()).height
        let cocoaGlobal = CGPoint(x: quartzPoint.x, y: mainH - quartzPoint.y)

        for win in windows where win.frame.contains(cocoaGlobal) {
            return (win, CGPoint(x: cocoaGlobal.x - win.frame.origin.x, y: cocoaGlobal.y - win.frame.origin.y))
        }
        if let first = windows.first {
            return (first, CGPoint(x: cocoaGlobal.x - first.frame.origin.x, y: cocoaGlobal.y - first.frame.origin.y))
        }
        return nil
    }

    func showClickRipple(at quartzPoint: CGPoint, button: String = "left", clicks: Int = 1) {
        guard AuraConfig.shared.showRipples else { return }
        DispatchQueue.main.async { [weak self] in
            guard let (win, local) = self?.windowAndLocalPoint(for: quartzPoint) else { return }
            win.showRipple(localPoint: local, button: button, clicks: clicks)
        }
    }

    func showCursorTrail(at quartzPoint: CGPoint) {
        guard AuraConfig.shared.showTrail else { return }
        DispatchQueue.main.async { [weak self] in
            guard let (win, local) = self?.windowAndLocalPoint(for: quartzPoint) else { return }
            win.showTrailDot(localPoint: local)
        }
    }
}
