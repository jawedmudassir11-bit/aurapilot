import Foundation
import CoreGraphics
import ScreenCaptureKit
import ImageIO
import UniformTypeIdentifiers
import AppKit

struct ScreenshotMeta {
    let displayID: CGDirectDisplayID
    let bounds: CGRect
    let imageWidth: Int
    let imageHeight: Int
    let frameDiffPct: Double
    let timestamp: Date
}

enum CaptureError: Error, LocalizedError {
    case screenRecordingDenied
    case noDisplay
    case captureFailed(String)
    case encodeFailed

    var errorDescription: String? {
        switch self {
        case .screenRecordingDenied:
            return "Screen Recording permission is required. Grant it to LumenDesk.app in System Settings > Privacy & Security > Screen & System Audio Recording."
        case .noDisplay:
            return "No active display found."
        case .captureFailed(let msg):
            return "Screen capture failed: \(msg)"
        case .encodeFailed:
            return "Failed to encode captured frame."
        }
    }
}

final class ScreenCapturer {
    static let shared = ScreenCapturer()

    private let lock = NSLock()
    private var _lastMeta: ScreenshotMeta?
    private var _lastThumb: [UInt8] = []
    private var _lastDiffPct: Double = 0.0
    private var _isCapturingStream = false
    private var _streamSubscribers: [UUID: (Data) -> Void] = [:]
    private var _streamTimer: DispatchSourceTimer?
    private let captureQueue = DispatchQueue(label: "com.lumendesk.capture", qos: .userInitiated)
    private var _streamFPS: Double = 6.0

    private init() {}

    func lastMeta() -> ScreenshotMeta? {
        lock.lock(); defer { lock.unlock() }
        return _lastMeta
    }

    func lastFrameDiffPct() -> Double {
        lock.lock(); defer { lock.unlock() }
        return _lastDiffPct
    }

    func captureFrame(
        format: String = "jpeg",
        maxWidth: Int = 1440,
        quality: Double = 0.78,
        includeOverlay: Bool = false,
        displayID: CGDirectDisplayID? = nil,
        drawGrid: Bool = false,
        completion: @escaping (Result<(Data, ScreenshotMeta), Error>) -> Void
    ) {
        if !Permissions.status().screenRecording {
            completion(.failure(CaptureError.screenRecordingDenied))
            return
        }

        SCShareableContent.getExcludingDesktopWindows(false, onScreenWindowsOnly: true) { [weak self] content, error in
            if let error = error {
                completion(.failure(CaptureError.captureFailed(error.localizedDescription)))
                return
            }
            guard let self = self, let content = content else {
                completion(.failure(CaptureError.captureFailed("Empty shareable content")))
                return
            }
            let targetID = displayID ?? CGMainDisplayID()
            guard let display = content.displays.first(where: { $0.displayID == targetID })
                ?? content.displays.first(where: { $0.displayID == CGMainDisplayID() })
                ?? content.displays.first else {
                completion(.failure(CaptureError.noDisplay))
                return
            }

            let excludedWindows: [SCWindow]
            if includeOverlay {
                excludedWindows = []
            } else {
                let myPID = ProcessInfo.processInfo.processIdentifier
                excludedWindows = content.windows.filter { $0.owningApplication?.processID == myPID }
            }

            let filter = SCContentFilter(display: display, excludingWindows: excludedWindows)
            let displayBounds = CGDisplayBounds(display.displayID)

            let srcW = max(1, Int(display.width))
            let srcH = max(1, Int(display.height))
            let targetWidth: Int
            let targetHeight: Int
            if maxWidth > 0 && srcW > maxWidth {
                targetWidth = maxWidth
                targetHeight = max(1, Int((Double(srcH) * Double(maxWidth) / Double(srcW)).rounded()))
            } else {
                targetWidth = srcW
                targetHeight = srcH
            }

            let config = SCStreamConfiguration()
            config.width = targetWidth
            config.height = targetHeight
            config.showsCursor = true
            config.scalesToFit = true

            SCScreenshotManager.captureImage(contentFilter: filter, configuration: config) { cgImage, capErr in
                if let capErr = capErr {
                    completion(.failure(CaptureError.captureFailed(capErr.localizedDescription)))
                    return
                }
                guard let image = cgImage else {
                    completion(.failure(CaptureError.captureFailed("Nil CGImage returned")))
                    return
                }

                let diffPct = self.computeDiff(for: image)
                let outputImage = drawGrid
                    ? (Self.renderPrecisionGrid(on: image, bounds: displayBounds, displayID: display.displayID) ?? image)
                    : image
                let meta = ScreenshotMeta(
                    displayID: display.displayID,
                    bounds: displayBounds,
                    imageWidth: outputImage.width,
                    imageHeight: outputImage.height,
                    frameDiffPct: diffPct,
                    timestamp: Date()
                )

                guard let encoded = Self.encode(image: outputImage, format: format, quality: quality) else {
                    completion(.failure(CaptureError.encodeFailed))
                    return
                }

                self.lock.lock()
                self._lastMeta = meta
                self._lastDiffPct = diffPct
                self.lock.unlock()

                completion(.success((encoded, meta)))
            }
        }
    }

