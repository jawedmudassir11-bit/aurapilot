import Foundation
import CoreGraphics
import CoreMedia
import CoreVideo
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
    let source: String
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

private final class LiveStreamOutput: NSObject, SCStreamOutput, SCStreamDelegate {
    let onFrame: (CGImage) -> Void
    let onStop: (Error?) -> Void

    init(onFrame: @escaping (CGImage) -> Void, onStop: @escaping (Error?) -> Void) {
        self.onFrame = onFrame
        self.onStop = onStop
    }

    func stream(_ stream: SCStream, didOutputSampleBuffer sampleBuffer: CMSampleBuffer, of type: SCStreamOutputType) {
        guard type == .screen else { return }
        if let arr = CMSampleBufferGetSampleAttachmentsArray(sampleBuffer, createIfNecessary: false) as? [[SCStreamFrameInfo: Any]],
           let statusRaw = arr.first?[.status] as? Int,
           let status = SCFrameStatus(rawValue: statusRaw),
           status != .complete {
            return
        }
        guard let pb = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        guard let img = Self.copyBGRAImage(from: pb) else { return }
        onFrame(img)
    }

    func stream(_ stream: SCStream, didStopWithError error: Error) {
        onStop(error)
    }

    private static func copyBGRAImage(from pb: CVPixelBuffer) -> CGImage? {
        CVPixelBufferLockBaseAddress(pb, .readOnly)
        defer { CVPixelBufferUnlockBaseAddress(pb, .readOnly) }
        guard let base = CVPixelBufferGetBaseAddress(pb) else { return nil }
        let w = CVPixelBufferGetWidth(pb)
        let h = CVPixelBufferGetHeight(pb)
        let bpr = CVPixelBufferGetBytesPerRow(pb)
        guard w > 0, h > 0, bpr > 0 else { return nil }

        // Single memcpy into owned Data so CVPixelBuffer unlocks safely with zero dangling pointer risk
        let copied = Data(bytes: base, count: bpr * h)
        guard let provider = CGDataProvider(data: copied as CFData) else { return nil }
        let info = CGBitmapInfo(rawValue: CGBitmapInfo.byteOrder32Little.rawValue | CGImageAlphaInfo.premultipliedFirst.rawValue)
        return CGImage(
            width: w,
            height: h,
            bitsPerComponent: 8,
            bitsPerPixel: 32,
            bytesPerRow: bpr,
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: info,
            provider: provider,
            decode: nil,
            shouldInterpolate: false,
            intent: .defaultIntent
        )
    }
}

private final class LiveStreamHolder {
    let key: String
    let displayID: CGDirectDisplayID
    let bounds: CGRect
    let includeOverlay: Bool
    var stream: SCStream?
    var output: LiveStreamOutput?
    var starting: Bool = false
    var latestImage: CGImage?
    var latestTime: Date = .distantPast
    var lastReadTime: Date = Date()
    var frameSeq: UInt64 = 0

    init(key: String, displayID: CGDirectDisplayID, bounds: CGRect, includeOverlay: Bool) {
        self.key = key
        self.displayID = displayID
        self.bounds = bounds
        self.includeOverlay = includeOverlay
    }
}

final class ScreenCapturer {
    static let shared = ScreenCapturer()

    private let lock = NSLock()
    private var _lastMeta: ScreenshotMeta?
    private var _lastAIMeta: ScreenshotMeta?
    private var _metaByDisplay: [CGDirectDisplayID: ScreenshotMeta] = [:]
    private var _lastThumb: [UInt8] = []
    private var _lastDiffPct: Double = 0.0
    private var _lastDiffSeq: UInt64 = 0
    private var _holders: [String: LiveStreamHolder] = [:]
    private var _idleWatchdog: DispatchSourceTimer?
    private var _isCapturingStream = false
    private var _streamSubscribers: [UUID: (Data) -> Void] = [:]
    private var _streamTimer: DispatchSourceTimer?
    private let captureQueue = DispatchQueue(label: "com.lumendesk.capture", qos: .userInitiated)
    private let sampleQueue = DispatchQueue(label: "com.lumendesk.scstream.samples", qos: .userInteractive)
    private var _streamFPS: Double = 15.0
    private var _lastMotionPushTime: Date = .distantPast

