import Foundation
import AVFoundation

@MainActor
final class iOSGeminiLiveClient: ObservableObject {
    @Published var isConnected = false
    @Published var status = "Idle — ready"
    @Published var transcript: [String] = [
        "LumenDesk iOS 4.5.0 ready! Add your AI Studio key to start live voice + strategy coaching (or pair with your Mac/Windows LumenDesk over Wi-Fi/Tailscale)."
    ]

    private var wsTask: URLSessionWebSocketTask?
    private let session = URLSession(configuration: .default)

    func connect(apiKey: String, liveModel: String, genreId: String) {
        disconnect()
        guard let enc = apiKey.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed),
              let url = URL(string: "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=\(enc)") else {
            status = "Invalid API key"
            return
        }
        let task = session.webSocketTask(with: url)
        wsTask = task
        task.resume()
        status = "Connecting…"

        let genreTip = iOSGenreBrains.all.first { $0.id == genreId }?.tip ?? ""
        let sysText = """
        You are LumenDesk Live 4.5 on iOS — a concise real-time voice coach, strategist, and Apple Vision companion.
        Honest rule: iOS blocks third-party touch injection into other apps, so guide the user clearly, read screenshots/OCR when shared, and never claim to tap inside third-party apps.
        \(genreTip)
        """
        let setup: [String: Any] = [
            "setup": [
                "model": liveModel,
                "generationConfig": [
                    "responseModalities": ["TEXT"]
                ],
                "systemInstruction": ["parts": [["text": sysText]]]
            ]
        ]
        sendJSON(setup)
        listen()
    }

    func sendText(_ text: String) {
        guard !text.trimmingCharacters(in: .whitespaces).isEmpty else { return }
        transcript.append("You: \(text)")
        sendJSON(["realtimeInput": ["text": text]])
    }

    func disconnect() {
        wsTask?.cancel(with: .goingAway, reason: nil)
        wsTask = nil
        isConnected = false
        status = "Disconnected"
    }

    private func sendJSON(_ obj: [String: Any]) {
        guard let data = try? JSONSerialization.data(withJSONObject: obj),
              let str = String(data: data, encoding: .utf8) else { return }
        wsTask?.send(.string(str)) { _ in }
    }

    private func listen() {
        wsTask?.receive { [weak self] res in
            guard let self = self else { return }
            Task { @MainActor in
                switch res {
                case .success(let msg):
                    let raw: String
                    switch msg {
                    case .string(let s): raw = s
                    case .data(let d): raw = String(data: d, encoding: .utf8) ?? ""
                    @unknown default: raw = ""
                    }
                    self.handle(raw)
                    self.listen()
                case .failure(let err):
                    self.isConnected = false
                    self.status = "Closed: \(err.localizedDescription)"
                }
            }
        }
    }

    private func handle(_ raw: String) {
        guard let data = raw.data(using: .utf8),
              let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return }
        if obj["setupComplete"] != nil {
            isConnected = true
            status = "LIVE · Ready"
            transcript.append("System: Connected to Gemini Live!")
            return
        }
        if let sc = obj["serverContent"] as? [String: Any],
           let mt = sc["modelTurn"] as? [String: Any],
           let parts = mt["parts"] as? [[String: Any]] {
            let chunk = parts.compactMap { $0["text"] as? String }.joined()
            if !chunk.isEmpty {
                transcript.append("LumenDesk: \(chunk)")
            }
        }
    }
}
