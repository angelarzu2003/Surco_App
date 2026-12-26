package dev.angel.sonora.feature.report

import android.app.ActivityManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.BluetoothCodec
import dev.angel.sonora.core.domain.playback.AudioInsights
import dev.angel.sonora.core.domain.playback.PlayedInsight
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lo técnico del reporte que dice cómo está la app por dentro (pedido del dueño, 20/12: "que agarren información que
 * sirva más"): cómo suena (decodificador, formato que sale, efectos, cortes), los ajustes que cambian el sonido, las
 * últimas canciones con lo mismo, y lo del teléfono que pausa o corta la música (ahorro de batería, memoria, red).
 * Nunca cuentas, claves ni direcciones de servicios.
 */
internal object ReportTechnical {

    /** Cómo suena ahora y por dónde sale. */
    fun audio(context: Context, insights: AudioInsights, route: AudioRoute): JSONObject {
        val manager = context.getSystemService(AudioManager::class.java)
        val volume = manager?.let { audio ->
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            audio.getStreamVolume(AudioManager.STREAM_MUSIC) * PERCENT / max
        }
        return JSONObject()
            .put("decodificador", insights.decoder)
            .put("entra", insights.input)
            .put("sale", insights.output)
            .put("efectosSonando", insights.effectsActive)
            .put("normalizacionDb", insights.normalizationDb?.let(::round))
            .put("cortes", insights.underruns)
            .put("erroresAudio", insights.audioErrors)
            .put("ultimoErrorAudio", insights.lastAudioError)
            .put("salidaPor", route.output.name)
            // El códec Bluetooth en uso, sin el nombre de los audífonos (puede llevar el de la persona).
            .put("codecBluetooth", route.headphones?.let { it.inUse?.let(::codec) ?: "desconocido" })
            .put("codecsQuePuede", route.headphones?.capabilities?.takeIf { it.isNotEmpty() }?.joinToString { it.kind.displayName })
            .put("audifonosVinculados", route.link.takeIf { route.headphones != null }?.name)
            .put("mezclaHz", route.mixerRateHz)
            .put("bitPerfect", route.bitPerfect)
            .put("volumenPorciento", volume)
            .put("muestreoTelefonoHz", manager?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE))
            .put("framesPorBufer", manager?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER))
    }

    /** Los ajustes que cambian cómo suena. */
    fun audioSettings(settings: AppSettings, speed: Float): JSONObject {
        val audio = settings.audio
        return JSONObject()
            .put("normalizar", audio.normalizeVolume)
            .put("ecualizador", audio.equalizerEnabled)
            .put("presetEcualizador", audio.preset.name)
            .put("preampDb", round(audio.preampDb))
            .put("ahorroBateriaOffload", audio.batteryOffload)
            .put("offloadActivo", audio.offloadActive)
            .put("bitPerfectUsb", audio.bitPerfectUsb)
            .put("calidadBluetooth", audio.bluetoothQuality.name)
            .put("fundidoSeg", settings.crossfadeSeconds)
            .put("automix", settings.automix)
            .put("saltarSilencios", settings.skipSilence)
            .put("velocidad", round(speed))
            .put("calidadDescarga", settings.streaming.downloadQuality.name)
            .put("descargasCifradas", settings.streaming.encryptDownloads)
            .put("cacheMb", settings.streaming.cacheSizeMb)
    }

    /** Las últimas canciones (la primera es la actual), con cómo sonó cada una. Títulos solo si se eligió incluirlos. */
    fun recentSongs(songs: List<PlayedInsight>, withNames: Boolean, nowMs: Long): JSONArray = JSONArray(
        songs.map { song ->
            JSONObject().apply {
                if (withNames) put("titulo", song.title).put("artista", song.artist)
                put("fuente", song.source)
                put("haceSeg", (nowMs - song.startedAtMs) / MS_PER_S)
                put("decodificador", song.decoder)
                put("entra", song.input)
                put("sale", song.output)
                put("normalizacionDb", song.normalizationDb?.let(::round))
                put("cortes", song.underruns)
                put("error", song.error)
            }
        },
    )

    /** Lo del teléfono que puede pausar, cortar o cerrar la música. */
    fun phone(context: Context): JSONObject {
        val power = context.getSystemService(PowerManager::class.java)
        val activity = context.getSystemService(ActivityManager::class.java)
        val memory = ActivityManager.MemoryInfo().also { activity?.getMemoryInfo(it) }
        val runtime = Runtime.getRuntime()
        val json = JSONObject()
            .put("ahorroBateria", power?.isPowerSaveMode)
            .put("sinRestriccionDeBateria", power?.isIgnoringBatteryOptimizations(context.packageName))
            .put("memoriaLibreMb", memory.availMem / MB)
            .put("memoriaTotalMb", memory.totalMem / MB)
            .put("memoriaBaja", memory.lowMemory)
            .put("appUsaMb", (runtime.totalMemory() - runtime.freeMemory()) / MB)
            .put("appMaxMb", runtime.maxMemory() / MB)
            .put("espacioLibreMb", context.filesDir.usableSpace / MB)
            .put("red", network(context))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            json.put("segundoPlanRestringido", activity?.isBackgroundRestricted)
            json.put("grupoEnEspera", context.getSystemService(UsageStatsManager::class.java)?.appStandbyBucket?.let(::bucket))
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) json.put("temperatura", power?.currentThermalStatus)
        return json
    }

    private fun network(context: Context): String {
        val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return "desconocida"
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return "sin red"
        val kind = when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "datos"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "cable"
            else -> "otra"
        }
        val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return "$kind${if (metered) " (medida)" else ""} · ${caps.linkDownstreamBandwidthKbps / KBPS} Mbps"
    }

    /** 10 activa, 20 usada hace poco, 30 frecuente, 40 rara, 45 restringida: de 40 en adelante Android la frena. */
    private fun bucket(value: Int): String = when (value) {
        UsageStatsManager.STANDBY_BUCKET_ACTIVE -> "activa"
        UsageStatsManager.STANDBY_BUCKET_WORKING_SET -> "usada hace poco"
        UsageStatsManager.STANDBY_BUCKET_FREQUENT -> "frecuente"
        UsageStatsManager.STANDBY_BUCKET_RARE -> "rara"
        RESTRICTED_BUCKET -> "restringida"
        else -> "grupo $value"
    }

    private fun codec(codec: BluetoothCodec): String = listOfNotNull(
        codec.kind.displayName,
        codec.sampleRateHz?.let { "$it Hz" },
        codec.bitsPerSample?.let { "$it bits" },
        codec.fixedKbps?.let { "$it kbps" },
    ).joinToString(" · ")

    private fun round(value: Float): Double = String.format(Locale.ROOT, "%.1f", value).toDouble()

    private const val PERCENT = 100
    private const val MS_PER_S = 1_000
    private const val MB = 1_048_576L
    private const val KBPS = 1_000
    private const val RESTRICTED_BUCKET = 45
}