    // Auto-sleep persistent SCStream after 6s with zero HTTP reads (0% idle CPU, zero thermal throttling!)
    private let idleSleepSeconds: TimeInterval = 6.0

    private init() {
        startIdleWatchdog()
    }

    func lastMeta() -> ScreenshotMeta? {
        lock.lock(); defer { lock.unlock() }
        return _lastMeta
    }

    func lastAIMeta() -> ScreenshotMeta? {
        lock.lock(); defer { lock.unlock() }
        return _lastAIMeta ?? _lastMeta
    }

    func lastMeta(for displayID: CGDirectDisplayID?) -> ScreenshotMeta? {
        lock.lock(); defer { lock.unlock() }
        if let id = displayID, let m = _metaByDisplay[id] { return m }
        return _lastAIMeta ?? _lastMeta
    }

    func lastFrameDiffPct() -> Double {
        lock.lock(); defer { lock.unlock() }
        return _lastDiffPct
    }

    func latestRawCGImage(displayID: CGDirectDisplayID? = nil) -> CGImage? {
        let did = displayID ?? CGMainDisplayID()
        lock.lock(); defer { lock.unlock() }
        if let h = _holders.values.first(where: { $0.displayID == did && $0.latestImage != nil }) {
            return h.latestImage
        }
        return _holders.values.first(where: { $0.latestImage != nil })?.latestImage
    }

    func activeStreamCount() -> Int {
        lock.lock(); defer { lock.unlock() }
        return _holders.values.filter { $0.stream != nil }.count
    }

    private func startIdleWatchdog() {
        let timer = DispatchSource.makeTimerSource(queue: captureQueue)
        timer.schedule(deadline: .now() + 2.0, repeating: .seconds(2))
        timer.setEventHandler { [weak self] in
            self?.reapIdleStreams()
        }
        _idleWatchdog = timer
        timer.resume()
    }

    private func reapIdleStreams() {
        let now = Date()
        var toStop: [LiveStreamHolder] = []
        lock.lock()
        for (k, h) in _holders {
            if now.timeIntervalSince(h.lastReadTime) >= idleSleepSeconds && !_isCapturingStream {
                toStop.append(h)
                _holders.removeValue(forKey: k)
            }
        }
        lock.unlock()

        for h in toStop {
            if let s = h.stream {
                s.stopCapture { _ in }
            }
            h.stream = nil
            h.output = nil
            h.latestImage = nil
        }
    }

    private func ensureLiveStream(displayID: CGDirectDisplayID, includeOverlay: Bool) {
        let key = "\(displayID)_\(includeOverlay ? 1 : 0)"
        lock.lock()
        if let existing = _holders[key] {
            existing.lastReadTime = Date()
            if existing.stream != nil || existing.starting {
                lock.unlock()
                return
            }
            existing.starting = true
            lock.unlock()
            startSCStream(holder: existing)
            return
        }
        let holder = LiveStreamHolder(key: key, displayID: displayID, bounds: CGDisplayBounds(displayID), includeOverlay: includeOverlay)
        holder.starting = true
        _holders[key] = holder
        lock.unlock()
        startSCStream(holder: holder)
    }

