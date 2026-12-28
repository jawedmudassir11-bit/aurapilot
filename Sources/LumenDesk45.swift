import Foundation
import CoreGraphics
import Vision
import AppKit
import ImageIO
import UniformTypeIdentifiers

// MARK: - LumenDesk 4.5.0 Universal Genre Brains (Zero Cheats / Zero Aimbots)

struct DesktopGenreBrain: Identifiable, Codable {
    let id: String
    let title: String
    let summary: String
}

enum UniversalDesktopGames {
    static let all: [DesktopGenreBrain] = [
        .init(id: "sandbox_survival", title: "Sandbox & Survival", summary: "Minecraft, Terraria, Stardew Valley — resource loop, lighting, shelter, verified commands."),
        .init(id: "match3_puzzle", title: "Match-3 & Puzzle", summary: "Candy Crush, Bejeweled, 2048, Tetris — 5-match > L/T > 4-match > bottom cascade."),
        .init(id: "turn_based_board", title: "Turn-Based & Strategy", summary: "Chess, Civ, Slay the Spire — deep multi-move planning and economy checks."),
        .init(id: "obby_platformer", title: "Obby & Platformer", summary: "Roblox obbies & runners — 2×2 motion strip velocity reading before jumps."),
        .init(id: "tycoon_idle", title: "Tycoon, Sim & Idle", summary: "Simulators & base builders — ROI upgrade math & OCR price reading."),
        .init(id: "action_arpg_sp", title: "Single-Player Action", summary: "Stamina/HP watch, dodge timing coach, enemy spacing strips."),
        .init(id: "racing_coach", title: "Racing Coach", summary: "Braking points, apex lines, tuning & menu navigation."),
        .init(id: "rhythm_coach", title: "Rhythm Coach", summary: "Geometry Dash / osu! practice checkpoints & timing coaching (no synthetic ranked inputs).")
    ]

    static func jsonArray() -> [[String: String]] {
        all.map { ["id": $0.id, "title": $0.title, "summary": $0.summary] }
    }
}

// MARK: - On-Device Apple Vision OCR (Zero API, Zero Dependencies!)

enum DesktopVisionOCR {
    static func recognize(image: CGImage, maxItems: Int = 60) -> [[String: Any]] {
        let request = VNRecognizeTextRequest()
        request.recognitionLevel = .accurate
        request.usesLanguageCorrection = false
        let handler = VNImageRequestHandler(cgImage: image, options: [:])
        do {
            try handler.perform([request])
        } catch {
            return []
        }
        guard let results = request.results else { return [] }
        var out: [[String: Any]] = []
        for obs in results {
            guard let top = obs.topCandidates(1).first else { continue }
            let box = obs.boundingBox
            // Vision origin is bottom-left; flip Y to top-left normalized (0..1)
            let cx = Double(box.midX)
            let cy = Double(1.0 - box.midY)
            out.append([
                "text": String(top.string.prefix(80)),
                "nx": (cx * 1000).rounded() / 1000,
                "ny": (cy * 1000).rounded() / 1000,
                "confidence": Double(top.confidence)
            ])
            if out.count >= maxItems { break }
        }
        return out
    }
}

// MARK: - 2×2 Temporal Motion Strip Ring Buffer (Velocity / Direction in 1 Frame!)

final class DesktopMotionBuffer {
    static let shared = DesktopMotionBuffer()
    private let lock = NSLock()
    private var frames: [(image: CGImage, time: Date)] = []
    private init() {}

    func push(_ cg: CGImage) {
        lock.lock()
        frames.append((cg, Date()))
        if frames.count > 5 { frames.removeFirst() }
        lock.unlock()
    }

    func buildStripJPEG(quality: Double = 0.78) -> Data? {
        lock.lock()
        let snap = Array(frames.suffix(4))
        lock.unlock()
        guard let first = snap.first?.image else { return nil }

        let cellW = 480
        let cellH = max(220, min(540, Int(Double(first.height) / Double(max(1, first.width)) * Double(cellW))))
        let totalW = cellW * 2
        let totalH = cellH * 2

        let colorSpace = CGColorSpaceCreateDeviceRGB()
        guard let ctx = CGContext(
            data: nil, width: totalW, height: totalH,
            bitsPerComponent: 8, bytesPerRow: totalW * 4,
            space: colorSpace,
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ) else { return nil }

        ctx.setFillColor(red: 12/255, green: 16/255, blue: 24/255, alpha: 1)
        ctx.fill(CGRect(x: 0, y: 0, width: totalW, height: totalH))

        let padded: [(CGImage, Date)]
        if snap.count >= 4 {
            padded = snap
        } else {
            padded = Array(repeating: snap[0], count: 4 - snap.count) + snap
        }
        for (i, item) in padded.enumerated() {
            let col = i % 2
            let row = i / 2
            // CGContext origin is bottom-left; top row is row==0 -> y = cellH
            let rect = CGRect(x: col * cellW, y: (1 - row) * cellH, width: cellW, height: cellH)
            ctx.draw(item.0, in: rect)
            ctx.setStrokeColor(red: 33/255, green: 216/255, blue: 247/255, alpha: 0.7)
            ctx.setLineWidth(2.5)
            ctx.stroke(rect)
        }
        guard let stitched = ctx.makeImage() else { return nil }
        let out = NSMutableData()
        guard let dest = CGImageDestinationCreateWithData(out, UTType.jpeg.identifier as CFString, 1, nil) else { return nil }
        CGImageDestinationAddImage(dest, stitched, [kCGImageDestinationLossyCompressionQuality: quality] as CFDictionary)
        return CGImageDestinationFinalize(dest) ? (out as Data) : nil
    }
}

// MARK: - Local API Key Pool (Unlimited keys, latency benchmarked, strictly chmod 0600!)

