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
    private let audioQueue = DispatchQueue(label: "com.aurapilot.sysaudio", qos: .userInteractive)
    private var pendingAgentTranscripts: [String] = []
    private let transcriptLock = NSLock()
    private var lastProcessedText = ""
    private var lastCommandTime = Date.distantPast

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
        DispatchQueue.main.async {
            NSSound(named: NSSound.Name(name))?.play()
        }
    }

    func speak(_ text: String, rate: Float = 0.50) {
        guard !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        DispatchQueue.main.async {
            if self.synthesizer.isSpeaking {
                self.synthesizer.stopSpeaking(at: .immediate)
            }
            let utter = AVSpeechUtterance(string: text)
            utter.rate = max(0.32, min(0.68, rate))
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
            "lastTranscript": lastTranscript,
            "lastCommandExecuted": lastCommandExecuted,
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
        lastProcessedText = ""

        let engine = AVAudioEngine()
        let req = SFSpeechAudioBufferRecognitionRequest()
        req.shouldReportPartialResults = true

        let inputNode = engine.inputNode
        let format = inputNode.outputFormat(forBus: 0)
        inputNode.installTap(onBus: 0, bufferSize: 1024, format: format) { [weak self] buffer, _ in
            req.append(buffer)
            if let ch = buffer.floatChannelData?[0] {
                let frameLen = Int(buffer.frameLength)
                var sum: Float = 0
                for i in 0..<frameLen { sum += ch[i] * ch[i] }
                let rms = frameLen > 0 ? sqrt(sum / Float(frameLen)) : 0
                let scaled = min(1.0, rms * 10.0)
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
                DispatchQueue.main.async {
                    self.lastTranscript = text
                }
                if result.isFinal {
                    self.processSpokenPhrase(text)
                    DispatchQueue.main.async {
                        if self.isListening {
                            self.restartRecognitionLoop()
                        }
                    }
                } else {
                    self.maybeProcessPartialCommand(text)
                }
            }
            if error != nil && self.isListening {
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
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

    private func maybeProcessPartialCommand(_ text: String) {
        let lower = text.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        // Always execute emergency stop immediately on partial match
        if (lower.hasSuffix("emergency stop") || lower.hasSuffix("aura stop") || lower.hasSuffix("freeze"))
            && Date().timeIntervalSince(lastCommandTime) > 1.5 {
            processSpokenPhrase(text)
        }
    }

    private func processSpokenPhrase(_ raw: String) {
        var phrase = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !phrase.isEmpty, phrase.lowercased() != lastProcessedText.lowercased() else { return }
        lastProcessedText = phrase
        lastCommandTime = Date()

        let lower = phrase.lowercased()
        let wake = AuraConfig.shared.wakePhrase.lowercased().trimmingCharacters(in: .whitespaces)
        if AuraConfig.shared.useWakePhrase && !wake.isEmpty {
            guard lower.contains(wake) else { return }
            if let range = lower.range(of: wake) {
                phrase = String(phrase[range.upperBound...]).trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(.punctuationCharacters))
            }
        }
        let cmd = phrase.lowercased()
        guard !cmd.isEmpty else { return }

        DispatchQueue.main.async {
            self.voiceHistory.insert(phrase, at: 0)
            if self.voiceHistory.count > 25 { self.voiceHistory.removeLast() }
        }

        // Built-in instant safety & control voice commands
        if cmd.contains("emergency stop") || cmd == "stop" || cmd == "freeze" {
            AppState.shared.setPaused(true, reason: "Stopped by voice command")
            GameEngine.shared.releaseAllKeys()
            recordCommand("Paused AuraPilot")
            if AuraConfig.shared.autoSpeakResponses { speak("Paused.") }
            return
        }
        if cmd == "resume" || cmd == "start again" {
            AppState.shared.setPaused(false)
            recordCommand("Resumed AuraPilot")
            if AuraConfig.shared.autoSpeakResponses { speak("Resumed.") }
            return
        }
        if cmd.hasPrefix("open ") {
            let appName = String(phrase.dropFirst(5)).trimmingCharacters(in: .whitespacesAndNewlines)
            if !appName.isEmpty {
                try? InputController.shared.openApp(appName)
                recordCommand("Opened \(appName)")
                if AuraConfig.shared.autoSpeakResponses { speak("Opening \(appName)") }
                return
            }
        }
        if cmd.hasPrefix("type ") {
            let txt = String(phrase.dropFirst(5))
            if !txt.isEmpty {
                DispatchQueue.global(qos: .userInitiated).async {
                    try? InputController.shared.typeText(txt, delayMs: 14)
                }
                recordCommand("Typed: \(txt)")
                return
            }
        }
        if cmd == "click" || cmd == "left click" {
            try? InputController.shared.click(at: nil, button: "left", clicks: 1)
            recordCommand("Clicked")
            return
        }
        if cmd == "double click" {
            try? InputController.shared.click(at: nil, button: "left", clicks: 2)
            recordCommand("Double-clicked")
            return
        }
        if cmd.contains("scroll down") {
            try? InputController.shared.scroll(dx: 0, dy: -240)
            recordCommand("Scrolled down")
            return
        }
        if cmd.contains("scroll up") {
            try? InputController.shared.scroll(dx: 0, dy: 240)
            recordCommand("Scrolled up")
            return
        }

        // Custom voice rules
        for rule in AuraConfig.shared.voiceCommands {
            if !rule.phrase.isEmpty && cmd.contains(rule.phrase.lowercased()) {
                switch rule.action {
                case "open_app":
                    try? InputController.shared.openApp(rule.argument)
                    recordCommand("Opened \(rule.argument)")
                case "type_text":
                    DispatchQueue.global(qos: .userInitiated).async {
                        try? InputController.shared.typeText(rule.argument)
                    }
                    recordCommand("Typed macro text")
                case "game_on":
                    AuraConfig.shared.applyUpdates(["gameMode": true])
                    recordCommand("Game Mode ON")
                case "game_off":
                    AuraConfig.shared.applyUpdates(["gameMode": false])
                    recordCommand("Game Mode OFF")
                case "glow_on":
                    AppState.shared.setManualGlow(true)
                    recordCommand("Aura ON")
                case "glow_off":
                    AppState.shared.setManualGlow(false)
                    recordCommand("Aura OFF")
                default:
                    break
                }
                if AuraConfig.shared.autoSpeakResponses { speak("Done") }
                return
            }
        }

        // Queue natural language instructions for connected AI agent
        transcriptLock.lock()
        pendingAgentTranscripts.append(phrase)
        if pendingAgentTranscripts.count > 20 { pendingAgentTranscripts.removeFirst() }
        transcriptLock.unlock()
        recordCommand("Queued for AI: \"\(phrase)\"")
    }

    private func recordCommand(_ text: String) {
        DispatchQueue.main.async { self.lastCommandExecuted = text }
    }

    // MARK: System Audio Capture Metering via ScreenCaptureKit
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
            cfg.width = 64
            cfg.height = 36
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
            sampleBuffer,
            bufferListSizeNeededOut: nil,
            bufferListOut: &abl,
            bufferListSize: MemoryLayout<AudioBufferList>.size,
            blockBufferAllocator: nil,
            blockBufferMemoryAllocator: nil,
            flags: 0,
            blockBufferOut: &blockBuffer
        )
        guard status == noErr, let dataPtr = abl.mBuffers.mData else { return }
        let sampleCount = Int(abl.mBuffers.mDataByteSize) / MemoryLayout<Float>.size
        guard sampleCount > 0 else { return }
        let floats = dataPtr.assumingMemoryBound(to: Float.self)
        var sum: Float = 0
        for i in 0..<sampleCount { sum += floats[i] * floats[i] }
        let rms = sqrt(sum / Float(sampleCount))
        let scaled = min(1.0, rms * 6.5)
        DispatchQueue.main.async {
            self.systemAudioLevel = scaled
            if AuraConfig.shared.audioReactive && AppState.shared.isGlowVisible {
                GlowOverlayManager.shared.applyAudioPulse(level: Double(scaled))
            }
        }
    }
}