    private func startSCStream(holder: LiveStreamHolder) {
        SCShareableContent.getExcludingDesktopWindows(false, onScreenWindowsOnly: true) { [weak self] content, error in
            guard let self = self else { return }
            if error != nil {
                self.lock.lock()
                holder.starting = false
                self._holders.removeValue(forKey: holder.key)
                self.lock.unlock()
                return
            }
            guard let content = content else {
                self.lock.lock()
                holder.starting = false
                self._holders.removeValue(forKey: holder.key)
                self.lock.unlock()
                return
            }
            guard let display = content.displays.first(where: { $0.displayID == holder.displayID })
                ?? content.displays.first(where: { $0.displayID == CGMainDisplayID() })
                ?? content.displays.first else {
                self.lock.lock()
                holder.starting = false
                self._holders.removeValue(forKey: holder.key)
                self.lock.unlock()
                return
            }

            let excludedWindows: [SCWindow]
            if holder.includeOverlay {
                excludedWindows = []
            } else {
                let myPID = ProcessInfo.processInfo.processIdentifier
                excludedWindows = content.windows.filter { $0.owningApplication?.processID == myPID }
            }
            let filter = SCContentFilter(display: display, excludingWindows: excludedWindows)

            // True 4K 60 FPS hardware ring buffer (auto-sleeps after 6s idle to keep laptop cool!)
            let srcW = max(1, Int(display.width))
            let srcH = max(1, Int(display.height))
            let capW = min(srcW, 3840)
            let capH = max(1, Int((Double(srcH) * Double(capW) / Double(srcW)).rounded()))

            let cfg = SCStreamConfiguration()
            cfg.width = capW
            cfg.height = capH
            cfg.minimumFrameInterval = CMTime(value: 1, timescale: 60) // up to 60 FPS hardware stream
            cfg.queueDepth = 2
            cfg.showsCursor = true
            cfg.scalesToFit = true
            cfg.pixelFormat = kCVPixelFormatType_32BGRA

            let output = LiveStreamOutput(
                onFrame: { [weak self, weak holder] cgImg in
                    guard let self = self, let holder = holder else { return }
                    let now = Date()
                    var pushMotion = false
                    self.lock.lock()
                    holder.latestImage = cgImg
                    holder.latestTime = now
                    holder.frameSeq &+= 1
                    if now.timeIntervalSince(self._lastMotionPushTime) >= 0.18 {
                        self._lastMotionPushTime = now
                        pushMotion = true
                    }
                    self.lock.unlock()
                    if pushMotion { DesktopMotionBuffer.shared.push(cgImg) }
                },
                onStop: { [weak self, weak holder] _ in
                    guard let self = self, let holder = holder else { return }
                    self.lock.lock()
                    holder.stream = nil
                    holder.output = nil
                    holder.starting = false
                    holder.latestImage = nil
                    self._holders.removeValue(forKey: holder.key)
                    self.lock.unlock()
                }
            )

            let stream = SCStream(filter: filter, configuration: cfg, delegate: output)
            do {
                try stream.addStreamOutput(output, type: .screen, sampleHandlerQueue: self.sampleQueue)
                stream.startCapture { [weak self, weak holder] err in
                    guard let self = self, let holder = holder else { return }
                    self.lock.lock()
                    holder.starting = false
                    if err != nil {
                        holder.stream = nil
                        holder.output = nil
                        self._holders.removeValue(forKey: holder.key)
                    } else {
                        holder.stream = stream
                        holder.output = output
                        holder.lastReadTime = Date()
                    }
                    self.lock.unlock()
                }
            } catch {
                self.lock.lock()
                holder.starting = false
                self._holders.removeValue(forKey: holder.key)
                self.lock.unlock()
            }
        }
    }

