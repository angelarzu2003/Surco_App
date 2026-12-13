package dev.angel.sonora.engine.recommender.ia

import dev.angel.sonora.core.domain.recommendation.IaKeyStatus
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.InvalidKeyException
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import java.util.Base64
import javax.crypto.BadPaddingException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * Pedir, guardar y abrir la llave de cada versión de modelo (ADR 0039). Sin Android: la llave del teléfono y el portero
 * llegan de fuera, así se prueba en la JVM.
 *
 * En [dir] (memoria privada de la app, nunca la carpeta compartida):
 * - `<versión>.llave`: lo que respondió el portero, tal cual (sigue cifrado para la llave del teléfono);
 * - `<versión>.rechazo`: cuándo y por qué el portero dijo que no (no se vuelve a pedir en [REJECTION_MS]);
 * - `<versión>.intento`: el último intento que falló por red o por el servidor (no se repite en [RETRY_MS]).
 */
internal class IaKeyBroker(
    private val dir: File,
    private val device: IaDeviceKey,
    private val portero: IaPortero,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Lo que pasó al pedir la llave; [log] es lo que se anota en el diagnóstico (nunca la llave). */
    sealed class Fetch(val log: String) {
        class Ready(log: String) : Fetch(log)

        class Rejected(val reason: String, log: String) : Fetch(log)

        class Failed(log: String) : Fetch(log)

        /** No se preguntó: ya estaba, hubo un rechazo hoy o el último intento fue hace poco. */
        class Skipped(log: String) : Fetch(log)
    }

    /** Lo que se sabe de la llave de [version] sin preguntar a nadie. */
    fun status(version: String): IaKeyStatus {
        if (!validVersion(version)) return IaKeyStatus.Rejected(INVALID_VERSION)
        if (file(version, KEY).isFile) return IaKeyStatus.Ready
        return rejection(version)?.let { IaKeyStatus.Rejected(it) } ?: IaKeyStatus.Pending
    }

    /** Pide la llave al portero ([url]) si hace falta y se puede. */
    suspend fun fetch(version: String, url: String): Fetch {
        notNow(version)?.let { return it }
        write(version, ATTEMPT, now().toString())
        val chain = phoneChain() ?: return Fetch.Failed("no se pudo crear la llave del teléfono")
        return try {
            answer(version, portero.post(url, body(version, chain)))
        } catch (e: IOException) {
            Fetch.Failed("sin red o el portero no respondió (${e.javaClass.simpleName})")
        }
    }

    /** Por qué no se pregunta ahora; null si se puede preguntar. */
    private fun notNow(version: String): Fetch? {
        if (!validVersion(version)) return Fetch.Failed(INVALID_VERSION)
        val lastTry = read(version, ATTEMPT)?.toLongOrNull()
        return when {
            file(version, KEY).isFile -> Fetch.Skipped("ya estaba")
            rejection(version) != null -> Fetch.Skipped("rechazada hace menos de un día: ${rejection(version)}")
            lastTry != null && now() - lastTry in 0 until RETRY_MS -> Fetch.Skipped("se reintenta más tarde")
            else -> null
        }
    }

    /** La constancia de la llave del teléfono; null si el Keystore no pudo crearla. */
    private fun phoneChain(): List<ByteArray>? = try {
        device.chain()
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: ProviderException) {
        null
    } catch (_: IllegalStateException) {
        null
    }

    private fun body(version: String, chain: List<ByteArray>): String = buildJsonObject {
        put("version", version)
        putJsonArray("cadena") { chain.forEach { add(BASE64.encodeToString(it)) } }
    }.toString()

    private fun answer(version: String, reply: IaPorteroReply): Fetch = when (reply.code) {
        HTTP_OK -> accept(version, reply.body)

        HTTP_FORBIDDEN -> {
            val reason = field(reply.body, "motivo")?.take(MAX_REASON) ?: "sin motivo"
            write(version, REJECTION, "${now()}\n$reason")
            Fetch.Rejected(reason, "rechazada: $reason")
        }

        else -> Fetch.Failed("el portero respondió ${reply.code}")
    }

    /**
     * La llave AES lista para descifrar (quien la usa la llena con ceros al terminar); null si no hay. Si el teléfono
     * ya no puede abrirla (la llave del chip se invalidó o es otra), se borra lo guardado para pedirla de nuevo.
     */
    fun aesKey(version: String): ByteArray? {
        if (!validVersion(version)) return null
        val wrapped = read(version, KEY)?.let { decode(it) } ?: return null
        return try {
            device.unwrap(wrapped)
        } catch (_: InvalidKeyException) {
            // KeyPermanentlyInvalidatedException o similar: otra llave de teléfono y todas las de modelo de nuevo.
            resetAll()
            null
        } catch (_: UnrecoverableKeyException) {
            resetAll()
            null
        } catch (_: BadPaddingException) {
            // Se pidió con otra llave del teléfono: solo esta versión.
            file(version, KEY).delete()
            null
        }
    }

    private fun accept(version: String, body: String): Fetch {
        val answered = field(body, "version")
        val llave = field(body, "llave")
        val wrapped = llave?.let(::decode)
        if (answered != version || llave == null || wrapped == null) return Fetch.Failed("respuesta del portero que no se entiende")
        // Se prueba antes de guardarla: si el teléfono no puede abrirla, no sirve de nada.
        try {
            device.unwrap(wrapped).fill(0)
        } catch (e: GeneralSecurityException) {
            return Fetch.Failed("la llave recibida no abre con la del teléfono (${e.javaClass.simpleName})")
        } catch (e: IllegalArgumentException) {
            return Fetch.Failed("la llave recibida no sirve: ${e.message}")
        }
        write(version, KEY, llave)
        file(version, ATTEMPT).delete()
        file(version, REJECTION).delete()
        return Fetch.Ready("lista")
    }

    /** El motivo del último rechazo si fue hace menos de un día. */
    private fun rejection(version: String): String? {
        val lines = read(version, REJECTION)?.lines() ?: return null
        val at = lines.firstOrNull()?.toLongOrNull() ?: return null
        return lines.drop(1).joinToString("\n").ifBlank { "sin motivo" }.takeIf { now() - at in 0 until REJECTION_MS }
    }

    private fun resetAll() {
        runCatching { device.reset() }
        dir.listFiles()?.forEach { it.delete() }
    }

    private fun file(version: String, kind: String) = File(dir, "$version.$kind")

    private fun read(version: String, kind: String): String? = file(version, kind).takeIf { it.isFile }?.readText()?.trim()

    /** Escribe aparte y cambia el nombre: un corte a la mitad no deja un archivo a medias. */
    private fun write(version: String, kind: String, text: String) {
        dir.mkdirs()
        val target = file(version, kind)
        val temporary = File(dir, target.name + ".tmp")
        temporary.writeText(text)
        if (!temporary.renameTo(target)) {
            target.delete()
            temporary.renameTo(target)
        }
    }

    private fun decode(text: String): ByteArray? =
        runCatching { Base64.getDecoder().decode(text.trim()) }.getOrNull()?.takeIf { it.isNotEmpty() }

    private fun field(body: String, name: String): String? = runCatching {
        ((Json.parseToJsonElement(body) as? JsonObject)?.get(name) as? JsonPrimitive)?.takeIf { it.isString }?.jsonPrimitive?.content
    }.getOrNull()

    companion object {
        private const val KEY = "llave"
        private const val REJECTION = "rechazo"
        private const val ATTEMPT = "intento"
        private const val HTTP_OK = 200
        private const val HTTP_FORBIDDEN = 403
        private const val MAX_REASON = 200
        private const val INVALID_VERSION = "versión de modelo inválida"
        private val BASE64 = Base64.getEncoder()

        /** Igual que el portero; además, con al menos una letra o número (nada de "." ni ".."). */
        private val VERSION = Regex("^(?=.*[A-Za-z0-9])[A-Za-z0-9._-]{1,64}$")

        /** Tras un rechazo, un día sin preguntar por esa versión. */
        const val REJECTION_MS = 24 * 60 * 60_000L

        /** Tras un fallo de red o del servidor. */
        const val RETRY_MS = 15 * 60_000L

        fun validVersion(version: String): Boolean = VERSION.matches(version)
    }
}
