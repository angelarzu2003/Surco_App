package dev.angel.sonora.core.data.settings

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.Serializer
import com.google.crypto.tink.Aead
import dev.angel.sonora.core.security.openWithKeystore
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Forma guardada de los ajustes. Campos con valor por defecto para que agregar uno nuevo no rompa nada. */
@Serializable
data class StoredSettings(
    val version: Int = CURRENT_VERSION,
    val themeMode: String = "DARK",
    val performanceMode: String = "AUTO",
    // Ya no se usa: de la frecuencia de la pantalla se encarga Rendimiento ([performanceMode]).
    val refreshRateHz: Int = 120,
    val dynamicColor: Boolean = false,
    val pastelPalette: String = "",
    val customColor: Int? = null,
    val crossfadeSeconds: Int = 0,
    val automix: Boolean = false,
    val skipSilence: Boolean = false,
    val visualizer: Boolean = false,
    // Ya no se usa (se quitó el modo técnico en la 2.0.26); se queda para leer los ajustes guardados de antes.
    val technicalMode: Boolean = false,
    val reorderLocked: Boolean = false,
    // Ya no se usan: los videos eran una función oculta, luego una pestaña que se podía quitar y ahora siempre está.
    val hiddenVideos: Boolean = false,
    val showVideos: Boolean = true,
    val skipSponsors: Boolean = true,
    val videoBackgroundAudio: Boolean = false,
    val autoBackupFolder: String? = null,
    val restoreOffered: Boolean = false,
    val phoneAccessAsked: Boolean = false,
    val dataFolderAsked: Boolean = false,
    // Nombre nuevo desde la 2.0.67: lo respondido antes ya no cuenta y las descargas pasan a la carpeta visible.
    val downloadsInFolder: Boolean? = null,
    val historyInDataFolder: Boolean = true,
    val excludedFolders: Set<String> = emptySet(),
    val musicFolders: Set<String> = emptySet(),
    val streaming: StoredStreaming = StoredStreaming(),
    val audio: StoredAudio = StoredAudio(),
    val recommendations: StoredRecommendations = StoredRecommendations(),
    val recentSearches: List<String> = emptyList(),
) {
    companion object {
        const val CURRENT_VERSION = 1
    }
}

@Serializable
data class StoredRecommendations(
    val historyPaused: Boolean = false,
    val onboardingDone: Boolean = false,
    val mixSources: Int = 0,
    val languages: List<String> = emptyList(),
)

@Serializable
data class StoredAudio(
    val equalizerEnabled: Boolean = false,
    val preset: String = "FLAT",
    val gainsDb: List<Float> = emptyList(),
    val preampDb: Float = 0f,
    val normalizeVolume: Boolean = true,
    val bitPerfectUsb: Boolean = false,
    val batteryOffload: Boolean = false,
    val bluetoothQuality: String = "MAX",
)

@Serializable
data class StoredStreaming(
    val audiusEnabled: Boolean = true,
    val archiveEnabled: Boolean = true,
    val ownedFlacCatalogUrl: String = "",
    val jamendoEnabled: Boolean = true,
    val jamendoClientId: String = "",
    val acoustIdKey: String = "",
    val youtubeEnabled: Boolean = true,
    val newPipeEnabled: Boolean = true,
    val ytDlpUrl: String = "",
    val ytDlpToken: String = "",
    val ytDlpPins: Set<String> = emptySet(),
    val innerTubeEnabled: Boolean = true,
    val publicServersAllowed: Boolean = true,
    val downloadOnWifiOnly: Boolean = true,
    val offlineMode: Boolean = false,
    val cacheSizeMb: Int = 0,
    val downloadLimitMb: Int = 0,
    val streamQuality: String = "AUTO",
    val downloadQuality: String = "MAX",
    val encryptDownloads: Boolean = false,
    val keepTopPlayed: Boolean = false,
    val keepLiked: Boolean = false,
    val keepPlaylists: Set<Long> = emptySet(),
    val keepWhileCharging: Boolean = false,
    val keepExcept: Set<Long> = emptySet(),
) {
    /** Como [dev.angel.sonora.core.domain.model.StreamingSettings]: nunca imprime claves, tokens ni direcciones. */
    override fun toString(): String = "StoredStreaming(credenciales=ocultas)"
}

/**
 * Los ajustes se guardan como JSON cifrado con AES-256-GCM (Tink). Si el archivo no se puede
 * descifrar (clave perdida o archivo dañado) se lanza CorruptionException y DataStore vuelve
 * a los valores por defecto.
 */
class EncryptedSettingsSerializer(private val aead: () -> Aead) : Serializer<StoredSettings> {

    private val json = Json { ignoreUnknownKeys = true }

    override val defaultValue: StoredSettings = StoredSettings()

    override suspend fun readFrom(input: InputStream): StoredSettings {
        val bytes = input.readBytes()
        if (bytes.isEmpty()) return defaultValue
        // Fuera del try: si el Keystore no responde, los ajustes no están dañados y no se reemplazan (IOException).
        val cipher = openWithKeystore(open = aead)
        return try {
            val plain = cipher.decrypt(bytes, ASSOCIATED_DATA)
            json.decodeFromString(StoredSettings.serializer(), plain.decodeToString())
        } catch (e: GeneralSecurityException) {
            throw CorruptionException("No se pudieron descifrar los ajustes", e)
        } catch (e: SerializationException) {
            throw CorruptionException("Ajustes con formato inválido", e)
        }
    }

    override suspend fun writeTo(t: StoredSettings, output: OutputStream) {
        val plain = json.encodeToString(StoredSettings.serializer(), t).encodeToByteArray()
        output.write(aead().encrypt(plain, ASSOCIATED_DATA))
    }

    private companion object {
        val ASSOCIATED_DATA = "sonora-settings-v1".encodeToByteArray()
    }
}
