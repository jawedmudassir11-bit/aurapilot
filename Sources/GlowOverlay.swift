import AppKit
import QuartzCore
import CoreGraphics

/// AuraPilot 4.0 — Elegant Curved-Corner Liquid Glass Perimeter Ring.
/// Renders a smooth continuous rounded-rectangle frame matching modern Mac display curves:
///   - Outer soft frosted ambient feather (gentle edge gradients, zero neon wash)
///   - Crisp GPU-rasterized curved blue ring + delicate ice-white specular inner hairline
///   - Liquid Glass status pill with subtle translucent border
/// GPU-rasterized once per resize/theme change => ~0% per-frame CPU overhead and zero FPS drop!
final class OverlayWindow: NSWindow {
    let screenID: CGDirectDisplayID
    private let rootLayer = CALayer()
    private let glowContainer = CALayer()
    private let edgeGlowContainer = CALayer()
    private let edgeLayers: [CAGradientLayer] = [
        CAGradientLayer(), CAGradientLayer(), CAGradientLayer(), CAGradientLayer()
    ]
    // Static GPU-rasterized curved rounded-rectangle Liquid Glass frame
    private let curvedRingHost = CALayer()
    private let outerHaloRing = CAShapeLayer()
    private let primaryGlassRing = CAShapeLayer()
    private let innerSpecularRing = CAShapeLayer()

    // Optional Classic Conic mode (only shown when turboOverlay == false)
    private let ringContainer = CALayer()
    private let conicLayer = CAGradientLayer()
    private let ringMask = CAShapeLayer()

    private let fxLayer = CALayer()

    // Liquid Glass status pill (zero heavy backdrop blur!)
    private let badgeContainer = CALayer()
    private let badgeDotLayer = CALayer()
    private let badgeLabel = NSTextField(labelWithString: "AuraPilot Ready")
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