struct DesktopKeyEntry: Codable, Identifiable {
    var id: String { key }
    let key: String
    var latencyMs: Int = 0
    var status: String = "READY"

    var masked: String {
        if key.count <= 10 { return "••••" }
        return "\(key.prefix(6))…\(key.suffix(4))"
    }
}

final class DesktopKeyPool: ObservableObject {
    static let shared = DesktopKeyPool()
    @Published var entries: [DesktopKeyEntry] = []
    private let fileURL: URL

    private init() {
        let dir = FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent(".lumendesk", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
        fileURL = dir.appendingPathComponent("keys.json")
        load()
    }

    func addBulk(_ raw: String) {
        let parts = raw.split { $0.isWhitespace || $0 == "," || $0 == ";" }.map(String.init).filter { $0.count >= 10 }
        let existing = Set(entries.map(\.key))
        for p in parts where !existing.contains(p) {
            entries.append(DesktopKeyEntry(key: p))
        }
        save()
    }

    func remove(_ key: String) {
        entries.removeAll { $0.key == key }
        save()
    }

    func benchmarkAll(completion: @escaping () -> Void) {
        let group = DispatchGroup()
        let lock = NSLock()
        var updated = entries
        for i in updated.indices {
            let k = updated[i].key
            guard let enc = k.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
                  let url = URL(string: "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1&key=\(enc)") else { continue }
            group.enter()
            let t0 = Date()
            var req = URLRequest(url: url)
            req.timeoutInterval = 8
            URLSession.shared.dataTask(with: req) { _, resp, err in
                let ms = max(1, Int(Date().timeIntervalSince(t0) * 1000))
                let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
                lock.lock()
                if let err = err {
                    updated[i].status = "ERR"
                    updated[i].latencyMs = 0
                    _ = err
                } else if (200...299).contains(code) {
                    updated[i].status = "READY"
                    updated[i].latencyMs = ms
                } else {
                    updated[i].status = code == 429 ? "WAIT" : "INVALID"
                    updated[i].latencyMs = ms
                }
                lock.unlock()
                group.leave()
            }.resume()
        }
        group.notify(queue: .main) {
            updated.sort { a, b in
                let pa = a.status == "READY" ? (a.latencyMs > 0 ? a.latencyMs : 99998) : 999999
                let pb = b.status == "READY" ? (b.latencyMs > 0 ? b.latencyMs : 99998) : 999999
                return pa < pb
            }
            self.entries = updated
            self.save()
            completion()
        }
    }

    private func load() {
        guard let data = try? Data(contentsOf: fileURL),
              let arr = try? JSONDecoder().decode([DesktopKeyEntry].self, from: data) else { return }
        entries = arr
    }

    private func save() {
        guard let data = try? JSONEncoder().encode(entries) else { return }
        try? data.write(to: fileURL, options: .atomic)
        try? FileManager.default.setAttributes([.posixPermissions: 0o600], ofItemAtPath: fileURL.path)
    }
}

// MARK: - In-App Auto-Updater (Universal .dmg, matches Android APK updater!)

struct DesktopUpdateInfo: Codable {
    let versionCode: Int
    let versionName: String
    let macDmgUrl: String
    let winExeUrl: String
    let notes: String
}

final class DesktopUpdater: ObservableObject {
    static let shared = DesktopUpdater()
    static let localVersionCode = 500
    static let localVersionName = "5.0.0"
    static let feedURL = URL(string: "https://jawedmudassir11-bit.github.io/aurapilot/desktop-version.json")!

    @Published var available: DesktopUpdateInfo?
    @Published var statusText: String = "Up to date (v5.0.0)"
    @Published var busy: Bool = false

    private init() {}

    func check(silent: Bool = false) {
        if !silent { statusText = "Checking for updates…" }
        var req = URLRequest(url: Self.feedURL)
        req.cachePolicy = .reloadIgnoringLocalCacheData
        req.timeoutInterval = 10
        URLSession.shared.dataTask(with: req) { data, _, err in
            DispatchQueue.main.async {
                if let err = err {
                    if !silent { self.statusText = "Check failed: \(err.localizedDescription)" }
                    return
                }
                guard let data = data,
                      let info = try? JSONDecoder().decode(DesktopUpdateInfo.self, from: data) else {
                    if !silent { self.statusText = "Invalid update feed." }
                    return
                }
                if info.versionCode > Self.localVersionCode {
                    self.available = info
                    self.statusText = "Update v\(info.versionName) available!"
                } else {
                    self.available = nil
                    if !silent { self.statusText = "Latest version installed (v\(Self.localVersionName))" }
                }
            }
        }.resume()
    }

    func downloadAndOpenDmg() {
        guard let info = available, let url = URL(string: info.macDmgUrl) else { return }
        busy = true
        statusText = "Downloading v\(info.versionName)…"
        URLSession.shared.downloadTask(with: url) { tmp, _, err in
            DispatchQueue.main.async {
                self.busy = false
                if let err = err {
                    self.statusText = "Download failed: \(err.localizedDescription)"
                    return
                }
                guard let tmp = tmp else { self.statusText = "Empty download."; return }
                let dlDir = FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask).first
                    ?? FileManager.default.temporaryDirectory
                let dest = dlDir.appendingPathComponent("LumenDesk-macOS-v\(info.versionName)-Universal.dmg")
                try? FileManager.default.removeItem(at: dest)
                do {
                    try FileManager.default.moveItem(at: tmp, to: dest)
                    self.statusText = "Opened DMG in Finder — drag LumenDesk to Applications!"
                    NSWorkspace.shared.open(dest)
                } catch {
                    self.statusText = "Save error: \(error.localizedDescription)"
                }
            }
        }.resume()
    }
}
