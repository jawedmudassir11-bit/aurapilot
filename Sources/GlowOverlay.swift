import AppKit
import QuartzCore
import CoreGraphics

final class OverlayWindow: NSWindow {
    let screenID: CGDirectDisplayID
    let rootLayer = CALayer()
    let glowContainer = CALayer()
    let edgeGlowContainer = CALayer()
    let ringContainer = CALayer()
    let conicLayer = CAGradientLayer()
    let ringMask = CAShapeLayer()
    let innerRimLayer = CAShapeLayer()
    let cornerLayers: [CAGradientLayer] = [
        CAGradientLayer(), CAGradientLayer(), CAGradientLayer(), CAGradientLayer()
    ]
    let edgeLayers: [CAGradientLayer] = [
        CAGradientLayer(), CAGradientLayer(), CAGradientLayer(), CAGradientLayer()
    ]
    let fxLayer = CALayer()
    let badgeView = NSVisualEffectView()
    let badgeDotLayer = CALayer()
    let badgeLabel = NSTextField(labelWithString: "AuraPilot Active")

    private var currentActive = false
    private var isMainScreen: Bool
    private var baseOpacity: Float = 0.0
    private var currentOrbitDuration: CFTimeInterval = 4.0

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
        for layer in edgeLayers { edgeGlowContainer.addSublayer(layer) }

        for layer in cornerLayers {
            layer.type = .radial
            layer.startPoint = CGPoint(x: 0.5, y: 0.5)
            layer.endPoint = CGPoint(x: 1.0, y: 1.0)
            edgeGlowContainer.addSublayer(layer)
        }

        ringContainer.frame = bounds
        glowContainer.addSublayer(ringContainer)

        let diag = hypot(size.width, size.height) * 1.18
        conicLayer.type = .conic
        conicLayer.bounds = CGRect(x: 0, y: 0, width: diag, height: diag)
        conicLayer.position = CGPoint(x: size.width / 2, y: size.height / 2)
        conicLayer.startPoint = CGPoint(x: 0.5, y: 0.5)
        conicLayer.endPoint = CGPoint(x: 0.5, y: 1.0)
        conicLayer.locations = [0.0, 0.18, 0.36, 0.54, 0.72, 0.88, 1.0]
        ringContainer.addSublayer(conicLayer)

        ringMask.frame = bounds
        ringMask.fillColor = nil
        ringMask.strokeColor = NSColor.white.cgColor
        ringContainer.mask = ringMask

        innerRimLayer.frame = bounds
        innerRimLayer.fillColor = nil
        innerRimLayer.lineWidth = 2.0
        innerRimLayer.shadowOpacity = 0.95
        innerRimLayer.shadowOffset = .zero
        glowContainer.addSublayer(innerRimLayer)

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
        let cornerR = CGFloat(cfg.cornerRadius)
        let thickness = CGFloat(cfg.borderThickness)

        CATransaction.begin()
        CATransaction.setDisableActions(true)

        edgeLayers[0].frame = CGRect(x: 0, y: size.height - band, width: size.width, height: band)
        edgeLayers[1].frame = CGRect(x: 0, y: 0, width: size.width, height: band)
        edgeLayers[2].frame = CGRect(x: 0, y: 0, width: band, height: size.height)
        edgeLayers[3].frame = CGRect(x: size.width - band, y: 0, width: band, height: size.height)

        let edgeColors = [
            primary.withAlphaComponent(0.58).cgColor,
            secondary.withAlphaComponent(0.28).cgColor,
            accent.withAlphaComponent(0.0).cgColor
        ]
        for layer in edgeLayers {
            layer.colors = edgeColors
            layer.locations = [0.0, 0.36, 1.0]
        }

