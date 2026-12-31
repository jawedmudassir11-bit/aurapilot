import AppKit
import ApplicationServices
import CoreGraphics
import Foundation

/// LumenDesk 7.0.0 — macOS Native AXUIElement Set-of-Mark (#ID) & Closed-Loop Verify Engine.
/// Gives AI exact Retina pixel centers of real macOS buttons, text fields, links, checkboxes,
/// tabs & menu items instead of eyeballing compressed JPEGs. Always Bank-Safe locked!
final class SmartPrecision70 {
    static let shared = SmartPrecision70()

    struct Mark {
        let id: Int
        let role: String
        let label: String
        let rect: CGRect      // Quartz global points
        let nx: Double        // 0..1 on main display
        let ny: Double        // 0..1 on main display
    }

    private let lock = NSLock()
    private var lastMarks: [Mark] = []
    private let interactiveRoles: Set<String> = [
        "AXButton", "AXTextField", "AXTextArea", "AXSearchField", "AXCheckBox",
        "AXRadioButton", "AXPopUpButton", "AXComboBox", "AXLink", "AXTab",
        "AXMenuItem", "AXMenuBarItem", "AXSlider", "AXDisclosureTriangle"
    ]

    private init() {}

    func collectAXMarks(maxCount: Int = 48) -> (app: String, blocked: Bool, marks: [[String: Any]]) {
        let priv = DesktopPrivacyShield.isFrontmostSensitive()
        if priv.blocked {
            lock.lock(); lastMarks.removeAll(); lock.unlock()
            return (priv.app, true, [])
        }
        guard let front = NSWorkspace.shared.frontmostApplication else {
            return ("", false, [])
        }
        let appName = front.localizedName ?? ""
        let mainBounds = CGDisplayBounds(CGMainDisplayID())
        let mw = max(1.0, Double(mainBounds.width))
        let mh = max(1.0, Double(mainBounds.height))

        let axApp = AXUIElementCreateApplication(front.processIdentifier)
        var collected: [Mark] = []
        var visited = 0
        let maxVisit = 450

        func walk(_ el: AXUIElement, depth: Int) {
            if depth > 7 || collected.count >= maxCount || visited >= maxVisit { return }
            visited += 1

            var roleRef: CFTypeRef?
            AXUIElementCopyAttributeValue(el, kAXRoleAttribute as CFString, &roleRef)
            let role = (roleRef as? String) ?? ""

            if interactiveRoles.contains(role) {
                var posRef: CFTypeRef?
                var szRef: CFTypeRef?
                if AXUIElementCopyAttributeValue(el, kAXPositionAttribute as CFString, &posRef) == .success,
                   AXUIElementCopyAttributeValue(el, kAXSizeAttribute as CFString, &szRef) == .success,
                   let pv = posRef, let sv = szRef,
                   CFGetTypeID(pv) == AXValueGetTypeID(), CFGetTypeID(sv) == AXValueGetTypeID() {
                    var pt = CGPoint.zero
                    var sz = CGSize.zero
                    AXValueGetValue(pv as! AXValue, .cgPoint, &pt)
                    AXValueGetValue(sv as! AXValue, .cgSize, &sz)
                    let rect = CGRect(origin: pt, size: sz)
                    if rect.width >= 10 && rect.height >= 10 && rect.intersects(mainBounds) {
                        var titleRef: CFTypeRef?
                        var descRef: CFTypeRef?
                        var valRef: CFTypeRef?
                        AXUIElementCopyAttributeValue(el, kAXTitleAttribute as CFString, &titleRef)
                        AXUIElementCopyAttributeValue(el, kAXDescriptionAttribute as CFString, &descRef)
                        AXUIElementCopyAttributeValue(el, kAXValueAttribute as CFString, &valRef)
                        let rawLabel = [titleRef as? String, descRef as? String, valRef as? String]
                            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
                            .first(where: { !$0.isEmpty }) ?? role.replacingOccurrences(of: "AX", with: "")
                        let cx = Double(rect.midX - mainBounds.minX)
                        let cy = Double(rect.midY - mainBounds.minY)
                        let nx = max(0.0, min(1.0, cx / mw))
                        let ny = max(0.0, min(1.0, cy / mh))
                        let duplicate = collected.contains { abs($0.nx - nx) < 0.008 && abs($0.ny - ny) < 0.008 }
                        if !duplicate {
                            collected.append(Mark(
                                id: collected.count + 1,
                                role: role,
                                label: String(rawLabel.prefix(56)),
                                rect: rect,
                                nx: nx,
                                ny: ny
                            ))
                        }
                    }
                }
            }

            if collected.count >= maxCount || visited >= maxVisit { return }
            var kidsRef: CFTypeRef?
            if AXUIElementCopyAttributeValue(el, kAXChildrenAttribute as CFString, &kidsRef) == .success,
               let kids = kidsRef as? [AXUIElement] {
                for k in kids.prefix(60) {
                    walk(k, depth: depth + 1)
                    if collected.count >= maxCount || visited >= maxVisit { break }
                }
            }
        }

        // Prioritize focused window + menu bar so buttons/inputs come first!
        var winRef: CFTypeRef?
        if AXUIElementCopyAttributeValue(axApp, kAXFocusedWindowAttribute as CFString, &winRef) == .success,
           let win = winRef, CFGetTypeID(win) == AXUIElementGetTypeID() {
            walk(win as! AXUIElement, depth: 0)
        } else {
            walk(axApp, depth: 0)
        }

        lock.lock(); lastMarks = collected; lock.unlock()
        let arr: [[String: Any]] = collected.map {
            [
                "id": $0.id,
                "role": $0.role,
                "label": $0.label,
                "nx": (Double(Int($0.nx * 1000)) / 1000.0),
                "ny": (Double(Int($0.ny * 1000)) / 1000.0),
                "x": Int($0.rect.midX),
                "y": Int($0.rect.midY),
                "w": Int($0.rect.width),
                "h": Int($0.rect.height)
            ]
        }
        return (appName, false, arr)
    }

