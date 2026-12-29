import Foundation
import Vision
import UIKit
import SwiftUI

// MARK: - API Key Pool (Unlimited keys, latency tested, stored strictly locally!)

struct iOSKeyEntry: Codable, Identifiable {
    var id: String { key }
    let key: String
    var latencyMs: Int = 0
    var health: String = "READY"
    var masked: String {
        key.count <= 10 ? "••••" : "\(key.prefix(6))…\(key.suffix(4))"
    }
}

@MainActor
final class iOSKeyPool: ObservableObject {
    @Published var entries: [iOSKeyEntry] = []
    @Published var testing = false
    private let defaultsKey = "lumendesk_ios_keys"

    init() { load() }

    func addBulk(_ raw: String) {
        let tokens = raw.split { $0.isWhitespace || $0 == "," || $0 == ";" }
            .map(String.init)
            .filter { $0.count >= 10 }
        let existing = Set(entries.map(\.key))
        for t in tokens where !existing.contains(t) {
            entries.append(iOSKeyEntry(key: t))
        }
        save()
    }

    func remove(_ key: String) {
        entries.removeAll { $0.key == key }
        save()
    }

    func activeKey() -> String? {
        entries.first { $0.health == "READY" }?.key ?? entries.first?.key
    }

    func benchmarkAll() {
        guard !entries.isEmpty else { return }
        testing = true
        let snapshot = entries
        Task {
            var results: [iOSKeyEntry] = []
            for var item in snapshot {
                let start = Date()
                if let enc = item.key.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
                   let url = URL(string: "https://generativelanguage.googleapis.com/v1beta/models?pageSize=1&key=\(enc)") {
                    var req = URLRequest(url: url)
                    req.timeoutInterval = 8
                    do {
                        let (_, resp) = try await URLSession.shared.data(for: req)
                        let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
                        item.latencyMs = max(1, Int(Date().timeIntervalSince(start) * 1000))
                        item.health = (200...299).contains(code) ? "READY" : (code == 429 ? "COOLDOWN" : "INVALID")
                    } catch {
                        item.health = "ERR"
                        item.latencyMs = 0
                    }
                }
                results.append(item)
            }
            results.sort { a, b in
                let pa = a.health == "READY" ? (a.latencyMs > 0 ? a.latencyMs : 99998) : 999999
                let pb = b.health == "READY" ? (b.latencyMs > 0 ? b.latencyMs : 99998) : 999999
                return pa < pb
            }
            self.entries = results
            self.save()
            self.testing = false
        }
    }

    private func load() {
        guard let data = UserDefaults.standard.data(forKey: defaultsKey),
              let arr = try? JSONDecoder().decode([iOSKeyEntry].self, from: data) else { return }
        entries = arr
    }

    private func save() {
        if let data = try? JSONEncoder().encode(entries) {
            UserDefaults.standard.set(data, forKey: defaultsKey)
        }
    }
}

// MARK: - 8 Universal Genre Brains (Zero Cheats / Zero Aimbots)

struct iOSGenreBrain: Identifiable {
    let id: String
    let title: String
    let tip: String
}

enum iOSGenreBrains {
    static let all: [iOSGenreBrain] = [
        .init(id: "sandbox_survival", title: "Sandbox & Survival", tip: "Minecraft, Terraria, Stardew — survival loop, builds, lighting, commands."),
        .init(id: "match3_puzzle", title: "Match-3 & Puzzle", tip: "Candy Crush, Royal Match, 2048 — 5-match > L/T > 4-match > cascade."),
        .init(id: "turn_based_board", title: "Turn-Based & Strategy", tip: "Chess, Slay the Spire, Clash-style planning — 2–3 moves ahead."),
        .init(id: "obby_platformer", title: "Obby & Platformer", tip: "Roblox obbies & runners — jump timing & checkpoint coaching."),
        .init(id: "tycoon_idle", title: "Tycoon, Sim & Idle", tip: "ROI upgrade order & rebirth planning."),
        .init(id: "action_arpg_sp", title: "Single-Player Action", tip: "Stamina, dodge window & boss phase coaching."),
        .init(id: "racing_coach", title: "Racing Coach", tip: "Braking zones, apex lines & tuning advice."),
        .init(id: "rhythm_coach", title: "Rhythm Coach", tip: "Geometry Dash practice mode checkpoints & rhythm tips.")
    ]
}