    private func computeDiff(for image: CGImage) -> Double {
        let tw = 48, th = 27
        var buf = [UInt8](repeating: 0, count: tw * th)
        guard let ctx = CGContext(
            data: &buf,
            width: tw,
            height: th,
            bitsPerComponent: 8,
            bytesPerRow: tw,
            space: CGColorSpaceCreateDeviceGray(),
            bitmapInfo: CGImageAlphaInfo.none.rawValue
        ) else { return 0.0 }
        ctx.interpolationQuality = .low
        ctx.draw(image, in: CGRect(x: 0, y: 0, width: tw, height: th))

        lock.lock()
        let prev = _lastThumb
        _lastThumb = buf
        lock.unlock()

        guard prev.count == buf.count else { return 0.0 }
        var totalDiff: Int = 0
        for i in 0..<buf.count {
            totalDiff += abs(Int(buf[i]) - Int(prev[i]))
        }
        let maxDiff = Double(buf.count * 255)
        return round((Double(totalDiff) / maxDiff) * 10000.0) / 100.0
    }

    func subscribeStream(fps: Double = 6.0, handler: @escaping (Data) -> Void) -> UUID {
        let id = UUID()
        lock.lock()
        _streamSubscribers[id] = handler
        _streamFPS = max(1.0, min(30.0, fps))
        let shouldStart = !_isCapturingStream
        _isCapturingStream = true
        let activeFPS = _streamFPS
        lock.unlock()

        if shouldStart { startStreamLoop(fps: activeFPS) }
        return id
    }

    func unsubscribeStream(_ id: UUID) {
        lock.lock()
        _streamSubscribers.removeValue(forKey: id)
        let empty = _streamSubscribers.isEmpty
        if empty { _isCapturingStream = false }
        lock.unlock()

        if empty {
            captureQueue.async { [weak self] in
                self?._streamTimer?.cancel()
                self?._streamTimer = nil
            }
        }
    }

    private func startStreamLoop(fps: Double) {
        captureQueue.async { [weak self] in
            guard let self = self else { return }
            self._streamTimer?.cancel()
            let intervalMs = Int(max(33, 1000.0 / fps))
            let timer = DispatchSource.makeTimerSource(queue: self.captureQueue)
            timer.schedule(deadline: .now(), repeating: .milliseconds(intervalMs))
            var inFlight = false
            timer.setEventHandler { [weak self] in
                guard let self = self, !inFlight else { return }
                self.lock.lock()
                let hasSubs = !self._streamSubscribers.isEmpty
                self.lock.unlock()
                if !hasSubs { return }

                inFlight = true
                self.captureFrame(format: "jpeg", maxWidth: 1280, quality: 0.70, includeOverlay: true) { res in
                    defer { inFlight = false }
                    if case .success(let (data, _)) = res {
                        self.lock.lock()
                        let subs = Array(self._streamSubscribers.values)
                        self.lock.unlock()
                        for cb in subs { cb(data) }
                    }
                }
            }
            self._streamTimer = timer
            timer.resume()
        }
    }

