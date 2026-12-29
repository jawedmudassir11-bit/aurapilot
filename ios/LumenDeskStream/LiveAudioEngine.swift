import Foundation
import AVFoundation

/// Real AVAudioEngine 16 kHz Int16 PCM microphone streamer & 24 kHz PCM playback engine for Gemini Live on iOS.
final class LiveAudioEngine {
    private let captureEngine = AVAudioEngine()
    private let playEngine = AVAudioEngine()
    private let player = AVAudioPlayerNode()
    private let playFormat = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: 24000, channels: 1, interleaved: false)!
    private var playing = false
    private var aiSpeakingUntil: TimeInterval = 0
    var echoGuardEnabled = true
    var isMuted = false
    var onMicPcm16k: ((Data) -> Void)?

    func start() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playAndRecord, mode: .voiceChat, options: [.defaultToSpeaker, .allowBluetooth])
        try? session.setActive(true)

        if !playing {
            playEngine.attach(player)
            playEngine.connect(player, to: playEngine.mainMixerNode, format: playFormat)
            try? playEngine.start()
            player.play()
            playing = true
        }

        let input = captureEngine.inputNode
        try? input.setVoiceProcessingEnabled(true) // Apple hardware acoustic echo cancellation!
        let hwFmt = input.outputFormat(forBus: 0)
        guard let targetFmt = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: 16000, channels: 1, interleaved: true),
              let converter = AVAudioConverter(from: hwFmt, to: targetFmt) else { return }

        input.removeTap(onBus: 0)
        input.installTap(onBus: 0, bufferSize: 2048, format: hwFmt) { [weak self] buf, _ in
            guard let self = self, !self.isMuted else { return }
            if self.echoGuardEnabled && Date().timeIntervalSince1970 < self.aiSpeakingUntil { return }
            let cap = AVAudioFrameCount(Double(buf.frameLength) * (16000.0 / hwFmt.sampleRate) + 16)
            guard let outBuf = AVAudioPCMBuffer(pcmFormat: targetFmt, frameCapacity: cap) else { return }
            var err: NSError?
            var used = false
            converter.convert(to: outBuf, error: &err) { _, status in
                if used { status.pointee = .noDataNow; return nil }
                used = true; status.pointee = .haveData; return buf
            }
            if err == nil, let ptr = outBuf.int16ChannelData?[0] {
                let data = Data(bytes: ptr, count: Int(outBuf.frameLength) * 2)
                self.onMicPcm16k?(data)
            }
        }
        try? captureEngine.start()
    }

    func playPcm24k(_ data: Data) {
        guard playing, data.count >= 2 else { return }
        let samples = data.count / 2
        guard let buf = AVAudioPCMBuffer(pcmFormat: playFormat, frameCapacity: AVAudioFrameCount(samples)),
              let ch = buf.floatChannelData?[0] else { return }
        buf.frameLength = AVAudioFrameCount(samples)
        data.withUnsafeBytes { raw in
            let i16 = raw.bindMemory(to: Int16.self)
            for i in 0..<samples {
                ch[i] = Float(i16[i]) / 32768.0
            }
        }
        let durSec = Double(samples) / 24000.0
        let now = Date().timeIntervalSince1970
        aiSpeakingUntil = max(aiSpeakingUntil, now) + durSec + 0.55
        player.scheduleBuffer(buf, completionHandler: nil)
    }

    func interrupt() {
        aiSpeakingUntil = 0
        player.stop()
        if playing { player.play() }
    }

    func stop() {
        captureEngine.inputNode.removeTap(onBus: 0)
        captureEngine.stop()
        player.stop()
        playEngine.stop()
        playing = false
    }
}