        let bloom = band * 2.8
        let cornerFrames: [CGRect] = [
            CGRect(x: -bloom * 0.45, y: size.height - bloom * 0.55, width: bloom, height: bloom),
            CGRect(x: size.width - bloom * 0.55, y: size.height - bloom * 0.55, width: bloom, height: bloom),
            CGRect(x: -bloom * 0.45, y: -bloom * 0.45, width: bloom, height: bloom),
            CGRect(x: size.width - bloom * 0.55, y: -bloom * 0.45, width: bloom, height: bloom)
        ]
        let bloomColors = [
            primary.withAlphaComponent(0.50).cgColor,
            secondary.withAlphaComponent(0.16).cgColor,
            accent.withAlphaComponent(0.0).cgColor
        ]
        for (idx, layer) in cornerLayers.enumerated() {
            layer.frame = cornerFrames[idx]
            layer.colors = bloomColors
            layer.locations = [0.0, 0.48, 1.0]
        }

        conicLayer.colors = [
            primary.cgColor,
            secondary.cgColor,
            accent.withAlphaComponent(0.96).cgColor,
            primary.blended(withFraction: 0.35, of: .white)?.cgColor ?? primary.cgColor,
            secondary.cgColor,
            accent.cgColor,
            primary.cgColor
        ]

        ringMask.lineWidth = thickness
        ringMask.path = CGPath(roundedRect: bounds.insetBy(dx: 2.0, dy: 2.0), cornerWidth: cornerR, cornerHeight: cornerR, transform: nil)

        innerRimLayer.strokeColor = primary.blended(withFraction: 0.35, of: .white)?.cgColor ?? primary.cgColor
        innerRimLayer.lineWidth = max(1.5, thickness * 0.28)
        innerRimLayer.shadowColor = primary.cgColor
        innerRimLayer.shadowRadius = max(10.0, band * 0.3)
        innerRimLayer.path = CGPath(roundedRect: bounds.insetBy(dx: 1.5, dy: 1.5), cornerWidth: cornerR, cornerHeight: cornerR, transform: nil)

        if isMainScreen, let bl = badgeView.layer {
            bl.borderColor = primary.withAlphaComponent(0.72).cgColor
            bl.shadowColor = secondary.cgColor
            badgeDotLayer.backgroundColor = primary.cgColor
            badgeDotLayer.shadowColor = primary.cgColor
        }