// MARK: - On-Device Apple Vision OCR

enum iOSVisionOCR {
    static func recognize(_ image: UIImage) -> [String] {
        guard let cg = image.cgImage else { return [] }
        let req = VNRecognizeTextRequest()
        req.recognitionLevel = .accurate
        let handler = VNImageRequestHandler(cgImage: cg, options: [:])
        try? handler.perform([req])
        return (req.results ?? []).compactMap { $0.topCandidates(1).first?.string }
    }
}

// MARK: - Remote Mac / Windows LumenDesk Client (Wi-Fi / Tailscale)

@MainActor
final class RemoteDesktopClient: ObservableObject {
    @Published var host = UserDefaults.standard.string(forKey: "ld_remote_host") ?? "http://127.0.0.1:47921"
    @Published var token = UserDefaults.standard.string(forKey: "ld_remote_token") ?? ""
    @Published var status = "Not connected"

    func save() {
        UserDefaults.standard.set(host, forKey: "ld_remote_host")
        UserDefaults.standard.set(token, forKey: "ld_remote_token")
    }

    func ping() {
        save()
        guard let url = URL(string: host.trimmingCharacters(in: CharacterSet(charactersIn: "/")) + "/health") else {
            status = "Invalid URL"
            return
        }
        Task {
            do {
                let (data, _) = try await URLSession.shared.data(from: url)
                let text = String(data: data, encoding: .utf8) ?? ""
                status = text.contains("\"ok\"") ? "Connected to desktop!" : "Unexpected response"
            } catch {
                status = "Offline: \(error.localizedDescription)"
            }
        }
    }

    func sendReflex(_ command: String) {
        save()
        guard let url = URL(string: host.trimmingCharacters(in: CharacterSet(charactersIn: "/")) + "/api/reflex") else { return }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json", forHTTPHeaderField: "Content-Type")
        req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        req.httpBody = try? JSONSerialization.data(withJSONObject: ["command": command])
        Task {
            do {
                let (_, resp) = try await URLSession.shared.data(for: req)
                let code = (resp as? HTTPURLResponse)?.statusCode ?? 0
                status = (200...299).contains(code) ? "Sent: \(command)" : "HTTP \(code)"
            } catch {
                status = "Failed: \(error.localizedDescription)"
            }
        }
    }
}

// MARK: - In-App Update Checker (ios-version.json)

struct iOSUpdateInfo: Codable {
    let versionCode: Int
    let versionName: String
    let ipaUrl: String
    let notes: String
}

@MainActor
final class iOSUpdater: ObservableObject {
    static var localVersionCode: Int {
        Int(Bundle.main.infoDictionary?["CFBundleVersion"] as? String ?? "") ?? 500
    }
    static var localVersionName: String {
        Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "5.0.0"
    }

    @Published var status = "v\(iOSUpdater.localVersionName)"
    @Published var updateAvailable: iOSUpdateInfo?

    func check() {
        let ts = Int(Date().timeIntervalSince1970)
        guard let url = URL(string: "https://jawedmudassir11-bit.github.io/aurapilot/ios-version.json?t=\(ts)") else { return }
        status = "Checking…"
        var req = URLRequest(url: url)
        req.cachePolicy = .reloadIgnoringLocalAndRemoteCacheData
        req.setValue("no-cache", forHTTPHeaderField: "Cache-Control")
        Task {
            do {
                let (data, resp) = try await URLSession.shared.data(for: req)
                if let http = resp as? HTTPURLResponse, !(200...299).contains(http.statusCode) {
                    status = "Check failed (HTTP \(http.statusCode))"
                    return
                }
                let info = try JSONDecoder().decode(iOSUpdateInfo.self, from: data)
                if info.versionCode > Self.localVersionCode, info.ipaUrl.hasPrefix("https://") {
                    updateAvailable = info
                    status = "Update v\(info.versionName) ready"
                } else {
                    updateAvailable = nil
                    status = "Up to date (v\(Self.localVersionName))"
                }
            } catch {
                status = "Check failed: \(error.localizedDescription)"
            }
        }
    }

    func openUpdate() {
        guard let ipa = updateAvailable?.ipaUrl, let url = URL(string: ipa) else { return }
        UIApplication.shared.open(url)
    }
}
