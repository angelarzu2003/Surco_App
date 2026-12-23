package dev.angel.sonora.engine.streaming.chain

import com.google.crypto.tink.subtle.Ed25519Verify
import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.engine.streaming.net.await
import java.io.File
import java.security.GeneralSecurityException
import java.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Lo que el dueño de Sonora decidió sobre las fuentes, sin sacar otro APK (ADR 0024): servidores o proveedores que ya no
 * se usan y, si hace falta, la lista de servidores públicos aprobados. Sin política publicada todo sigue igual: solo una
 * política firmada puede quitar algo.
 */
data class SourcePolicy(
    val version: Long = 0,
    val blockedHosts: Set<String> = emptySet(),
    val blockedProviders: Set<ProviderId> = emptySet(),
    /** Vacía = la lista oficial de Invidious; con algo, solo estos servidores. */
    val approvedServers: List<String> = emptyList(),
) {
    fun allowsHost(host: String): Boolean = blockedHosts.none { host == it || host.endsWith(".$it") }

    fun allowsServer(base: String): Boolean = base.toHttpUrlOrNull()?.host?.let(::allowsHost) == true

    fun allowsProvider(provider: ProviderId): Boolean = provider !in blockedProviders

    companion object {
        /** La política de un sobre `{"payload": base64, "signature": base64}`; null si no es auténtica o no se entiende. */
        fun fromSigned(envelope: String, publicKey: ByteArray): SourcePolicy? = try {
            val outer = Json.parseToJsonElement(envelope).jsonObject
            val payload = Base64.getDecoder().decode(outer.getValue("payload").jsonPrimitive.content)
            val signature = Base64.getDecoder().decode(outer.getValue("signature").jsonPrimitive.content)
            Ed25519Verify(publicKey).verify(signature, payload)
            parse(Json.parseToJsonElement(payload.decodeToString()).jsonObject)
        } catch (e: GeneralSecurityException) {
            Faults.note(ErrorCode.SOURCE_POLICY, e)
            null
        } catch (e: IllegalArgumentException) {
            Faults.note(ErrorCode.SOURCE_POLICY, e)
            null
        } catch (e: NoSuchElementException) {
            Faults.note(ErrorCode.SOURCE_POLICY, e)
            null
        } catch (e: SerializationException) {
            Faults.note(ErrorCode.SOURCE_POLICY, e)
            null
        }

        private fun parse(json: JsonObject): SourcePolicy? = SourcePolicy(
            version = json["version"]?.jsonPrimitive?.longOrNull ?: return null,
            blockedHosts = json.strings("blockedHosts").map { it.lowercase() }.toSet(),
            // Un proveedor que esta versión no conoce se ignora: no debe invalidar el resto.
            blockedProviders = json.strings("blockedProviders").mapNotNull { name ->
                ProviderId.entries.firstOrNull { it.name == name }
            }.toSet(),
            approvedServers = json.strings("approvedServers").filter { it.startsWith("https://") }.map { it.trimEnd('/') },
        )

        private fun JsonObject.strings(key: String): List<String> = (this[key] as? JsonArray).orEmpty().map { it.jsonPrimitive.content }
    }
}

/** La política vigente; [refreshIfStale] nunca lanza excepción por la red: si no se puede leer, se queda la que hay. */
interface SourcePolicySource {
    val current: SourcePolicy

    suspend fun refreshIfStale()
}

/** Sin restricciones: lo que aplica mientras no haya política publicada. */
object OpenSourcePolicy : SourcePolicySource {
    override val current = SourcePolicy()

    override suspend fun refreshIfStale() = Unit
}

/**
 * Guarda la última política auténtica y la renueva cada cierto tiempo. No acepta una versión menor a la guardada: repetir
 * una política vieja (firmada, pero superada) no sirve para volver a activar un servidor bloqueado.
 */
class SourcePolicyStore(
    private val file: File,
    private val client: OkHttpClient,
    private val config: StreamingConfig,
    private val clock: Clock,
) : SourcePolicySource {

    private val publicKey by lazy { Base64.getDecoder().decode(config.sourcePolicyPublicKey) }

    @Volatile
    private var fetched: SourcePolicy? = null

    @Volatile
    private var lastCheckMs: Long? = null

    private val stored: SourcePolicy by lazy {
        (if (file.isFile) SourcePolicy.fromSigned(file.readText(), publicKey) else null) ?: SourcePolicy()
    }

    override val current: SourcePolicy
        get() = fetched ?: stored

    override suspend fun refreshIfStale() {
        val now = clock.nowMs()
        val last = lastCheckMs
        if (last != null && now - last < config.sourcePolicyRefresh.inWholeMilliseconds) return
        lastCheckMs = now
        try {
            download()?.let { accept(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            // Sin red, sin archivo publicado o GitHub caído: sigue la política que hay.
            Faults.note(ErrorCode.SOURCE_POLICY, e)
        }
    }

    private suspend fun accept(body: String) {
        val policy = SourcePolicy.fromSigned(body, publicKey) ?: return
        if (policy.version <= current.version) return
        withContext(Dispatchers.IO) { save(body) }
        fetched = policy
    }

    /** null si no hay archivo publicado o es demasiado grande para ser una política. */
    private suspend fun download(): String? =
        client.newCall(Request.Builder().url(config.sourcePolicyUrl).build()).await().use { response ->
            if (!response.isSuccessful) return null
            val source = response.body.source()
            if (source.request(MAX_POLICY_BYTES + 1)) return null
            source.buffer.readUtf8()
        }

    private fun save(body: String) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(body)
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }

    private companion object {
        const val MAX_POLICY_BYTES = 64L * 1024
    }
}