        CATransaction.commit()
    }

    private func setupBadge(size: CGSize) {
        badgeView.wantsLayer = true
        badgeView.material = .hudWindow
        badgeView.blendingMode = .withinWindow
        badgeView.state = .active
        badgeView.alphaValue = 0.0

        guard let bl = badgeView.layer else { return }
        bl.cornerRadius = 17.0
        bl.masksToBounds = false
        bl.backgroundColor = NSColor(srgbRed: 0.03, green: 0.07, blue: 0.16, alpha: 0.84).cgColor
        bl.borderWidth = 1.0
        bl.shadowRadius = 14.0
        bl.shadowOpacity = 0.58
        bl.shadowOffset = CGSize(width: 0, height: -2)

        badgeDotLayer.bounds = CGRect(x: 0, y: 0, width: 8, height: 8)
        badgeDotLayer.cornerRadius = 4.0
        badgeDotLayer.shadowRadius = 6.0
        badgeDotLayer.shadowOpacity = 1.0
        badgeDotLayer.shadowOffset = .zero
        bl.addSublayer(badgeDotLayer)

        badgeLabel.font = NSFont.systemFont(ofSize: 12, weight: .semibold)
        badgeLabel.textColor = NSColor(srgbRed: 0.93, green: 0.97, blue: 1.0, alpha: 0.96)
        badgeLabel.alignment = .left
        badgeLabel.lineBreakMode = .byTruncatingTail
        badgeView.addSubview(badgeLabel)

        contentView?.addSubview(badgeView)
        layoutBadge(text: "AuraPilot Active")
    }

    private func layoutBadge(text: String) {
        guard isMainScreen else { return }
        let clamped = text.count > 60 ? String(text.prefix(57)) + "…" : text
        badgeLabel.stringValue = clamped
        badgeLabel.sizeToFit()

        let textW = min(max(badgeLabel.frame.width, 96), 490)
        let totalW = textW + 46
        let totalH: CGFloat = 34
        let size = frame.size
        badgeView.frame = NSRect(x: (size.width - totalW) / 2.0, y: size.height - 80.0, width: totalW, height: totalH)
        badgeDotLayer.position = CGPoint(x: 17, y: totalH / 2.0)
        badgeLabel.frame = NSRect(x: 30, y: (totalH - badgeLabel.frame.height) / 2.0 + 0.5, width: textW, height: badgeLabel.frame.height)
    }

    private func ensureAnimations(mode: ControlMode) {
        let baseOrbit = max(1.0, AuraConfig.shared.orbitSpeed)
        let orbitDuration: CFTimeInterval = (mode == .typing || mode == .clicking || mode == .gaming)
            ? max(0.85, baseOrbit * 0.55)
            : baseOrbit
        if abs(currentOrbitDuration - orbitDuration) > 0.1 || conicLayer.animation(forKey: "orbit") == nil {
            currentOrbitDuration = orbitDuration
            conicLayer.removeAnimation(forKey: "orbit")
            let spin = CABasicAnimation(keyPath: "transform.rotation.z")
            spin.fromValue = 0.0
            spin.toValue = Double.pi * 2.0
            spin.duration = orbitDuration
            spin.repeatCount = .infinity
            spin.timingFunction = CAMediaTimingFunction(name: .linear)
            conicLayer.add(spin, forKey: "orbit")
        }

        if edgeGlowContainer.animation(forKey: "breathe") == nil {
            let breathe = CABasicAnimation(keyPath: "opacity")
            breathe.fromValue = 0.68
            breathe.toValue = 1.0
            breathe.duration = 1.3
            breathe.autoreverses = true
            breathe.repeatCount = .infinity
            breathe.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
            edgeGlowContainer.add(breathe, forKey: "breathe")
        }

        if innerRimLayer.animation(forKey: "pulseShadow") == nil {
            let pulse = CABasicAnimation(keyPath: "shadowRadius")
            pulse.fromValue = 12.0
            pulse.toValue = 28.0
            pulse.duration = 1.3
            pulse.autoreverses = true
            pulse.repeatCount = .infinity
            pulse.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
            innerRimLayer.add(pulse, forKey: "pulseShadow")
        }

        if isMainScreen && badgeDotLayer.animation(forKey: "dotPulse") == nil {
            let dot = CABasicAnimation(keyPath: "opacity")
            dot.fromValue = 0.45
            dot.toValue = 1.0
            dot.duration = 0.72
            dot.autoreverses = true
            dot.repeatCount = .infinity
            dot.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
            badgeDotLayer.add(dot, forKey: "dotPulse")
        }
    }

    private func stopAnimations() {
        conicLayer.removeAnimation(forKey: "orbit")
        edgeGlowContainer.removeAnimation(forKey: "breathe")
        innerRimLayer.removeAnimation(forKey: "pulseShadow")
        badgeDotLayer.removeAnimation(forKey: "dotPulse")
    }

    func update(active: Bool, mode: ControlMode, statusText: String, showBadge: Bool, intensity: Double, heldKeys: [String]) {
        let shouldShowOnThisScreen = active && (isMainScreen || AuraConfig.shared.multiDisplayGlow)
        let targetGlowOpacity: Float
        if shouldShowOnThisScreen {
            let boost: Double = (mode == .typing || mode == .clicking || mode == .gaming) ? 1.15 : 1.0
            targetGlowOpacity = Float(min(1.0, 0.90 * intensity * boost))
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

        let duration: CFTimeInterval = shouldShowOnThisScreen ? 0.22 : 0.50
        CATransaction.begin()
        CATransaction.setAnimationDuration(duration)
        CATransaction.setAnimationTimingFunction(CAMediaTimingFunction(name: .easeInEaseOut))
        glowContainer.opacity = targetGlowOpacity
        CATransaction.commit()

        if shouldShowOnThisScreen && (mode == .clicking || mode == .gaming) {
            let flare = CABasicAnimation(keyPath: "lineWidth")
            flare.fromValue = max(3.5, CGFloat(AuraConfig.shared.borderThickness) * 0.65)
            flare.toValue = max(1.5, CGFloat(AuraConfig.shared.borderThickness) * 0.28)
            flare.duration = 0.30
            flare.timingFunction = CAMediaTimingFunction(name: .easeOut)
            innerRimLayer.add(flare, forKey: "flare")
        }

        if isMainScreen {
            NSAnimationContext.runAnimationGroup { ctx in
                ctx.duration = duration
                badgeView.animator().alphaValue = (shouldShowOnThisScreen && showBadge) ? 1.0 : 0.0
            }
        }

        if !shouldShowOnThisScreen && currentActive {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.60) { [weak self] in
                guard let self = self, !self.currentActive else { return }
                self.stopAnimations()
            }
        }
        currentActive = shouldShowOnThisScreen
    }

    func applyAudioPulse(level: Double) {
        guard currentActive else { return }
        let boosted = min(1.0, baseOpacity * Float(0.85 + level * 0.45))
        CATransaction.begin()
        CATransaction.setAnimationDuration(0.08)
        glowContainer.opacity = boosted
        innerRimLayer.shadowRadius = CGFloat(14.0 + level * 26.0)
        CATransaction.commit()
    }

    func showRipple(localPoint: CGPoint, button: String, clicks: Int) {
        let count = max(1, min(clicks, 2))
        let baseColor = button == "right"
            ? NSColor.fromHex(AuraConfig.shared.accentHex)
            : NSColor.fromHex(AuraConfig.shared.primaryHex)

        for i in 0..<count {
            let delay = CFTimeInterval(i) * 0.10
            let ring = CAShapeLayer()
            let r: CGFloat = 10.0
            ring.bounds = CGRect(x: 0, y: 0, width: r * 2, height: r * 2)
            ring.position = localPoint
            ring.path = CGPath(ellipseIn: ring.bounds, transform: nil)
            ring.fillColor = baseColor.withAlphaComponent(0.20).cgColor
            ring.strokeColor = baseColor.cgColor
            ring.lineWidth = 2.8
            ring.shadowColor = baseColor.cgColor
            ring.shadowRadius = 11.0
            ring.shadowOpacity = 0.9
            ring.shadowOffset = .zero
            ring.opacity = 0.0
            fxLayer.addSublayer(ring)

            let scaleAnim = CABasicAnimation(keyPath: "transform.scale")
            scaleAnim.fromValue = 0.45; scaleAnim.toValue = 5.0
            let alphaAnim = CAKeyframeAnimation(keyPath: "opacity")
            alphaAnim.values = [0.0, 0.95, 0.45, 0.0]
            alphaAnim.keyTimes = [0.0, 0.12, 0.55, 1.0]

            let group = CAAnimationGroup()
            group.animations = [scaleAnim, alphaAnim]
            group.duration = 0.52
            group.beginTime = CACurrentMediaTime() + delay
            group.timingFunction = CAMediaTimingFunction(name: .easeOut)
            group.fillMode = .backwards
            group.isRemovedOnCompletion = true

            CATransaction.begin()
            CATransaction.setCompletionBlock { ring.removeFromSuperlayer() }
            ring.add(group, forKey: "ripple")
            CATransaction.commit()
        }
    }

    func showTrailDot(localPoint: CGPoint) {
        let color = NSColor.fromHex(AuraConfig.shared.primaryHex)
        let dot = CALayer()
        let size: CGFloat = 10.5
        dot.bounds = CGRect(x: 0, y: 0, width: size, height: size)
        dot.position = localPoint
        dot.cornerRadius = size / 2.0
        dot.backgroundColor = color.withAlphaComponent(0.75).cgColor
        dot.shadowColor = color.cgColor
        dot.shadowRadius = 8.0
        dot.shadowOpacity = 0.95
        dot.shadowOffset = .zero
        dot.opacity = 0.0
        fxLayer.addSublayer(dot)

        let scale = CABasicAnimation(keyPath: "transform.scale")
        scale.fromValue = 1.0; scale.toValue = 0.16
        let opacity = CAKeyframeAnimation(keyPath: "opacity")
        opacity.values = [0.88, 0.0]; opacity.keyTimes = [0.0, 1.0]

        let group = CAAnimationGroup()
        group.animations = [scale, opacity]
        group.duration = 0.42
        group.timingFunction = CAMediaTimingFunction(name: .easeOut)
        group.isRemovedOnCompletion = true

        CATransaction.begin()
        CATransaction.setCompletionBlock { dot.removeFromSuperlayer() }
        dot.add(group, forKey: "trail")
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
            win.orderFrontRegardless()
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