    func captureFrame(
        format: String = "jpeg",
        maxWidth: Int = 1440,
        quality: Double = 0.78,
        includeOverlay: Bool = false,
        displayID: CGDirectDisplayID? = nil,
        drawGrid: Bool = false,
        marker: CGPoint? = nil,
        forceFresh: Bool = false,
        isSilentPreview: Bool = false,
        completion: @escaping (Result<(Data, ScreenshotMeta), Error>) -> Void
    ) {
        if !Permissions.status().screenRecording {
            completion(.failure(CaptureError.screenRecordingDenied))
            return
        }

        let targetID = displayID ?? CGMainDisplayID()
        // Keep persistent 60 FPS SCStream warm for this display (auto-sleeps after 6s idle)
        ensureLiveStream(displayID: targetID, includeOverlay: includeOverlay)

        // Fast path: serve immediately from hardware SCStream ring buffer when fresh!
        if !forceFresh {
            let key = "\(targetID)_\(includeOverlay ? 1 : 0)"
            lock.lock()
            let holder = _holders[key]
            let img = holder?.latestImage
            let age = holder.map { Date().timeIntervalSince($0.latestTime) } ?? 999
            let seq = holder?.frameSeq ?? 0
            let bounds = holder?.bounds ?? CGDisplayBounds(targetID)
            let actualID = holder?.displayID ?? targetID
            holder?.lastReadTime = Date()
            lock.unlock()

            if let rawImg = img, age < 0.35 {
                let captured = rawImg
                captureQueue.async { [weak self] in
                    guard let self = self else { return }
                    let scaled = (maxWidth > 0 && captured.width > maxWidth)
                        ? (Self.downscale(image: captured, maxWidth: maxWidth) ?? captured)
                        : captured
                    let diffPct = self.computeDiff(for: scaled, seq: seq)
                    let outImg = (drawGrid || marker != nil)
                        ? (Self.renderPrecisionGrid(on: scaled, bounds: bounds, displayID: actualID, drawGrid: drawGrid, marker: marker) ?? scaled)
                        : scaled
                    guard let encoded = Self.encode(image: outImg, format: format, quality: quality) else {
                        completion(.failure(CaptureError.encodeFailed))
                        return
                    }
                    let meta = ScreenshotMeta(
                        displayID: actualID,
                        bounds: bounds,
                        imageWidth: outImg.width,
                        imageHeight: outImg.height,
                        frameDiffPct: diffPct,
                        timestamp: Date(),
                        source: "stream"
                    )
                    self.lock.lock()
                    self._lastMeta = meta
                    self._metaByDisplay[actualID] = meta
                    if !isSilentPreview { self._lastAIMeta = meta }
                    self._lastDiffPct = diffPct
                    self.lock.unlock()
                    completion(.success((encoded, meta)))
                }
                return
            }
        }

        // Cold-start / forced fresh fallback via SCScreenshotManager while SCStream warms up
        SCShareableContent.getExcludingDesktopWindows(false, onScreenWindowsOnly: true) { [weak self] content, error in
            if let error = error {
                completion(.failure(CaptureError.captureFailed(error.localizedDescription)))
                return
            }
            guard let self = self, let content = content else {
                completion(.failure(CaptureError.captureFailed("Empty shareable content")))
                return
            }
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

                let diffPct = self.computeDiff(for: image, seq: nil)
                let outputImage = (drawGrid || marker != nil)
                    ? (Self.renderPrecisionGrid(on: image, bounds: displayBounds, displayID: display.displayID, drawGrid: drawGrid, marker: marker) ?? image)
                    : image
                let meta = ScreenshotMeta(
                    displayID: display.displayID,
                    bounds: displayBounds,
                    imageWidth: outputImage.width,
                    imageHeight: outputImage.height,
                    frameDiffPct: diffPct,
                    timestamp: Date(),
                    source: "snapshot"
                )

                guard let encoded = Self.encode(image: outputImage, format: format, quality: quality) else {
                    completion(.failure(CaptureError.encodeFailed))
                    return
                }

                self.lock.lock()
                self._lastMeta = meta
                self._metaByDisplay[display.displayID] = meta
                if !isSilentPreview { self._lastAIMeta = meta }
                self._lastDiffPct = diffPct
                self.lock.unlock()

                completion(.success((encoded, meta)))
            }
        }
    }

    private func computeDiff(for image: CGImage, seq: UInt64?) -> Double {
        if let seq = seq {
            lock.lock()
            if seq == _lastDiffSeq && _lastDiffSeq != 0 {
                let cached = _lastDiffPct
                lock.unlock()
                return cached
            }
            lock.unlock()
        }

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
        if let seq = seq { _lastDiffSeq = seq }
        lock.unlock()

        guard prev.count == buf.count else { return 0.0 }
        var totalDiff: Int = 0
        for i in 0..<buf.count {
            totalDiff += abs(Int(buf[i]) - Int(prev[i]))
        }
        let maxDiff = Double(buf.count * 255)
        return round((Double(totalDiff) / maxDiff) * 10000.0) / 100.0
    }

    func subscribeStream(fps: Double = 30.0, handler: @escaping (Data) -> Void) -> UUID {
        let id = UUID()
        lock.lock()
        _streamSubscribers[id] = handler
        _streamFPS = max(1.0, min(60.0, fps))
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
            let intervalMs = Int(max(16, 1000.0 / fps))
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
                self.captureFrame(format: "jpeg", maxWidth: 1280, quality: 0.68, includeOverlay: true, isSilentPreview: true) { res in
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
                let halfH = halfW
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

                ctx.setStrokeColor(NSColor(srgbRed: 0.09, green: 0.58, blue: 0.96, alpha: 0.96).cgColor)
                ctx.setLineWidth(2.0)
                ctx.strokeEllipse(in: CGRect(x: relX - 16, y: relY - 16, width: 32, height: 32))
                ctx.move(to: CGPoint(x: relX - 28, y: relY)); ctx.addLine(to: CGPoint(x: relX - 6, y: relY))
                ctx.move(to: CGPoint(x: relX + 6, y: relY)); ctx.addLine(to: CGPoint(x: relX + 28, y: relY))
                ctx.move(to: CGPoint(x: relX, y: relY - 28)); ctx.addLine(to: CGPoint(x: relX, y: relY - 6))
                ctx.move(to: CGPoint(x: relX, y: relY + 6)); ctx.addLine(to: CGPoint(x: relX, y: relY + 28))
                ctx.strokePath()

                ctx.setFillColor(NSColor.white.cgColor)
                ctx.fillEllipse(in: CGRect(x: relX - 2.5, y: relY - 2.5, width: 5, height: 5))

                // Subtle exact bounds pill in top-left of zoom crop
                let nsCtx = NSGraphicsContext(cgContext: ctx, flipped: true)
                NSGraphicsContext.saveGraphicsState()
                NSGraphicsContext.current = nsCtx
                ctx.translateBy(x: 0, y: CGFloat(outSize))
                ctx.scaleBy(x: 1, y: -1)
                let l = cropRect.origin.x / fw, t = cropRect.origin.y / fh
                let r = (cropRect.origin.x + cropRect.width) / fw, b = (cropRect.origin.y + cropRect.height) / fh
                let tag = String(format: "Zoom (%.3f,%.3f)  X:[%.2f..%.2f] Y:[%.2f..%.2f]", cnx, cny, l, r, t, b) as NSString
                let attrs: [NSAttributedString.Key: Any] = [
                    .font: NSFont.monospacedSystemFont(ofSize: 10, weight: .semibold),
                    .foregroundColor: NSColor.white
                ]
                let sz = tag.size(withAttributes: attrs)
                NSColor(srgbRed: 0.09, green: 0.11, blue: 0.14, alpha: 0.78).setFill()
                NSBezierPath(roundedRect: CGRect(x: 6, y: 6, width: sz.width + 10, height: sz.height + 4), xRadius: 4, yRadius: 4).fill()
                tag.draw(at: CGPoint(x: 11, y: 8), withAttributes: attrs)
                NSGraphicsContext.restoreGraphicsState()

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
                    "cropBoundsNx": ["left": l, "top": t, "right": r, "bottom": b]
                ]
                completion(.success((jpeg, info)))
            }
        }
    }

    private static func downscale(image: CGImage, maxWidth: Int) -> CGImage? {
        let w = maxWidth
        let h = max(1, Int((Double(image.height) * Double(maxWidth) / Double(image.width)).rounded()))
        guard let ctx = CGContext(
            data: nil,
            width: w,
            height: h,
            bitsPerComponent: 8,
            bytesPerRow: 0,
            space: CGColorSpaceCreateDeviceRGB(),
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ) else { return nil }
        ctx.interpolationQuality = .low
        ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
        return ctx.makeImage()
    }

    /// Renders an exact 10x10 Precision Grid (divider lines labeled 0.1..0.9, cell centers
    /// labeled with exact 2-decimal coords A·0.05 .. J·0.95 — ZERO banker's rounding ambiguity!)
    /// and optionally draws a crisp post-click verification crosshair at normalized `marker`.
    private static func renderPrecisionGrid(
        on image: CGImage,
        bounds: CGRect,
        displayID: CGDirectDisplayID,
        drawGrid: Bool,
        marker: CGPoint?
    ) -> CGImage? {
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

        // Flip into AppKit top-left origin so grid lines, divider ticks, labels, and marker all align identically!
        let nsCtx = NSGraphicsContext(cgContext: ctx, flipped: true)
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = nsCtx
        ctx.translateBy(x: 0, y: CGFloat(h))
        ctx.scaleBy(x: 1, y: -1)

        let fontSize = max(8.5, CGFloat(w) / 128.0)
        let attrs: [NSAttributedString.Key: Any] = [
            .font: NSFont.monospacedSystemFont(ofSize: fontSize, weight: .semibold),
            .foregroundColor: NSColor.white.withAlphaComponent(0.96)
        ]
        let divAttrs: [NSAttributedString.Key: Any] = [
            .font: NSFont.monospacedSystemFont(ofSize: max(7.5, fontSize - 1.5), weight: .bold),
            .foregroundColor: NSColor(srgbRed: 0.13, green: 0.85, blue: 0.97, alpha: 0.95)
        ]
        let bg = NSColor(srgbRed: 0.09, green: 0.11, blue: 0.14, alpha: 0.72)

        if drawGrid {
            ctx.setLineWidth(1.0)
            for i in 1..<10 {
                let f = CGFloat(i) / 10.0
                let isMid = (i == 5)
                ctx.setStrokeColor(NSColor(srgbRed: 0.22, green: 0.58, blue: 0.96, alpha: isMid ? 0.50 : 0.24).cgColor)
                ctx.move(to: CGPoint(x: f * CGFloat(w), y: 0))
                ctx.addLine(to: CGPoint(x: f * CGFloat(w), y: CGFloat(h)))
                ctx.move(to: CGPoint(x: 0, y: f * CGFloat(h)))
                ctx.addLine(to: CGPoint(x: CGFloat(w), y: f * CGFloat(h)))
                ctx.strokePath()

                // Exact divider coordinate pills (0.1..0.9) on bottom/right edge
                let dl = String(format: "%.1f", Double(i) / 10.0) as NSString
                let dsz = dl.size(withAttributes: divAttrs)
                let bx = f * CGFloat(w) - dsz.width / 2
                bg.setFill(); NSBezierPath(roundedRect: CGRect(x: bx - 2, y: CGFloat(h) - dsz.height - 26, width: dsz.width + 4, height: dsz.height + 2), xRadius: 2, yRadius: 2).fill()
                dl.draw(at: CGPoint(x: bx, y: CGFloat(h) - dsz.height - 25), withAttributes: divAttrs)

                let ry = f * CGFloat(h) - dsz.height / 2
                bg.setFill(); NSBezierPath(roundedRect: CGRect(x: CGFloat(w) - dsz.width - 7, y: ry - 1, width: dsz.width + 4, height: dsz.height + 2), xRadius: 2, yRadius: 2).fill()
                dl.draw(at: CGPoint(x: CGFloat(w) - dsz.width - 5, y: ry), withAttributes: divAttrs)
            }

            let cols = ["A", "B", "C", "D", "E", "F", "G", "H", "I", "J"]
            for i in 0..<10 {
                // Exact 2-decimal center coords (A·0.05, B·0.15, ..., J·0.95)
                let centerVal = (Double(i) + 0.5) / 10.0
                let cx = CGFloat(centerVal) * CGFloat(w)
                let lbl = "\(cols[i])·\(String(format: "%.2f", centerVal))" as NSString
                let sz = lbl.size(withAttributes: attrs)
                let rect = CGRect(x: cx - sz.width / 2 - 3, y: 3, width: sz.width + 6, height: sz.height + 2)
                bg.setFill(); NSBezierPath(roundedRect: rect, xRadius: 3, yRadius: 3).fill()
                lbl.draw(at: CGPoint(x: rect.origin.x + 3, y: rect.origin.y + 1), withAttributes: attrs)

                let cy = CGFloat(centerVal) * CGFloat(h)
                let rlbl = "\(i + 1)·\(String(format: "%.2f", centerVal))" as NSString
                let rsz = rlbl.size(withAttributes: attrs)
                let rrect = CGRect(x: 3, y: cy - rsz.height / 2 - 1, width: rsz.width + 6, height: rsz.height + 2)
                bg.setFill(); NSBezierPath(roundedRect: rrect, xRadius: 3, yRadius: 3).fill()
                rlbl.draw(at: CGPoint(x: rrect.origin.x + 3, y: rrect.origin.y + 1), withAttributes: attrs)
            }

            let info = "D:\(displayID) \(Int(bounds.width))×\(Int(bounds.height)) @(\(Int(bounds.origin.x)),\(Int(bounds.origin.y)))" as NSString
            let isz = info.size(withAttributes: attrs)
            let irect = CGRect(x: CGFloat(w) - isz.width - 12, y: CGFloat(h) - isz.height - 6, width: isz.width + 8, height: isz.height + 4)
            bg.setFill(); NSBezierPath(roundedRect: irect, xRadius: 4, yRadius: 4).fill()
            info.draw(at: CGPoint(x: irect.origin.x + 4, y: irect.origin.y + 2), withAttributes: attrs)
        }

        // Optional post-click verification reticle (shows EXACTLY where the click landed!)
        if let m = marker {
            let mx = max(0, min(1, m.x)) * CGFloat(w)
            let my = max(0, min(1, m.y)) * CGFloat(h)
            ctx.setLineWidth(2.5)
            ctx.setStrokeColor(NSColor(srgbRed: 1.0, green: 0.24, blue: 0.45, alpha: 0.96).cgColor)
            ctx.strokeEllipse(in: CGRect(x: mx - 18, y: my - 18, width: 36, height: 36))
            ctx.move(to: CGPoint(x: mx - 30, y: my)); ctx.addLine(to: CGPoint(x: mx - 6, y: my))
            ctx.move(to: CGPoint(x: mx + 6, y: my)); ctx.addLine(to: CGPoint(x: mx + 30, y: my))
            ctx.move(to: CGPoint(x: mx, y: my - 30)); ctx.addLine(to: CGPoint(x: mx, y: my - 6))
            ctx.move(to: CGPoint(x: mx, y: my + 6)); ctx.addLine(to: CGPoint(x: mx, y: my + 30))
            ctx.strokePath()
            ctx.setFillColor(NSColor.white.cgColor)
            ctx.fillEllipse(in: CGRect(x: mx - 3, y: my - 3, width: 6, height: 6))

            let mtag = String(format: "CLICK (%.3f, %.3f)", m.x, m.y) as NSString
            let msz = mtag.size(withAttributes: attrs)
            let tx = min(CGFloat(w) - msz.width - 10, max(6, mx + 22))
            let ty = max(24, min(CGFloat(h) - msz.height - 28, my - msz.height / 2))
            NSColor(srgbRed: 0.85, green: 0.14, blue: 0.34, alpha: 0.90).setFill()
            NSBezierPath(roundedRect: CGRect(x: tx - 4, y: ty - 2, width: msz.width + 8, height: msz.height + 4), xRadius: 4, yRadius: 4).fill()
            mtag.draw(at: CGPoint(x: tx, y: ty), withAttributes: attrs)
        }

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
