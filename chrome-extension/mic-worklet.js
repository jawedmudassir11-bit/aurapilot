// LumenDesk AudioWorkletProcessor — Glitch-free off-main-thread 16 kHz Int16 mono PCM capture
// Replaces deprecated ScriptProcessorNode so chrome://extensions shows zero errors/warnings.

class PcmCaptureProcessor extends AudioWorkletProcessor {
  constructor() {
    super();
    this._targetRate = 16000;
    this._chunkSamples = 1600; // 100 ms chunks at 16 kHz
    this._buf = new Int16Array(this._chunkSamples);
    this._offset = 0;
    this._ratioAccum = 0;
    this._sampleSum = 0;
    this._sampleCount = 0;
    this._rmsSqSum = 0;
    this._rmsCount = 0;
  }

  process(inputs) {
    const input = inputs[0];
    if (!input || !input[0] || !input[0].length) return true;
    const ch = input[0];

    // Accumulate RMS across the full 1600-sample (100ms) chunk instead of only the last 128-sample quantum
    for (let i = 0; i < ch.length; i++) this._rmsSqSum += ch[i] * ch[i];
    this._rmsCount += ch.length;

    // Simple box-averaged resampling from AudioContext sampleRate -> 16 kHz
    const step = sampleRate / this._targetRate;
    for (let i = 0; i < ch.length; i++) {
      this._sampleSum += ch[i];
      this._sampleCount += 1;
      this._ratioAccum += 1;
      if (this._ratioAccum >= step) {
        this._ratioAccum -= step;
        const s = Math.max(-1, Math.min(1, this._sampleSum / Math.max(1, this._sampleCount)));
        this._sampleSum = 0;
        this._sampleCount = 0;
        this._buf[this._offset++] = s < 0 ? s * 0x8000 : s * 0x7fff;

        if (this._offset >= this._chunkSamples) {
          const out = this._buf.slice(0);
          const rms = Math.sqrt(this._rmsSqSum / Math.max(1, this._rmsCount));
          this._rmsSqSum = 0;
          this._rmsCount = 0;
          this.port.postMessage({ pcm16: out.buffer, rms }, [out.buffer]);
          this._offset = 0;
        }
      }
    }
    return true;
  }
}

registerProcessor("pcm-capture-processor", PcmCaptureProcessor);
