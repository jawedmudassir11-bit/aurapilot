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
            return "Screen Recording permission is required. Grant it to AuraPilot.app in System Settings > Privacy & Security > Screen Recording."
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
    private var _isCapturingStream = false
    private var _streamSubscribers: [UUID: (Data) -> Void] = [:]
    private var _streamTimer: DispatchSourceTimer?
    private let captureQueue = DispatchQueue(label: "com.aurapilot.capture", qos: .userInitiated)
    private var _streamFPS: Double = 4.0

    private init() {}

    func lastMeta() -> ScreenshotMeta? {
        lock.lock(); defer { lock.unlock() }
        return _lastMeta
    }

    func captureFrame(
        format: String = "jpeg",
        maxWidth: Int = 1440,
        quality: Double = 0.78,
        includeOverlay: Bool = false,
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
            let mainID = CGMainDisplayID()
            guard let display = content.displays.first(where: { $0.displayID == mainID }) ?? content.displays.first else {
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

                let meta = ScreenshotMeta(
                    displayID: display.displayID,
                    bounds: displayBounds,
                    imageWidth: image.width,
                    imageHeight: image.height,
                    timestamp: Date()
                )

                guard let encoded = Self.encode(image: image, format: format, quality: quality) else {
                    completion(.failure(CaptureError.encodeFailed))
                    return
                }

                self.lock.lock()
                self._lastMeta = meta
                self.lock.unlock()

                completion(.success((encoded, meta)))
            }
        }
    }

    func subscribeStream(fps: Double = 4.0, handler: @escaping (Data) -> Void) -> UUID {
        let id = UUID()
        lock.lock()
        _streamSubscribers[id] = handler
        _streamFPS = max(1.0, min(10.0, fps))
        let shouldStart = !_isCapturingStream
        _isCapturingStream = true
        let activeFPS = _streamFPS
        lock.unlock()

        if shouldStart {
            startStreamLoop(fps: activeFPS)
        }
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
            let intervalMs = Int(max(100, 1000.0 / fps))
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
                self.captureFrame(format: "jpeg", maxWidth: 1280, quality: 0.72, includeOverlay: true) { res in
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