    func markByID(_ id: Int) -> Mark? {
        lock.lock(); defer { lock.unlock() }
        return lastMarks.first { $0.id == id }
    }

    func findMark(query: String) -> Mark? {
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        guard !q.isEmpty else { return nil }
        lock.lock(); let snap = lastMarks; lock.unlock()
        if let exact = snap.first(where: { $0.label.lowercased() == q }) { return exact }
        return snap.first(where: { $0.label.lowercased().contains(q) })
    }

    /// Overlay crisp Set-of-Mark #1..#48 boxes & pill badges onto a CGImage for visual grounding!
    func drawMarksOverlay(on cg: CGImage, marks: [[String: Any]]) -> Data? {
        let w = cg.width
        let h = cg.height
        let cs = CGColorSpaceCreateDeviceRGB()
        guard let ctx = CGContext(
            data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0,
            space: cs, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ) else { return nil }

        ctx.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
        ctx.setLineWidth(max(1.5, CGFloat(w) / 800.0))

        for m in marks {
            guard let id = m["id"] as? Int,
                  let nx = m["nx"] as? Double,
                  let ny = m["ny"] as? Double else { continue }
            let px = CGFloat(nx) * CGFloat(w)
            let py = CGFloat(1.0 - ny) * CGFloat(h) // CoreGraphics origin bottom-left

            let badgeW: CGFloat = id >= 10 ? 28 : 20
            let badgeH: CGFloat = 18
            let bx = max(2, min(CGFloat(w) - badgeW - 2, px - badgeW / 2))
            let by = max(2, min(CGFloat(h) - badgeH - 2, py - badgeH / 2))

            // Outer cyan ring + dark pill fill
            ctx.setFillColor(CGColor(red: 0.04, green: 0.09, blue: 0.18, alpha: 0.88))
            let path = CGPath(roundedRect: CGRect(x: bx, y: by, width: badgeW, height: badgeH), cornerWidth: 5, cornerHeight: 5, transform: nil)
            ctx.addPath(path); ctx.fillPath()
            ctx.setStrokeColor(CGColor(red: 0.13, green: 0.85, blue: 0.97, alpha: 0.95))
            ctx.addPath(path); ctx.strokePath()

            let attrs: [NSAttributedString.Key: Any] = [
                .font: NSFont.boldSystemFont(ofSize: 11),
                .foregroundColor: NSColor.white
            ]
            let s = NSAttributedString(string: "#\(id)", attributes: attrs)
            let line = CTLineCreateWithAttributedString(s)
            ctx.saveGState()
            ctx.textMatrix = .identity
            let tb = CTLineGetBoundsWithOptions(line, .useOpticalBounds)
            ctx.textPosition = CGPoint(x: bx + (badgeW - tb.width) / 2, y: by + 4)
            CTLineDraw(line, ctx)
            ctx.restoreGState()
        }

        guard let outCG = ctx.makeImage() else { return nil }
        let rep = NSBitmapImageRep(cgImage: outCG)
        return rep.representation(using: .jpeg, properties: [.compressionFactor: 0.78])
    }

    /// Compare two small thumbnails to quantify whether a click actually changed the screen!
    static func frameDiffPct(_ a: CGImage, _ b: CGImage) -> Double {
        let sz = 96
        let cs = CGColorSpaceCreateDeviceGray()
        var bufA = [UInt8](repeating: 0, count: sz * sz)
        var bufB = [UInt8](repeating: 0, count: sz * sz)
        guard let cA = CGContext(data: &bufA, width: sz, height: sz, bitsPerComponent: 8, bytesPerRow: sz, space: cs, bitmapInfo: 0),
              let cB = CGContext(data: &bufB, width: sz, height: sz, bitsPerComponent: 8, bytesPerRow: sz, space: cs, bitmapInfo: 0) else {
            return 0.0
        }
        cA.draw(a, in: CGRect(x: 0, y: 0, width: sz, height: sz))
        cB.draw(b, in: CGRect(x: 0, y: 0, width: sz, height: sz))
        var diff = 0
        for i in 0..<(sz * sz) {
            if abs(Int(bufA[i]) - Int(bufB[i])) > 18 { diff += 1 }
        }
        return Double(Int((Double(diff) / Double(sz * sz)) * 10000.0)) / 100.0
    }
}
