import Foundation
import AVFoundation

/// Single-engine AVAudioEngine 16 kHz Int16 PCM mic streamer & 24 kHz PCM playback engine for Gemini Live on iOS.
/// Sharing ONE AVAudioEngine activates Apple's hardware VoiceProcessing I/O AEC waveform subtraction!
final class LiveAudioEngine {
    private let engine = AVAudioEngine()
    private let player = AVAudioPlayerNode()
    private let playFormat = AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: 24000, channels: 1, interleaved: false)!
    private var playing = false
    private var aiSpeakingUntil: TimeInterval = 0
    private var userFloorUntil: TimeInterval = 0
    private var refRms: Float = 0
    private var loudStreak: Int = 0
    var echoGuardEnabled = true
    var allowVoiceInterrupt = true
    var isMuted = false
    var onMicPcm16k: ((Data) -> Void)?

    func start() {
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playAndRecord, mode: .voiceChat, options: [.defaultToSpeaker, .allowBluetooth])
        try? session.setActive(true)

        let input = engine.inputNode
        try? input.setVoiceProcessingEnabled(true) // Single-graph Apple hardware AEC subtracts player output from mic!

        if !playing {
            engine.attach(player)
            engine.connect(player, to: engine.mainMixerNode, format: playFormat)
            playing = true
        }

        let hwFmt = input.outputFormat(forBus: 0)
        guard let targetFmt = AVAudioFormat(commonFormat: .pcmFormatInt16, sampleRate: 16000, channels: 1, interleaved: true),
              let converter = AVAudioConverter(from: hwFmt, to: targetFmt) else { return }

        input.removeTap(onBus: 0)
        input.installTap(onBus: 0, bufferSize: 2048, format: hwFmt) { [weak self] buf, _ in
            guard let self = self, !self.isMuted else { return }
            let now = Date().timeIntervalSince1970
            if self.echoGuardEnabled && now < self.aiSpeakingUntil && now > self.userFloorUntil {
                if !self.allowVoiceInterrupt {
                    self.loudStreak = 0
                    return
                }
                var sq: Float = 0
                let frames = Int(buf.frameLength)
                if frames > 0, let ch = buf.floatChannelData?[0] {
                    for i in 0..<frames { sq += ch[i] * ch[i] }
                    let micRms = sqrt(sq / Float(frames))
                    let threshold = max(self.refRms * 0.30 * 1.65, 0.11)
                    if micRms >= threshold {
                        self.loudStreak += 1
                        if self.loudStreak >= 2 {
                            self.loudStreak = 0
                            self.userFloorUntil = now + 1.6
                            self.interrupt()
                        } else { return }
                    } else {
                        self.loudStreak = 0
                        return
                    }
                } else { return }
            }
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
        try? engine.start()
        player.play()
    }

    func playPcm24k(_ data: Data) {
        guard playing, data.count >= 2 else { return }
        let samples = data.count / 2
        guard let buf = AVAudioPCMBuffer(pcmFormat: playFormat, frameCapacity: AVAudioFrameCount(samples)),
              let ch = buf.floatChannelData?[0] else { return }
        buf.frameLength = AVAudioFrameCount(samples)
        var sq: Float = 0
        data.withUnsafeBytes { raw in
            let i16 = raw.bindMemory(to: Int16.self)
            for i in 0..<samples {
                let v = Float(i16[i]) / 32768.0
                ch[i] = v
                sq += v * v
            }
        }
        let outRms = sqrt(sq / Float(max(1, samples)))
        refRms = max(outRms, refRms * 0.78)
        let durSec = Double(samples) / 24000.0
        let now = Date().timeIntervalSince1970
        aiSpeakingUntil = max(aiSpeakingUntil, now) + durSec + 0.45
        player.scheduleBuffer(buf, completionHandler: nil)
    }

    func interrupt() {
        aiSpeakingUntil = 0
        refRms = 0
        loudStreak = 0
        player.stop()
        if playing { player.play() }
    }

    func forceInterruptAndGrantFloor() {
        userFloorUntil = Date().timeIntervalSince1970 + 1.6
        interrupt()
    }

    func stop() {
        engine.inputNode.removeTap(onBus: 0)
        player.stop()
        engine.stop()
        playing = false
    }
}
