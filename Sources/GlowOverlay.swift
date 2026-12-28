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
        if isMain {
            setupBadge(size: screen.frame.size)
        }
    }

    private func setupLayers(size: CGSize) {
        let bounds = CGRect(origin: .zero, size: size)
        glowContainer.frame = bounds
        glowContainer.opacity = 0.0
        rootLayer.addSublayer(glowContainer)

        // 1. Soft inward electric-blue feathered edge glow
        edgeGlowContainer.frame = bounds
        glowContainer.addSublayer(edgeGlowContainer)

        let band: CGFloat = 62.0
        let electricCyan = NSColor(srgbRed: 0.0, green: 0.85, blue: 1.0, alpha: 0.58).cgColor
        let vividBlue = NSColor(srgbRed: 0.04, green: 0.52, blue: 1.0, alpha: 0.28).cgColor
        let clearBlue = NSColor(srgbRed: 0.04, green: 0.40, blue: 1.0, alpha: 0.0).cgColor

        let topEdge = edgeLayers[0]
        topEdge.frame = CGRect(x: 0, y: size.height - band, width: size.width, height: band)
        topEdge.colors = [electricCyan, vividBlue, clearBlue]
        topEdge.locations = [0.0, 0.36, 1.0]
        topEdge.startPoint = CGPoint(x: 0.5, y: 1.0)
        topEdge.endPoint = CGPoint(x: 0.5, y: 0.0)

        let bottomEdge = edgeLayers[1]
        bottomEdge.frame = CGRect(x: 0, y: 0, width: size.width, height: band)
        bottomEdge.colors = [electricCyan, vividBlue, clearBlue]
        bottomEdge.locations = [0.0, 0.36, 1.0]
        bottomEdge.startPoint = CGPoint(x: 0.5, y: 0.0)
        bottomEdge.endPoint = CGPoint(x: 0.5, y: 1.0)

        let leftEdge = edgeLayers[2]
        leftEdge.frame = CGRect(x: 0, y: 0, width: band, height: size.height)
        leftEdge.colors = [electricCyan, vividBlue, clearBlue]
        leftEdge.locations = [0.0, 0.36, 1.0]
        leftEdge.startPoint = CGPoint(x: 0.0, y: 0.5)
        leftEdge.endPoint = CGPoint(x: 1.0, y: 0.5)

        let rightEdge = edgeLayers[3]
        rightEdge.frame = CGRect(x: size.width - band, y: 0, width: band, height: size.height)
        rightEdge.colors = [electricCyan, vividBlue, clearBlue]
        rightEdge.locations = [0.0, 0.36, 1.0]
        rightEdge.startPoint = CGPoint(x: 1.0, y: 0.5)
        rightEdge.endPoint = CGPoint(x: 0.0, y: 0.5)

        for layer in edgeLayers {
            edgeGlowContainer.addSublayer(layer)
        }

        // 2. Corner blooms for continuous luminous halo
        let bloom: CGFloat = 180.0
        let cornerFrames: [CGRect] = [
            CGRect(x: -bloom * 0.45, y: size.height - bloom * 0.55, width: bloom, height: bloom),
            CGRect(x: size.width - bloom * 0.55, y: size.height - bloom * 0.55, width: bloom, height: bloom),
            CGRect(x: -bloom * 0.45, y: -bloom * 0.45, width: bloom, height: bloom),
            CGRect(x: size.width - bloom * 0.55, y: -bloom * 0.45, width: bloom, height: bloom)
        ]
        for (idx, layer) in cornerLayers.enumerated() {
            layer.type = .radial
            layer.frame = cornerFrames[idx]
            layer.colors = [
                NSColor(srgbRed: 0.22, green: 0.90, blue: 1.0, alpha: 0.50).cgColor,
                NSColor(srgbRed: 0.05, green: 0.50, blue: 1.0, alpha: 0.16).cgColor,
                NSColor(srgbRed: 0.05, green: 0.40, blue: 1.0, alpha: 0.0).cgColor
            ]
            layer.locations = [0.0, 0.48, 1.0]
            layer.startPoint = CGPoint(x: 0.5, y: 0.5)
            layer.endPoint = CGPoint(x: 1.0, y: 1.0)
            edgeGlowContainer.addSublayer(layer)
        }

        // 3. Sweeping conic electric-blue rim ring
        ringContainer.frame = bounds
        glowContainer.addSublayer(ringContainer)

        let diag = hypot(size.width, size.height) * 1.18
        conicLayer.type = .conic
        conicLayer.bounds = CGRect(x: 0, y: 0, width: diag, height: diag)
        conicLayer.position = CGPoint(x: size.width / 2, y: size.height / 2)
        conicLayer.startPoint = CGPoint(x: 0.5, y: 0.5)
        conicLayer.endPoint = CGPoint(x: 0.5, y: 1.0)
        conicLayer.colors = [
            NSColor(srgbRed: 0.0, green: 0.92, blue: 1.0, alpha: 1.0).cgColor,
            NSColor(srgbRed: 0.04, green: 0.52, blue: 1.0, alpha: 1.0).cgColor,
            NSColor(srgbRed: 0.15, green: 0.39, blue: 0.92, alpha: 0.96).cgColor,
            NSColor(srgbRed: 0.02, green: 0.74, blue: 1.0, alpha: 1.0).cgColor,
            NSColor(srgbRed: 0.56, green: 0.92, blue: 1.0, alpha: 1.0).cgColor,
            NSColor(srgbRed: 0.08, green: 0.46, blue: 1.0, alpha: 0.96).cgColor,
            NSColor(srgbRed: 0.0, green: 0.92, blue: 1.0, alpha: 1.0).cgColor
        ]
        conicLayer.locations = [0.0, 0.16, 0.34, 0.52, 0.68, 0.84, 1.0]
        ringContainer.addSublayer(conicLayer)

        let cornerR: CGFloat = 16.0
        let ringMask = CAShapeLayer()
        ringMask.frame = bounds
        ringMask.fillColor = nil
        ringMask.strokeColor = NSColor.white.cgColor
        ringMask.lineWidth = 7.5
        ringMask.path = CGPath(roundedRect: bounds.insetBy(dx: 2.0, dy: 2.0), cornerWidth: cornerR, cornerHeight: cornerR, transform: nil)
        ringContainer.mask = ringMask

        // 4. Crisp neon filament with pulsing outer shadow bloom
        innerRimLayer.frame = bounds
        innerRimLayer.fillColor = nil
        innerRimLayer.strokeColor = NSColor(srgbRed: 0.44, green: 0.93, blue: 1.0, alpha: 0.94).cgColor
        innerRimLayer.lineWidth = 2.0
        innerRimLayer.path = CGPath(roundedRect: bounds.insetBy(dx: 1.5, dy: 1.5), cornerWidth: cornerR, cornerHeight: cornerR, transform: nil)
        innerRimLayer.shadowColor = NSColor(srgbRed: 0.0, green: 0.72, blue: 1.0, alpha: 1.0).cgColor
        innerRimLayer.shadowRadius = 18.0
        innerRimLayer.shadowOpacity = 0.95
        innerRimLayer.shadowOffset = .zero
        glowContainer.addSublayer(innerRimLayer)

        // 5. Dynamic click ripples and fading blue cursor trail
        fxLayer.frame = bounds
        rootLayer.addSublayer(fxLayer)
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
        bl.backgroundColor = NSColor(srgbRed: 0.03, green: 0.08, blue: 0.18, alpha: 0.82).cgColor
        bl.borderWidth = 1.0
        bl.borderColor = NSColor(srgbRed: 0.18, green: 0.76, blue: 1.0, alpha: 0.70).cgColor
        bl.shadowColor = NSColor(srgbRed: 0.0, green: 0.65, blue: 1.0, alpha: 1.0).cgColor
        bl.shadowRadius = 14.0
        bl.shadowOpacity = 0.58
        bl.shadowOffset = CGSize(width: 0, height: -2)

        badgeDotLayer.bounds = CGRect(x: 0, y: 0, width: 8, height: 8)
        badgeDotLayer.cornerRadius = 4.0
        badgeDotLayer.backgroundColor = NSColor(srgbRed: 0.08, green: 0.87, blue: 1.0, alpha: 1.0).cgColor
        badgeDotLayer.shadowColor = NSColor(srgbRed: 0.08, green: 0.87, blue: 1.0, alpha: 1.0).cgColor
        badgeDotLayer.shadowRadius = 6.0
        badgeDotLayer.shadowOpacity = 1.0
        badgeDotLayer.shadowOffset = .zero
        bl.addSublayer(badgeDotLayer)

        badgeLabel.font = NSFont.systemFont(ofSize: 12, weight: .semibold)
        badgeLabel.textColor = NSColor(srgbRed: 0.90, green: 0.97, blue: 1.0, alpha: 0.96)
        badgeLabel.alignment = .left
        badgeLabel.lineBreakMode = .byTruncatingTail
        badgeView.addSubview(badgeLabel)

        contentView?.addSubview(badgeView)
        layoutBadge(text: "AuraPilot Active")
    }

    private func layoutBadge(text: String) {
        guard isMainScreen else { return }
        let clamped = text.count > 54 ? String(text.prefix(51)) + "…" : text
        badgeLabel.stringValue = clamped
        badgeLabel.sizeToFit()

        let textW = min(max(badgeLabel.frame.width, 96), 440)
        let totalW = textW + 46
        let totalH: CGFloat = 34
        let size = frame.size
        badgeView.frame = NSRect(x: (size.width - totalW) / 2.0, y: size.height - 80.0, width: totalW, height: totalH)
        badgeDotLayer.position = CGPoint(x: 17, y: totalH / 2.0)
        badgeLabel.frame = NSRect(x: 30, y: (totalH - badgeLabel.frame.height) / 2.0 + 0.5, width: textW, height: badgeLabel.frame.height)
    }

    private func ensureAnimations(mode: ControlMode) {
        let orbitDuration: CFTimeInterval = (mode == .typing || mode == .clicking) ? 2.2 : 4.0
        if let existing = conicLayer.animation(forKey: "orbit") as? CABasicAnimation,
           abs(existing.duration - orbitDuration) < 0.1 {
            // Keep smooth orbit running
        } else {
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
            breathe.duration = 1.35
            breathe.autoreverses = true
            breathe.repeatCount = .infinity
            breathe.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
            edgeGlowContainer.add(breathe, forKey: "breathe")
        }

        if innerRimLayer.animation(forKey: "pulseShadow") == nil {
            let pulse = CABasicAnimation(keyPath: "shadowRadius")
            pulse.fromValue = 12.0
            pulse.toValue = 28.0
            pulse.duration = 1.35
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

    func update(active: Bool, mode: ControlMode, statusText: String, showBadge: Bool, intensity: Double) {
        let targetGlowOpacity: Float
        if active {
            let boost: Double = (mode == .typing || mode == .clicking) ? 1.15 : 1.0
            targetGlowOpacity = Float(min(1.0, 0.90 * intensity * boost))
            ensureAnimations(mode: mode)
            if isMainScreen {
                let badgeText = statusText.isEmpty ? "AuraPilot Active" : "AuraPilot · \(statusText)"
                layoutBadge(text: badgeText)
            }
        } else {
            targetGlowOpacity = 0.0
        }

        let duration: CFTimeInterval = active ? 0.22 : 0.55
        CATransaction.begin()
        CATransaction.setAnimationDuration(duration)
        CATransaction.setAnimationTimingFunction(CAMediaTimingFunction(name: .easeInEaseOut))
        glowContainer.opacity = targetGlowOpacity
        CATransaction.commit()

        if active && mode == .clicking {
            let flare = CABasicAnimation(keyPath: "lineWidth")
            flare.fromValue = 4.6
            flare.toValue = 2.0
            flare.duration = 0.35
            flare.timingFunction = CAMediaTimingFunction(name: .easeOut)
            innerRimLayer.add(flare, forKey: "flare")
        }

        if isMainScreen {
            NSAnimationContext.runAnimationGroup { ctx in
                ctx.duration = duration
                badgeView.animator().alphaValue = (active && showBadge) ? 1.0 : 0.0
            }
        }

        if !active && currentActive {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.65) { [weak self] in
                guard let self = self, !self.currentActive else { return }
                self.stopAnimations()
            }
        }
        currentActive = active
    }

    func showRipple(localPoint: CGPoint, button: String, clicks: Int) {
        let count = max(1, min(clicks, 2))
        let baseColor: NSColor = button == "right"
            ? NSColor(srgbRed: 0.32, green: 0.48, blue: 1.0, alpha: 0.95)
            : NSColor(srgbRed: 0.04, green: 0.86, blue: 1.0, alpha: 0.95)

        for i in 0..<count {
            let delay = CFTimeInterval(i) * 0.11
            let ring = CAShapeLayer()
            let r: CGFloat = 10.0
            ring.bounds = CGRect(x: 0, y: 0, width: r * 2, height: r * 2)
            ring.position = localPoint
            ring.path = CGPath(ellipseIn: ring.bounds, transform: nil)
            ring.fillColor = baseColor.withAlphaComponent(0.18).cgColor
            ring.strokeColor = baseColor.cgColor
            ring.lineWidth = 2.8
            ring.shadowColor = baseColor.cgColor
            ring.shadowRadius = 11.0
            ring.shadowOpacity = 0.9
            ring.shadowOffset = .zero
            ring.opacity = 0.0
            fxLayer.addSublayer(ring)

            let scaleAnim = CABasicAnimation(keyPath: "transform.scale")
            scaleAnim.fromValue = 0.45
            scaleAnim.toValue = 5.0

            let alphaAnim = CAKeyframeAnimation(keyPath: "opacity")
            alphaAnim.values = [0.0, 0.95, 0.45, 0.0]
            alphaAnim.keyTimes = [0.0, 0.12, 0.55, 1.0]

            let group = CAAnimationGroup()
            group.animations = [scaleAnim, alphaAnim]
            group.duration = 0.56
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
        let dot = CALayer()
        let size: CGFloat = 10.5
        dot.bounds = CGRect(x: 0, y: 0, width: size, height: size)
        dot.position = localPoint
        dot.cornerRadius = size / 2.0
        dot.backgroundColor = NSColor(srgbRed: 0.18, green: 0.86, blue: 1.0, alpha: 0.74).cgColor
        dot.shadowColor = NSColor(srgbRed: 0.05, green: 0.65, blue: 1.0, alpha: 1.0).cgColor
        dot.shadowRadius = 8.0
        dot.shadowOpacity = 0.95
        dot.shadowOffset = .zero
        dot.opacity = 0.0
        fxLayer.addSublayer(dot)

        let scale = CABasicAnimation(keyPath: "transform.scale")
        scale.fromValue = 1.0
        scale.toValue = 0.16

        let opacity = CAKeyframeAnimation(keyPath: "opacity")
        opacity.values = [0.88, 0.0]
        opacity.keyTimes = [0.0, 1.0]

        let group = CAAnimationGroup()
        group.animations = [scale, opacity]
        group.duration = 0.44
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
            if let old = windows.first {
                old.orderOut(nil)
                old.close()
            }
            let win = OverlayWindow(screen: firstScreen, isMain: true)
            win.orderFrontRegardless()
            if !windows.isEmpty { windows[0] = win }
        }
    }

    func applyState(mode: ControlMode, text: String, active: Bool) {
        lastMode = mode
        lastText = text
        lastActive = active
        let showBadge = AppState.shared.showBadge
        let intensity = AppState.shared.glowIntensity

        for win in windows {
            win.orderFrontRegardless()
            win.update(active: active, mode: mode, statusText: text, showBadge: showBadge, intensity: intensity)
        }
    }

    private func windowAndLocalPoint(for quartzPoint: CGPoint) -> (OverlayWindow, CGPoint)? {
        let mainH = CGDisplayBounds(CGMainDisplayID()).height
        let cocoaGlobal = CGPoint(x: quartzPoint.x, y: mainH - quartzPoint.y)

        for win in windows {
            if win.frame.contains(cocoaGlobal) {
                return (win, CGPoint(x: cocoaGlobal.x - win.frame.origin.x, y: cocoaGlobal.y - win.frame.origin.y))
            }
        }
        if let first = windows.first {
            return (first, CGPoint(x: cocoaGlobal.x - first.frame.origin.x, y: cocoaGlobal.y - first.frame.origin.y))
        }
        return nil
    }

    func showClickRipple(at quartzPoint: CGPoint, button: String = "left", clicks: Int = 1) {
        guard AppState.shared.showRipples else { return }
        DispatchQueue.main.async { [weak self] in
            guard let (win, local) = self?.windowAndLocalPoint(for: quartzPoint) else { return }
            win.showRipple(localPoint: local, button: button, clicks: clicks)
        }
    }

    func showCursorTrail(at quartzPoint: CGPoint) {
        guard AppState.shared.showTrail else { return }
        DispatchQueue.main.async { [weak self] in
            guard let (win, local) = self?.windowAndLocalPoint(for: quartzPoint) else { return }
            win.showTrailDot(localPoint: local)
        }
    }
}
