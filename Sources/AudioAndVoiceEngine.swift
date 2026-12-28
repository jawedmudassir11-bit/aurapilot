import Foundation
import AVFoundation
import CoreAudio
import Speech
import ScreenCaptureKit
import CoreMedia
import AppKit
import Combine

enum AuraSoundEvent {
    case start
    case action
    case pause
    case voiceReady
}

final class AudioAndVoiceEngine: NSObject, ObservableObject, SCStreamOutput, SCStreamDelegate {
    static let shared = AudioAndVoiceEngine()

    @Published var isListening = false
    @Published var lastTranscript: String = ""
    @Published var lastCommandExecuted: String = ""
    @Published var lastLatencyMs: Double = 0.0
    @Published var voiceHistory: [String] = []
    @Published var micLevel: Float = 0.0
    @Published var systemAudioLevel: Float = 0.0
    @Published var isMonitoringSystemAudio = false
    @Published var micAuthorized = false
    @Published var speechAuthorized = false
    @Published var lastError: String = ""

    private var audioEngine: AVAudioEngine?
    private var speechRecognizer = SFSpeechRecognizer(locale: Locale(identifier: "en-US"))
    private var recognitionRequest: SFSpeechAudioBufferRecognitionRequest?
    private var recognitionTask: SFSpeechRecognitionTask?
    private let synthesizer = AVSpeechSynthesizer()
    private var systemStream: SCStream?
    private let audioQueue = DispatchQueue(label: "com.lumendesk.sysaudio", qos: .userInteractive)
    private var pendingAgentTranscripts: [String] = []
    private let transcriptLock = NSLock()
    private var lastFiredKey = ""
    private var lastFiredAt = Date.distantPast
    private var lastDictatedLength = 0

    override private init() {
        super.init()
        refreshPermissions()
    }

    func refreshPermissions() {
        let mic = AVCaptureDevice.authorizationStatus(for: .audio) == .authorized
        let speech = SFSpeechRecognizer.authorizationStatus() == .authorized
        DispatchQueue.main.async {
            self.micAuthorized = mic
            self.speechAuthorized = speech
        }
    }

    func requestVoicePermissions() {
        AVCaptureDevice.requestAccess(for: .audio) { _ in
            SFSpeechRecognizer.requestAuthorization { _ in
                self.refreshPermissions()
            }
        }
    }

    func playSound(_ event: AuraSoundEvent) {
        guard AuraConfig.shared.soundFX else { return }
        let name: String
        switch event {
        case .start: name = "Glass"
        case .action: name = "Pop"
        case .pause: name = "Basso"
        case .voiceReady: name = "Tink"
        }
        DispatchQueue.main.async { NSSound(named: NSSound.Name(name))?.play() }
    }

    func speak(_ text: String, rate: Float = 0.54) {
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        DispatchQueue.main.async {
            if self.synthesizer.isSpeaking { self.synthesizer.stopSpeaking(at: .immediate) }
            let utter = AVSpeechUtterance(string: text)
            utter.rate = max(0.35, min(0.68, rate))
            utter.voice = AVSpeechSynthesisVoice(language: "en-US")
            self.synthesizer.speak(utter)
        }
    }

    func popLatestVoiceQueue() -> [String] {
        transcriptLock.lock(); defer { transcriptLock.unlock() }
        let items = pendingAgentTranscripts
        pendingAgentTranscripts.removeAll()
        return items
    }

    func peekLatestVoice() -> [String: Any] {
        transcriptLock.lock()
        let queue = pendingAgentTranscripts
        transcriptLock.unlock()
        return [
            "ok": true,
            "isListening": isListening,
            "voiceMode": AuraConfig.shared.voiceMode,
            "lastTranscript": lastTranscript,
            "lastCommandExecuted": lastCommandExecuted,
            "lastLatencyMs": lastLatencyMs,
            "pendingCommands": queue,
            "micLevel": micLevel,
            "systemAudioLevel": systemAudioLevel,
            "micAuthorized": micAuthorized,
            "speechAuthorized": speechAuthorized
        ]
    }

    func startListening() {
        if isListening { return }
        refreshPermissions()
        guard AVCaptureDevice.authorizationStatus(for: .audio) == .authorized else {
            lastError = "Microphone permission required."
            requestVoicePermissions()
            return
        }
        guard SFSpeechRecognizer.authorizationStatus() == .authorized else {
            lastError = "Speech Recognition permission required."
            requestVoicePermissions()
            return
        }

        stopListening()
        lastError = ""
        lastFiredKey = ""
        lastDictatedLength = 0

        let engine = AVAudioEngine()
        let req = SFSpeechAudioBufferRecognitionRequest()
        req.shouldReportPartialResults = true
        if #available(macOS 13.0, *) {
            req.addsPunctuation = false
        }

