package dev.angel.sonora.engine.playback.effects

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.engine.playback.route.AudioOutputs

/**
 * Salida bit-perfect por USB (Android 14+, plan: "Salida bit-perfect por USB"): pide al sistema un mezclador
 * que entregue el audio al DAC sin mezclar, remuestrear ni aplicar volumen o efectos, a la frecuencia de la
 * canción. Si el DAC no ofrece esa frecuencia o se desconecta, vuelve a la salida normal.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal class BitPerfectController(context: Context, private val player: Player, private val onActiveChanged: (Boolean) -> Unit) :
    Player.Listener {

    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var enabled = false
    private var sampleRateHz: Int? = null
    private var appliedTo: AudioDeviceInfo? = null

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = reconfigure()

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = reconfigure()
    }

    fun start() {
        player.addListener(this)
        audioManager.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
    }

    fun release() {
        player.removeListener(this)
        audioManager.unregisterAudioDeviceCallback(deviceCallback)
        clear()
    }

    fun setEnabled(value: Boolean) {
        enabled = value
        reconfigure()
    }

    override fun onTracksChanged(tracks: Tracks) {
        sampleRateHz = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
            ?.let { group -> (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let { group.getTrackFormat(it).sampleRate } }
            ?.takeIf { it > 0 }
        reconfigure()
    }

    private fun reconfigure() {
        val usb = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            AudioOutputs.classify(it.type) == AudioOutput.USB
        }
        val rate = sampleRateHz
        if (!enabled || usb == null || rate == null) {
            clear()
            return
        }
        val choice = audioManager.getSupportedMixerAttributes(usb)
            .filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT && it.format.sampleRate == rate }
            .maxByOrNull { it.format.encoding }
        if (choice == null) {
            clear()
            return
        }
        val applied = runCatching { audioManager.setPreferredMixerAttributes(MEDIA, usb, choice) }
            .onFailure { Faults.note(ErrorCode.PLAY_BIT_PERFECT, it) }
            .getOrDefault(false)
        if (applied) {
            appliedTo = usb
            onActiveChanged(true)
        } else {
            clear()
        }
    }

    private fun clear() {
        appliedTo?.let { device -> runCatching { audioManager.clearPreferredMixerAttributes(MEDIA, device) } }
        appliedTo = null
        onActiveChanged(false)
    }

    private companion object {
        /** Deben coincidir con los atributos de audio del reproductor (música, uso multimedia). */
        val MEDIA: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
    }
}
