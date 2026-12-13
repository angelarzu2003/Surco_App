package dev.angel.sonora.engine.recommender.ia

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.core.domain.recommendation.IaKeyStatus
import dev.angel.sonora.core.domain.repository.Diagnostics
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Las torres de los modelos cifrados (ADR 0039 y 0042): cada teléfono las pide al portero, que las manda cifradas con una
 * llave solo para él. Las pide el bajador al terminar ([ensure]) y la IA en el primer uso; el estado ([status], del
 * modelo elegido) se muestra en Ajustes. Un modelo sin sección `cifrado` no necesita nada y se usa como siempre. Nada
 * descifrado se escribe a disco ni al registro.
 */
@Singleton
class IaModelKeys internal constructor(private val broker: IaKeyBroker, private val diagnostics: Diagnostics) {

    @Inject constructor(@ApplicationContext context: Context, portero: IaPortero, diagnostics: Diagnostics) : this(
        IaKeyBroker(File(context.filesDir, DIR), AndroidKeystoreDeviceKey(), portero),
        diagnostics,
    )

    private val lock = Mutex()
    private val _status = MutableStateFlow<IaKeyStatus>(IaKeyStatus.NotNeeded)

    /** La llave del último modelo que se miró (el elegido). */
    val status: StateFlow<IaKeyStatus> = _status.asStateFlow()

    /** Lo que se sabe de la llave del modelo de [dir], sin preguntar al portero (para Ajustes). */
    suspend fun refresh(dir: File?) = withContext(Dispatchers.IO) {
        _status.value = dir?.let(::manifest)?.let(::statusOf) ?: IaKeyStatus.NotNeeded
    }

    /**
     * Pide la llave del modelo de [dir] si va cifrado y no está. En segundo plano, con [TIMEOUT_MS] como mucho; tras un
     * rechazo no vuelve a preguntar en un día. Nunca lanza: si algo falla queda pendiente y se usa lo de siempre.
     */
    suspend fun ensure(dir: File): IaKeyStatus = withContext(Dispatchers.IO) {
        lock.withLock {
            val manifest = manifest(dir)
            val encryption = manifest?.encryption
            val status = when {
                manifest == null || encryption == null -> IaKeyStatus.NotNeeded

                encryption.problem() != null -> IaKeyStatus.Rejected(encryption.problem().orEmpty())

                else -> {
                    val portero = encryption.portero.orEmpty()
                    val tag = tagOf(dir).orEmpty()
                    val outcome = withTimeoutOrNull(TIMEOUT_MS) { broker.fetch(manifest.version, portero, tag) }
                    val log = outcome?.log ?: "el portero tardó más de ${TIMEOUT_MS / MS_PER_SECOND} s"
                    if (outcome !is IaKeyBroker.Fetch.Skipped) diagnostics.event(AREA, "llave del modelo ${manifest.version}: $log")
                    broker.status(manifest.version)
                }
            }
            _status.value = status
            status
        }
    }

    /** Estado de la llave de un modelo ya leído (sin preguntar a nadie). */
    internal fun statusOf(manifest: IaManifest): IaKeyStatus {
        val encryption = manifest.encryption ?: return IaKeyStatus.NotNeeded
        encryption.problem()?.let { return IaKeyStatus.Rejected(it) }
        return broker.status(manifest.version).also { _status.value = it }
    }

    /** La llave AES de este teléfono para descifrar sus torres; quien la usa la llena con ceros. null si no hay. */
    internal fun aesKey(manifest: IaManifest): ByteArray? = broker.aesKey(manifest.version)

    /** La torre [name] de este teléfono (la que se descifra), en su memoria privada. */
    internal fun towerFile(manifest: IaManifest, name: String): File = broker.towerFile(manifest.version, name)

    /** La publicación de GitHub del modelo de [dir]: `ia-<modelo>-v<versión>` (la carpeta y `release.txt`). */
    private fun tagOf(dir: File): String? {
        val number = runCatching { File(dir, RELEASE).readText().trim() }.getOrNull()?.toIntOrNull() ?: return null
        return "ia-${dir.name}-v$number"
    }

    private fun manifest(dir: File): IaManifest? = try {
        File(dir, MANIFEST).takeIf { it.isFile }?.readText()?.let(IaManifest::parse)
    } catch (_: IOException) {
        null
    }

    private companion object {
        const val DIR = "ia_llaves"
        const val MANIFEST = "manifiesto.json"
        const val RELEASE = "release.txt"
        const val AREA = "ia"

        /** Lo que se espera al portero (manda ~3.5 MB): luego sigue sin IA y reintenta más tarde. */
        const val TIMEOUT_MS = 60_000L
        const val MS_PER_SECOND = 1000L
    }
}