        setupLayers(size: screen.frame.size, scale: screen.backingScaleFactor)
        if isMain { setupBadge(size: screen.frame.size) }
        applyThemeFromConfig()
    }

    private func setupLayers(size: CGSize, scale: CGFloat) {
        let bounds = CGRect(origin: .zero, size: size)
        glowContainer.frame = bounds
        glowContainer.opacity = 0.0
        rootLayer.addSublayer(glowContainer)

        edgeGlowContainer.frame = bounds
        glowContainer.addSublayer(edgeGlowContainer)

        // Subtle curved-corner ambient feather along all four edges
        edgeLayers[0].startPoint = CGPoint(x: 0.5, y: 1.0); edgeLayers[0].endPoint = CGPoint(x: 0.5, y: 0.0)
        edgeLayers[1].startPoint = CGPoint(x: 0.5, y: 0.0); edgeLayers[1].endPoint = CGPoint(x: 0.5, y: 1.0)
        edgeLayers[2].startPoint = CGPoint(x: 0.0, y: 0.5); edgeLayers[2].endPoint = CGPoint(x: 1.0, y: 0.5)
        edgeLayers[3].startPoint = CGPoint(x: 1.0, y: 0.5); edgeLayers[3].endPoint = CGPoint(x: 0.0, y: 0.5)
        for layer in edgeLayers {
            layer.drawsAsynchronously = true
            edgeGlowContainer.addSublayer(layer)
        }

        // Curved rounded-rect Liquid Glass perimeter ring rasterized to one GPU texture!
        curvedRingHost.frame = bounds
        curvedRingHost.shouldRasterize = true
        curvedRingHost.rasterizationScale = max(1.0, scale)
        edgeGlowContainer.addSublayer(curvedRingHost)

        for shape in [outerHaloRing, primaryGlassRing, innerSpecularRing] {
            shape.frame = bounds
            shape.fillColor = nil
            shape.lineJoin = .round
            shape.lineCap = .round
            curvedRingHost.addSublayer(shape)
        }

        // Optional slow conic shimmer ring (when user toggles off Turbo mode)
        ringContainer.frame = bounds
        ringContainer.isHidden = true
        glowContainer.addSublayer(ringContainer)

        let diag = hypot(size.width, size.height) * 1.15
        conicLayer.type = .conic
        conicLayer.bounds = CGRect(x: 0, y: 0, width: diag, height: diag)
        conicLayer.position = CGPoint(x: size.width / 2, y: size.height / 2)
        conicLayer.startPoint = CGPoint(x: 0.5, y: 0.5)
        conicLayer.endPoint = CGPoint(x: 0.5, y: 1.0)
        conicLayer.locations = [0.0, 0.25, 0.5, 0.75, 1.0]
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
        let primary = NSColor.fromHex(cfg.primaryHex, fallback: NSColor(srgbRed: 0.30, green: 0.64, blue: 1.0, alpha: 1.0))
        let secondary = NSColor.fromHex(cfg.secondaryHex, fallback: NSColor(srgbRed: 0.04, green: 0.52, blue: 1.0, alpha: 1.0))
        let accent = NSColor.fromHex(cfg.accentHex, fallback: NSColor(srgbRed: 0.85, green: 0.93, blue: 1.0, alpha: 1.0))
        let size = frame.size
        let bounds = CGRect(origin: .zero, size: size)
        let band = max(18.0, min(64.0, CGFloat(cfg.edgeGlowDepth)))
        let thickness = max(1.8, min(6.0, CGFloat(cfg.borderThickness)))
        let cornerR = max(14.0, min(42.0, CGFloat(cfg.cornerRadius)))

        CATransaction.begin()
        CATransaction.setDisableActions(true)

        // Gentle soft Liquid Glass edge wash (zero harsh neon!)
        edgeLayers[0].frame = CGRect(x: 0, y: size.height - band, width: size.width, height: band)
        edgeLayers[1].frame = CGRect(x: 0, y: 0, width: size.width, height: band)
        edgeLayers[2].frame = CGRect(x: 0, y: 0, width: band, height: size.height)
        edgeLayers[3].frame = CGRect(x: size.width - band, y: 0, width: band, height: size.height)

        let edgeColors = [
            primary.withAlphaComponent(0.20).cgColor,
            secondary.withAlphaComponent(0.08).cgColor,
            secondary.withAlphaComponent(0.0).cgColor
        ]
        for layer in edgeLayers {
            layer.colors = edgeColors
            layer.locations = [0.0, 0.42, 1.0]
        }

        // Smooth curved rounded-rect perimeter rings matching Mac display bezel curves
        let insetOuter = 2.0 + thickness * 0.5
        let outerRect = bounds.insetBy(dx: insetOuter, dy: insetOuter)
        let haloRect = bounds.insetBy(dx: insetOuter + thickness * 1.1, dy: insetOuter + thickness * 1.1)
        let specRect = bounds.insetBy(dx: insetOuter + thickness * 0.55, dy: insetOuter + thickness * 0.55)

        outerHaloRing.path = CGPath(roundedRect: haloRect, cornerWidth: max(8, cornerR - 2), cornerHeight: max(8, cornerR - 2), transform: nil)
        outerHaloRing.strokeColor = secondary.withAlphaComponent(0.26).cgColor
        outerHaloRing.lineWidth = thickness * 2.3

        primaryGlassRing.path = CGPath(roundedRect: outerRect, cornerWidth: cornerR, cornerHeight: cornerR, transform: nil)
        primaryGlassRing.strokeColor = primary.withAlphaComponent(0.86).cgColor
        primaryGlassRing.lineWidth = thickness

        innerSpecularRing.path = CGPath(roundedRect: specRect, cornerWidth: max(10, cornerR - 1.5), cornerHeight: max(10, cornerR - 1.5), transform: nil)
        innerSpecularRing.strokeColor = accent.withAlphaComponent(0.55).cgColor
        innerSpecularRing.lineWidth = 0.9

        curvedRingHost.isHidden = !cfg.turboOverlay
        curvedRingHost.rasterizationScale = max(1.0, backingScaleFactor)

        // Optional Classic Conic mode (smooth curved corner mask too!)
        ringContainer.isHidden = cfg.turboOverlay
        if !cfg.turboOverlay {
            conicLayer.colors = [
                primary.withAlphaComponent(0.90).cgColor,
                secondary.withAlphaComponent(0.65).cgColor,
                accent.withAlphaComponent(0.82).cgColor,
                secondary.withAlphaComponent(0.65).cgColor,
                primary.withAlphaComponent(0.90).cgColor
            ]
            ringMask.lineWidth = thickness
            ringMask.path = CGPath(roundedRect: outerRect, cornerWidth: cornerR, cornerHeight: cornerR, transform: nil)
        } else {
            conicLayer.removeAnimation(forKey: "orbit")
        }

        if isMainScreen {
            badgeContainer.borderColor = NSColor.white.withAlphaComponent(0.22).cgColor
            badgeDotLayer.backgroundColor = primary.cgColor
        }

        CATransaction.commit()
    }

    private func setupBadge(size: CGSize) {
        badgeHostView.wantsLayer = true
        badgeHostView.layer = badgeContainer
        badgeHostView.alphaValue = 0.0

        badgeContainer.cornerRadius = 15.0
        badgeContainer.backgroundColor = NSColor(srgbRed: 0.07, green: 0.09, blue: 0.14, alpha: 0.72).cgColor
        badgeContainer.borderWidth = 0.85
        badgeContainer.borderColor = NSColor.white.withAlphaComponent(0.22).cgColor

        badgeDotLayer.bounds = CGRect(x: 0, y: 0, width: 7, height: 7)
        badgeDotLayer.cornerRadius = 3.5
        badgeContainer.addSublayer(badgeDotLayer)

        badgeLabel.font = NSFont.systemFont(ofSize: 11.5, weight: .medium)
        badgeLabel.textColor = NSColor.white.withAlphaComponent(0.94)
        badgeLabel.alignment = .left
        badgeLabel.lineBreakMode = .byTruncatingTail
        badgeHostView.addSubview(badgeLabel)

        contentView?.addSubview(badgeHostView)
        layoutBadge(text: "AuraPilot Ready")
    }

    private func layoutBadge(text: String) {
        guard isMainScreen else { return }
        let clamped = text.count > 62 ? String(text.prefix(59)) + "…" : text
        badgeLabel.stringValue = clamped
        badgeLabel.sizeToFit()

        let textW = min(max(badgeLabel.frame.width, 90), 480)
        let totalW = textW + 40
        let totalH: CGFloat = 30
        let size = frame.size
        badgeHostView.frame = NSRect(x: (size.width - totalW) / 2.0, y: size.height - 68.0, width: totalW, height: totalH)
        badgeDotLayer.position = CGPoint(x: 14, y: totalH / 2.0)
        badgeLabel.frame = NSRect(x: 26, y: (totalH - badgeLabel.frame.height) / 2.0 + 0.5, width: textW, height: badgeLabel.frame.height)
    }

    private func ensureAnimations(mode: ControlMode) {
        if AuraConfig.shared.turboOverlay {
            conicLayer.removeAnimation(forKey: "orbit")
            if edgeGlowContainer.animation(forKey: "breathe") == nil {
                let breathe = CABasicAnimation(keyPath: "opacity")
                breathe.fromValue = 0.84
                breathe.toValue = 1.0
                breathe.duration = 2.8
                breathe.autoreverses = true
                breathe.repeatCount = .infinity
                breathe.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
                edgeGlowContainer.add(breathe, forKey: "breathe")
            }
        } else {
            let orbitDuration = max(2.0, AuraConfig.shared.orbitSpeed)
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
            let boost: Double = (mode == .typing || mode == .clicking || mode == .gaming) ? 1.06 : 1.0
            targetGlowOpacity = Float(min(1.0, 0.92 * intensity * boost))
            ensureAnimations(mode: mode)
            if isMainScreen {
                var badgeText = statusText.isEmpty ? "AuraPilot Active" : statusText
                if !heldKeys.isEmpty {
                    badgeText += "  [\(heldKeys.map { $0.uppercased() }.joined(separator: " + "))]"
                }
                layoutBadge(text: badgeText)
            }
        } else {
            targetGlowOpacity = 0.0
        }
        baseOpacity = targetGlowOpacity

        let duration: CFTimeInterval = shouldShowOnThisScreen ? 0.22 : 0.42
        CATransaction.begin()
        CATransaction.setAnimationDuration(duration)
        CATransaction.setAnimationTimingFunction(CAMediaTimingFunction(name: .easeInEaseOut))
        glowContainer.opacity = targetGlowOpacity
        CATransaction.commit()

        if isMainScreen {
            badgeHostView.alphaValue = (shouldShowOnThisScreen && showBadge) ? 1.0 : 0.0
        }

        if !shouldShowOnThisScreen && currentActive {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.46) { [weak self] in
                guard let self = self, !self.currentActive else { return }
                self.stopAnimations()
            }
        }
        currentActive = shouldShowOnThisScreen
    }

    func applyAudioPulse(level: Double) {
        guard currentActive else { return }
        let boosted = min(1.0, baseOpacity * Float(0.90 + level * 0.20))
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        glowContainer.opacity = boosted
        CATransaction.commit()
    }

    func showRipple(localPoint: CGPoint, button: String, clicks: Int) {
        let baseColor = button == "right"
            ? NSColor.white.withAlphaComponent(0.75)
            : NSColor.fromHex(AuraConfig.shared.primaryHex).withAlphaComponent(0.85)

        let ring = CAShapeLayer()
        let r: CGFloat = 9.0
        ring.bounds = CGRect(x: 0, y: 0, width: r * 2, height: r * 2)
        ring.position = localPoint
        ring.path = CGPath(ellipseIn: ring.bounds, transform: nil)
        ring.fillColor = nil
        ring.strokeColor = baseColor.cgColor
        ring.lineWidth = 1.6
        ring.opacity = 0.0
        fxLayer.addSublayer(ring)

        let scaleAnim = CABasicAnimation(keyPath: "transform.scale")
        scaleAnim.fromValue = 0.55; scaleAnim.toValue = 3.1
        let alphaAnim = CAKeyframeAnimation(keyPath: "opacity")
        alphaAnim.values = [0.0, 0.78, 0.0]; alphaAnim.keyTimes = [0.0, 0.16, 1.0]

        let group = CAAnimationGroup()
        group.animations = [scaleAnim, alphaAnim]
        group.duration = 0.36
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
        let size: CGFloat = 5.5
        dot.bounds = CGRect(x: 0, y: 0, width: size, height: size)
        dot.position = localPoint
        dot.cornerRadius = size / 2.0
        dot.backgroundColor = color.withAlphaComponent(0.45).cgColor
        dot.opacity = 0.0
        fxLayer.addSublayer(dot)

        let opacity = CAKeyframeAnimation(keyPath: "opacity")
        opacity.values = [0.55, 0.0]; opacity.keyTimes = [0.0, 1.0]
        opacity.duration = 0.24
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
