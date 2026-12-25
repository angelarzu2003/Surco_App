package dev.angel.sonora.engine.playback.silence

import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

/** La salida de audio de siempre; recuerda cómo es el audio que le llega, para poder reconocer el silencio. */
@OptIn(UnstableApi::class)
internal class PcmSink(sink: AudioSink) : ForwardingAudioSink(sink) {
    /** null si el audio va comprimido (ahorro de batería) o todavía no hay. */
    var pcm: PcmShape? = null
        private set

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        pcm = PcmShape.of(audioSinkConfig.format)
        super.configure(audioSinkConfig)
    }
}

/** El audio decodificado: [delayFrames] son los cuadros vacíos que el formato agrega al principio y la salida descuenta. */
@OptIn(UnstableApi::class)
internal class PcmShape private constructor(val encoding: Int, val sampleRate: Int, val frameBytes: Int, val delayFrames: Int) {
    companion object {
        fun of(format: Format): PcmShape? {
            val known = format.channelCount > 0 && format.sampleRate > 0
            // Con el ahorro de batería llega comprimido, aunque diga de cuántos bits es: ahí no hay silencio que reconocer.
            val decoded = format.sampleMimeType == MimeTypes.AUDIO_RAW && Util.isEncodingLinearPcm(format.pcmEncoding)
            if (!known || !decoded) return null
            val frameBytes = Util.getPcmFrameSize(format.pcmEncoding, format.channelCount)
            return PcmShape(format.pcmEncoding, format.sampleRate, frameBytes, format.encoderDelay)
        }
    }
}
