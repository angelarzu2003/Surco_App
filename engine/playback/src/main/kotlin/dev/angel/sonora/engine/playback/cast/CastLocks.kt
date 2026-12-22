package dev.angel.sonora.engine.playback.cast

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager

/** Mantiene despiertos el Wi-Fi y el procesador mientras se transmite: el teléfono es quien sirve la canción. */
internal class CastLocks(private val context: Context) {

    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    /** Mientras se transmite, el teléfono sigue sirviendo audio aunque la pantalla esté apagada. */
    @Suppress("DEPRECATION")
    fun hold() {
        // Los de antes primero: pedir otros sin soltarlos los dejaba tomados (y gastando batería).
        release()
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        wifiLock = wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "surco-cast")?.apply {
            setReferenceCounted(false)
            acquire()
        }
        val power = context.getSystemService(PowerManager::class.java)
        wakeLock = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "surco:cast")?.apply {
            setReferenceCounted(false)
            acquire(MAX_WAKE_MS)
        }
    }

    fun release() {
        wifiLock?.takeIf { it.isHeld }?.release()
        wifiLock = null
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private companion object {
        /** Tope por si algo falla y nadie suelta el bloqueo: 6 horas. */
        const val MAX_WAKE_MS = 6L * 60 * 60 * 1000
    }
}