    /// Captures a tight 3x magnified reticle crop centered around (nx, ny) on the target display
    /// so AI models can verify and micro-adjust before clicking (Look-Verify-Click!).
    func captureZoomCrop(
        nx: Double,
        ny: Double,
        displayID: CGDirectDisplayID? = nil,
        cropFraction: Double = 0.22,
        outSize: Int = 360,
        completion: @escaping (Result<(Data, [String: Any]), Error>) -> Void
    ) {
        captureFrame(format: "png", maxWidth: 0, quality: 0.92, includeOverlay: false, displayID: displayID, drawGrid: false) { res in
            switch res {
            case .failure(let err):
                completion(.failure(err))
            case .success(let (rawData, meta)):
                guard let src = CGImageSourceCreateWithData(rawData as CFData, nil),
                      let full = CGImageSourceCreateImageAtIndex(src, 0, nil) else {
                    completion(.failure(CaptureError.encodeFailed))
                    return
                }
                let fw = Double(full.width), fh = Double(full.height)
                let cnx = max(0, min(1, nx)), cny = max(0, min(1, ny))
                let halfW = max(60.0, (fw * max(0.08, min(0.5, cropFraction))) * 0.5)
                let halfH = halfW * (Double(outSize) / Double(max(1, outSize)))
                let cx = cnx * fw, cy = cny * fh
                let cropRect = CGRect(
                    x: max(0, min(fw - halfW * 2, cx - halfW)),
                    y: max(0, min(fh - halfH * 2, cy - halfH)),
                    width: min(fw, halfW * 2),
                    height: min(fh, halfH * 2)
                ).integral

                guard let cropped = full.cropping(to: cropRect),
                      let ctx = CGContext(
                        data: nil,
                        width: outSize,
                        height: outSize,
                        bitsPerComponent: 8,
                        bytesPerRow: 0,
                        space: CGColorSpaceCreateDeviceRGB(),
                        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
                      ) else {
                    completion(.failure(CaptureError.encodeFailed))
                    return
                }
                ctx.interpolationQuality = .high
                ctx.draw(cropped, in: CGRect(x: 0, y: 0, width: outSize, height: outSize))

                // Map actual (nx, ny) point into crop space (CGContext origin is bottom-left!)
                let relX = CGFloat((cx - cropRect.origin.x) / max(1, cropRect.width)) * CGFloat(outSize)
                let relY = CGFloat(1.0 - ((cy - cropRect.origin.y) / max(1, cropRect.height))) * CGFloat(outSize)

                ctx.setStrokeColor(NSColor(srgbRed: 0.04, green: 0.52, blue: 1.0, alpha: 0.92).cgColor)
                ctx.setLineWidth(2.0)
                ctx.strokeEllipse(in: CGRect(x: relX - 16, y: relY - 16, width: 32, height: 32))
                ctx.move(to: CGPoint(x: relX - 28, y: relY)); ctx.addLine(to: CGPoint(x: relX - 6, y: relY))
                ctx.move(to: CGPoint(x: relX + 6, y: relY)); ctx.addLine(to: CGPoint(x: relX + 28, y: relY))
                ctx.move(to: CGPoint(x: relX, y: relY - 28)); ctx.addLine(to: CGPoint(x: relX, y: relY - 6))
                ctx.move(to: CGPoint(x: relX, y: relY + 6)); ctx.addLine(to: CGPoint(x: relX, y: relY + 28))
                ctx.strokePath()

                // Small white center dot
                ctx.setFillColor(NSColor.white.cgColor)
                ctx.fillEllipse(in: CGRect(x: relX - 2.5, y: relY - 2.5, width: 5, height: 5))

                guard let outImg = ctx.makeImage(),
                      let jpeg = Self.encode(image: outImg, format: "jpeg", quality: 0.85) else {
                    completion(.failure(CaptureError.encodeFailed))
                    return
                }
                let ptX = meta.bounds.origin.x + cnx * meta.bounds.width
                let ptY = meta.bounds.origin.y + cny * meta.bounds.height
                let info: [String: Any] = [
                    "displayID": meta.displayID,
                    "nx": cnx,
                    "ny": cny,
                    "x": ptX.rounded(),
                    "y": ptY.rounded(),
                    "cropBoundsNx": [
                        "left": cropRect.origin.x / fw,
                        "top": cropRect.origin.y / fh,
                        "right": (cropRect.origin.x + cropRect.width) / fw,
                        "bottom": (cropRect.origin.y + cropRect.height) / fh
                    ]
                ]
                completion(.success((jpeg, info)))
            }
        }
    }