        let inputNode = engine.inputNode
        let format = inputNode.outputFormat(forBus: 0)
        inputNode.installTap(onBus: 0, bufferSize: 512, format: format) { [weak self] buffer, _ in
            req.append(buffer)
            if let ch = buffer.floatChannelData?[0] {
                let frameLen = Int(buffer.frameLength)
                var sum: Float = 0
                var i = 0
                while i < frameLen { sum += ch[i] * ch[i]; i += 4 } // 4× decimated RMS for near-zero CPU
                let count = max(1, frameLen / 4)
                let scaled = min(1.0, sqrt(sum / Float(count)) * 10.0)
                DispatchQueue.main.async { self?.micLevel = scaled }
            }
        }

        engine.prepare()
        do {
            try engine.start()
        } catch {
            lastError = "Audio engine failed: \(error.localizedDescription)"
            return
        }

        self.audioEngine = engine
        self.recognitionRequest = req
        DispatchQueue.main.async {
            self.isListening = true
            self.playSound(.voiceReady)
        }

        recognitionTask = speechRecognizer?.recognitionTask(with: req) { [weak self] result, error in
            guard let self = self else { return }
            if let result = result {
                let text = result.bestTranscription.formattedString
                DispatchQueue.main.async { self.lastTranscript = text }

                if AuraConfig.shared.voiceMode == "dictation" {
                    self.handleLiveDictation(text)
                } else {
                    self.handleInstantPartialOrFinal(text, isFinal: result.isFinal)
                }

                if result.isFinal && self.isListening {
                    DispatchQueue.main.async {
                        self.lastDictatedLength = 0
                        self.restartRecognitionLoop()
                    }
                }
            }
            if error != nil && self.isListening {
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) {
                    if self.isListening { self.restartRecognitionLoop() }
                }
            }
        }
    }

    private func restartRecognitionLoop() {
        guard isListening else { return }
        recognitionTask?.cancel()
        recognitionRequest?.endAudio()
        audioEngine?.inputNode.removeTap(onBus: 0)
        audioEngine?.stop()
        audioEngine = nil
        isListening = false
        startListening()
    }

    func stopListening() {
        recognitionTask?.cancel()
        recognitionTask = nil
        recognitionRequest?.endAudio()
        recognitionRequest = nil
        if let engine = audioEngine {
            engine.inputNode.removeTap(onBus: 0)
            engine.stop()
            audioEngine = nil
        }
        DispatchQueue.main.async {
            self.isListening = false
            self.micLevel = 0.0
        }
    }

    private func handleLiveDictation(_ text: String) {
        let lower = text.lowercased()
        if lower.hasSuffix("emergency stop") || lower.hasSuffix("stop listening") {
            stopListening()
            recordCommand("Dictation stopped", latencyMs: 0.5)
            return
        }
        if text.count > lastDictatedLength {
            let startIdx = text.index(text.startIndex, offsetBy: lastDictatedLength)
            let delta = String(text[startIdx...])
            lastDictatedLength = text.count
            DispatchQueue.global(qos: .userInteractive).async {
                try? InputController.shared.typeText(delta, delayMs: 2, humanize: false)
            }
        }
    }

    private func handleInstantPartialOrFinal(_ raw: String, isFinal: Bool) {
        var phrase = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !phrase.isEmpty else { return }

        let lower = phrase.lowercased()
        let wake = AuraConfig.shared.wakePhrase.lowercased().trimmingCharacters(in: .whitespaces)
        if AuraConfig.shared.useWakePhrase && !wake.isEmpty {
            guard lower.contains(wake) else { return }
            if let r = lower.range(of: wake) {
                phrase = String(phrase[r.upperBound...]).trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(.punctuationCharacters))
            }
        }
        guard !phrase.isEmpty else { return }

        // Check tail (last 1–4 words) so continuous speech triggers reflexes instantly without waiting for silence!
        let words = phrase.split(separator: " ").map(String.init)
        var candidates: [String] = [phrase]
        if words.count > 2 { candidates.append(words.suffix(3).joined(separator: " ")) }
        if words.count > 1 { candidates.append(words.suffix(2).joined(separator: " ")) }
        if let lastWord = words.last, !isFinal { candidates.append(lastWord) }

        for cand in candidates {
            let key = cand.lowercased()
            if key == lastFiredKey && Date().timeIntervalSince(lastFiredAt) < 1.8 { continue }
            let res = ReflexEngine.shared.execute(cand)
            if res.executed {
                lastFiredKey = key
                lastFiredAt = Date()
                recordCommand("\(res.detail) (\(String(format: "%.1f", res.latencyMs))ms)", latencyMs: res.latencyMs)
                if AuraConfig.shared.autoSpeakResponses {
                    speak(res.action.replacingOccurrences(of: "_", with: " "), rate: 0.56)
                }
                DispatchQueue.main.async {
                    self.voiceHistory.insert("\(cand) → \(res.detail)", at: 0)
                    if self.voiceHistory.count > 30 { self.voiceHistory.removeLast() }
                }
                // Restart recognition buffer right after executing so next command triggers cleanly with zero lag
                if !isFinal {
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) {
                        if self.isListening { self.restartRecognitionLoop() }
                    }
                }
                return
            }
        }

        if isFinal && AuraConfig.shared.voiceMode == "hybrid" {
            transcriptLock.lock()
            pendingAgentTranscripts.append(phrase)
            if pendingAgentTranscripts.count > 20 { pendingAgentTranscripts.removeFirst() }
            transcriptLock.unlock()
            recordCommand("Queued for AI: \"\(phrase)\"", latencyMs: 0)
        }
    }

    private func recordCommand(_ text: String, latencyMs: Double) {
        DispatchQueue.main.async {
            self.lastCommandExecuted = text
            self.lastLatencyMs = latencyMs
        }
    }

    // MARK: System Audio Metering via ScreenCaptureKit
    func startSystemAudioMonitor() {
        guard !isMonitoringSystemAudio else { return }
        guard Permissions.status().screenRecording else {
            lastError = "Screen & System Audio Recording permission required."
            return
        }
        SCShareableContent.getExcludingDesktopWindows(false, onScreenWindowsOnly: true) { [weak self] content, err in
            guard let self = self, err == nil, let display = content?.displays.first else { return }
            let filter = SCContentFilter(display: display, excludingWindows: [])
            let cfg = SCStreamConfiguration()
            cfg.width = 64; cfg.height = 36
            cfg.minimumFrameInterval = CMTime(value: 1, timescale: 2)
            cfg.capturesAudio = true
            cfg.excludesCurrentProcessAudio = true

            let stream = SCStream(filter: filter, configuration: cfg, delegate: self)
            do {
                try stream.addStreamOutput(self, type: .audio, sampleHandlerQueue: self.audioQueue)
                stream.startCapture { startErr in
                    DispatchQueue.main.async {
                        if let startErr = startErr {
                            self.lastError = "System audio error: \(startErr.localizedDescription)"
                            self.isMonitoringSystemAudio = false
                        } else {
                            self.systemStream = stream
                            self.isMonitoringSystemAudio = true
                        }
                    }
                }
            } catch {
                DispatchQueue.main.async { self.lastError = error.localizedDescription }
            }
        }
    }

    func stopSystemAudioMonitor() {
        let s = systemStream
        systemStream = nil
        s?.stopCapture { _ in }
        DispatchQueue.main.async {
            self.isMonitoringSystemAudio = false
            self.systemAudioLevel = 0.0
        }
    }

    func stream(_ stream: SCStream, didOutputSampleBuffer sampleBuffer: CMSampleBuffer, of type: SCStreamOutputType) {
        guard type == .audio else { return }
        var blockBuffer: CMBlockBuffer?
        var abl = AudioBufferList()
        let status = CMSampleBufferGetAudioBufferListWithRetainedBlockBuffer(
            sampleBuffer, bufferListSizeNeededOut: nil, bufferListOut: &abl,
            bufferListSize: MemoryLayout<AudioBufferList>.size,
            blockBufferAllocator: nil, blockBufferMemoryAllocator: nil, flags: 0, blockBufferOut: &blockBuffer
        )
        guard status == noErr, let dataPtr = abl.mBuffers.mData else { return }
        let sampleCount = Int(abl.mBuffers.mDataByteSize) / MemoryLayout<Float>.size
        guard sampleCount > 0 else { return }
        let floats = dataPtr.assumingMemoryBound(to: Float.self)
        var sum: Float = 0
        var i = 0
        while i < sampleCount { sum += floats[i] * floats[i]; i += 8 }
        let scaled = min(1.0, sqrt(sum / Float(max(1, sampleCount / 8))) * 6.5)
        DispatchQueue.main.async {
            self.systemAudioLevel = scaled
            if AuraConfig.shared.audioReactive && AppState.shared.isGlowVisible {
                GlowOverlayManager.shared.applyAudioPulse(level: Double(scaled))
            }
        }
    }
}