    /// Renders a clean, subtle Liquid Glass 10x10 coordinate ruler (0.1..0.9 & A..J / 1..10)
    /// directly onto the frame sent to AI models for dead-accurate click grounding!
    private static func renderPrecisionGrid(on image: CGImage, bounds: CGRect, displayID: CGDirectDisplayID) -> CGImage? {
        let w = image.width, h = image.height
        guard let ctx = CGContext(
            data: nil,
            width: w,
            height: h,
            bitsPerComponent: 8,
            bytesPerRow: 0,
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ) else { return nil }

        ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))

        // Draw subtle hairline 10% grid lines
        ctx.setLineWidth(1.0)
        for i in 1..<10 {
            let fx = CGFloat(i) / 10.0
            let isMid = (i == 5)
            ctx.setStrokeColor(NSColor(srgbRed: 0.30, green: 0.64, blue: 1.0, alpha: isMid ? 0.42 : 0.22).cgColor)
            ctx.move(to: CGPoint(x: fx * CGFloat(w), y: 0))
            ctx.addLine(to: CGPoint(x: fx * CGFloat(w), y: CGFloat(h)))
            ctx.move(to: CGPoint(x: 0, y: fx * CGFloat(h)))
            ctx.addLine(to: CGPoint(x: CGFloat(w), y: fx * CGFloat(h)))
            ctx.strokePath()
        }

        // Flip into AppKit drawing coords (top-left origin!) for crisp text labels
        let nsCtx = NSGraphicsContext(cgContext: ctx, flipped: true)
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = nsCtx
        ctx.translateBy(x: 0, y: CGFloat(h))
        ctx.scaleBy(x: 1, y: -1)

        let fontSize = max(9.0, CGFloat(w) / 115.0)
        let attrs: [NSAttributedString.Key: Any] = [
            .font: NSFont.monospacedSystemFont(ofSize: fontSize, weight: .semibold),
            .foregroundColor: NSColor.white.withAlphaComponent(0.95)
        ]
        let bg = NSColor(srgbRed: 0.04, green: 0.10, blue: 0.22, alpha: 0.65)
        let cols = ["A", "B", "C", "D", "E", "F", "G", "H", "I", "J"]

        for i in 0..<10 {
            // Top numeric / column label
            let cx = (CGFloat(i) + 0.5) / 10.0 * CGFloat(w)
            let lbl = "\(cols[i])·\(String(format: "%.1f", (Double(i) + 0.5) / 10.0))"
            let ns = lbl as NSString
            let sz = ns.size(withAttributes: attrs)
            let rect = CGRect(x: cx - sz.width / 2 - 3, y: 3, width: sz.width + 6, height: sz.height + 2)
            bg.setFill(); NSBezierPath(roundedRect: rect, xRadius: 3, yRadius: 3).fill()
            ns.draw(at: CGPoint(x: rect.origin.x + 3, y: rect.origin.y + 1), withAttributes: attrs)

            // Left row label
            let cy = (CGFloat(i) + 0.5) / 10.0 * CGFloat(h)
            let rlbl = "\(i + 1)·\(String(format: "%.1f", (Double(i) + 0.5) / 10.0))"
            let rns = rlbl as NSString
            let rsz = rns.size(withAttributes: attrs)
            let rrect = CGRect(x: 3, y: cy - rsz.height / 2 - 1, width: rsz.width + 6, height: rsz.height + 2)
            bg.setFill(); NSBezierPath(roundedRect: rrect, xRadius: 3, yRadius: 3).fill()
            rns.draw(at: CGPoint(x: rrect.origin.x + 3, y: rrect.origin.y + 1), withAttributes: attrs)
        }

        // Bottom-right display metadata pill
        let info = "D:\(displayID) \(Int(bounds.width))×\(Int(bounds.height)) @(\(Int(bounds.origin.x)),\(Int(bounds.origin.y)))" as NSString
        let isz = info.size(withAttributes: attrs)
        let irect = CGRect(x: CGFloat(w) - isz.width - 12, y: CGFloat(h) - isz.height - 8, width: isz.width + 8, height: isz.height + 4)
        bg.setFill(); NSBezierPath(roundedRect: irect, xRadius: 4, yRadius: 4).fill()
        info.draw(at: CGPoint(x: irect.origin.x + 4, y: irect.origin.y + 2), withAttributes: attrs)

        NSGraphicsContext.restoreGraphicsState()
        return ctx.makeImage()
    }

    private static func encode(image: CGImage, format: String, quality: Double) -> Data? {
        let data = NSMutableData()
        let utType: UTType = (format.lowercased() == "png") ? .png : .jpeg
        guard let dest = CGImageDestinationCreateWithData(data as CFMutableData, utType.identifier as CFString, 1, nil) else {
            return nil
        }
        var props: [CFString: Any] = [:]
        if utType == .jpeg {
            props[kCGImageDestinationLossyCompressionQuality] = max(0.1, min(1.0, quality))
        }
        CGImageDestinationAddImage(dest, image, props as CFDictionary)
        guard CGImageDestinationFinalize(dest) else { return nil }
        return data as Data
    }
}
