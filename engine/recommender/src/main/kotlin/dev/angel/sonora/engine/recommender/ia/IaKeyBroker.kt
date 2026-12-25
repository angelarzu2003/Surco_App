package dev.angel.sonora.engine.recommender.ia

import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.recommendation.IaKeyStatus
import java.io.File
import java.io.IOException
import java.security.InvalidKeyException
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
 * Pedir, guardar y abrir las torres de cada versión de modelo cifrado (ADR 0039 y 0042, formato 2): el portero las manda
 * cifradas con una llave al azar solo para este teléfono, y esa llave envuelta para su chip. La llave del modelo nunca
 * llega al teléfono. Sin Android: la llave del teléfono y el portero llegan de fuera, así se prueba en la JVM.
 *
 * En [dir] (memoria privada de la app, nunca la carpeta compartida):
 * - `<versión>.llave`: la llave de este teléfono, tal como llegó (sigue cifrada para la llave del chip);
 * - `<versión>.usuario.tflite` y `<versión>.cancion.tflite`: las torres de este teléfono, cifradas con esa llave;
 * - `<versión>.rechazo`: cuándo y por qué el portero dijo que no (no se vuelve a pedir en [REJECTION_MS]);
 * - `<versión>.intento`: el último intento que falló por red o por el servidor (no se repite en [RETRY_MS]).
 */
internal class IaKeyBroker(
    private val dir: File,
    private val device: IaDeviceKey,
    private val portero: IaPortero,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Lo que pasó al pedir las torres; [log] es lo que se anota en el diagnóstico (nunca la llave). */
    sealed class Fetch(val log: String) {
        class Ready(log: String) : Fetch(log)

        class Rejected(val reason: String, log: String) : Fetch(log)

        class Failed(log: String) : Fetch(log)

        /** No se preguntó: ya estaba, hubo un rechazo hoy o el último intento fue hace poco. */
        class Skipped(log: String) : Fetch(log)
    }

    /** Lo que se sabe de [version] sin preguntar a nadie. */
    fun status(version: String): IaKeyStatus {
        if (!validVersion(version)) return IaKeyStatus.Rejected(INVALID_VERSION)
        if (ready(version)) return IaKeyStatus.Ready
        return rejection(version)?.let { IaKeyStatus.Rejected(it) } ?: IaKeyStatus.Pending
    }

    /** La llave y las dos torres de este teléfono están guardadas. */
    private fun ready(version: String) = file(version, KEY).isFile && TOWERS.all { towerFile(version, it).isFile }

    /** La torre [name] de este teléfono para [version] (cifrada con su llave). */
    fun towerFile(version: String, name: String): File = File(dir, "$version.$name")

    /** Pide las torres al portero ([url]) para la publicación [tag] (`ia-completo-v3`) si hace falta y se puede. */
    suspend fun fetch(version: String, url: String, tag: String): Fetch {
        notNow(version, tag)?.let { return it }
        return try {
            write(version, ATTEMPT, now().toString())
            val chain = phoneChain() ?: return Fetch.Failed("no se pudo crear la llave del teléfono")
            answer(version, portero.post(url, body(version, tag, chain)))
        } catch (e: IOException) {
            Fetch.Failed("sin red, sin espacio o el portero no respondió (${e.javaClass.simpleName})")
        }
    }

    /** Por qué no se pregunta ahora; null si se puede preguntar. */
    private fun notNow(version: String, tag: String): Fetch? {
        if (!validVersion(version)) return Fetch.Failed(INVALID_VERSION)
        val lastTry = read(version, ATTEMPT)?.toLongOrNull()
        return when {
            ready(version) -> Fetch.Skipped("ya estaba")
            !TAG.matches(tag) -> Fetch.Failed("no se sabe de qué publicación es el modelo")
            rejection(version) != null -> Fetch.Skipped("rechazada hace menos de un día: ${rejection(version)}")
            lastTry != null && now() - lastTry in 0 until RETRY_MS -> Fetch.Skipped("se reintenta más tarde")
            else -> null
        }
    }

    /** La constancia de la llave del teléfono; null si el Keystore no pudo crearla. */
    private fun phoneChain(): List<ByteArray>? = nullOnFault(ErrorCode.IA_KEY) { device.chain() }

    private fun body(version: String, tag: String, chain: List<ByteArray>): String = buildJsonObject {
        put("version", version)
        put("etiqueta", tag)
        putJsonArray("cadena") { chain.forEach { add(BASE64.encodeToString(it)) } }
    }.toString()

    private fun answer(version: String, reply: IaPorteroReply): Fetch = when (reply.code) {
        HTTP_OK -> accept(version, reply.body)

        HTTP_FORBIDDEN -> {
            val reason = field(reply.text, "motivo")?.take(MAX_REASON) ?: "sin motivo"
            write(version, REJECTION, "${now()}\n$reason")
            Fetch.Rejected(reason, "rechazada: $reason")
        }

        // 429 (demasiados pedidos hoy) y lo demás: se reintenta como tras un fallo de red.
        else -> Fetch.Failed(
            "el portero respondió ${reply.code}" + field(reply.text, "motivo")?.let {
                ": ${it.take(MAX_REASON)}"
            }.orEmpty(),
        )
    }

    /**
     * La llave de este teléfono lista para descifrar sus torres (quien la usa la llena con ceros al terminar); null si no
     * hay. Si el teléfono ya no puede abrirla (la llave del chip se invalidó o es otra), se borra lo guardado para
     * pedirlo de nuevo.
     */
    fun aesKey(version: String): ByteArray? {
        if (!validVersion(version)) return null
        val wrapped = read(version, KEY)?.let { decode(it) } ?: return null
        return try {
            device.unwrap(wrapped)
        } catch (e: InvalidKeyException) {
            // KeyPermanentlyInvalidatedException o similar: otra llave de teléfono y todas las torres de nuevo.
            Faults.note(ErrorCode.IA_KEY, e)
            resetAll()
            null
        } catch (e: UnrecoverableKeyException) {
            Faults.note(ErrorCode.IA_KEY, e)
            resetAll()
            null
        } catch (e: BadPaddingException) {
            // Se pidió con otra llave del teléfono: solo esta versión.
            Faults.note(ErrorCode.IA_KEY, e)
            forget(version)
            null
        } catch (
            // El Keystore falla a ratos con errores suyos (ProviderException, IllegalStateException…): no se borra nada y la
            // próxima vez se vuelve a intentar. Antes el error llegaba a Inicio y no se renovaba.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.IA_KEY, e)
            null
        }
    }

    /**
     * El paquete de [TowerBundle]: antes de guardar nada se comprueba que la llave abre con la del chip y que cada torre
     * abre con esa llave para esta versión (si no, guardarlas no sirve de nada).
     */
    private fun accept(version: String, body: ByteArray): Fetch {
        val bundle = TowerBundle.parse(body) ?: return Fetch.Failed("respuesta del portero que no se entiende")
        if (bundle.towers.keys != TOWERS.toSet()) return Fetch.Failed("el portero no mandó las dos torres")
        try {
            val key = device.unwrap(bundle.wrappedKey)
            try {
                bundle.towers.forEach { (name, data) -> IaCrypto.decrypt(data, key, IaCrypto.aad(version, name)) }
            } finally {
                key.fill(0)
            }
        } catch (
            // Datos que no son los de este teléfono o un Keystore que falla: en los dos casos no se guarda nada.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            return Fetch.Failed("lo recibido no abre con la llave del teléfono (${e.javaClass.simpleName})")
        }
        bundle.towers.forEach { (name, data) -> writeBytes(towerFile(version, name), data) }
        write(version, KEY, BASE64.encodeToString(bundle.wrappedKey))
        file(version, ATTEMPT).delete()
        file(version, REJECTION).delete()
        return Fetch.Ready("lista")
    }

    /** Lo de una versión (llave y torres): se vuelve a pedir. */
    private fun forget(version: String) {
        file(version, KEY).delete()
        TOWERS.forEach { towerFile(version, it).delete() }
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

    private fun write(version: String, kind: String, text: String) = writeBytes(file(version, kind), text.toByteArray())

    /** Escribe aparte y cambia el nombre: un corte a la mitad no deja un archivo a medias. */
    private fun writeBytes(target: File, data: ByteArray) {
        dir.mkdirs()
        val temporary = File(dir, target.name + ".tmp")
        temporary.writeBytes(data)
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

        /** Las torres que llegan cifradas para cada teléfono. */
        val TOWERS = listOf("usuario.tflite", "cancion.tflite")

        /** La publicación del modelo en GitHub, de donde el portero toma las torres. */
        private val TAG = Regex("^ia-(ligero|completo)-v\\d{1,4}$")

        /** Igual que el portero; además, con al menos una letra o número (nada de "." ni ".."). */
        private val VERSION = Regex("^(?=.*[A-Za-z0-9])[A-Za-z0-9._-]{1,64}$")

        /** Tras un rechazo, un día sin preguntar por esa versión. */
        const val REJECTION_MS = 24 * 60 * 60_000L

        /** Tras un fallo de red o del servidor (o demasiados pedidos). */
        const val RETRY_MS = 15 * 60_000L

        fun validVersion(version: String): Boolean = VERSION.matches(version)
    }
}

/**
 * La respuesta del portero (`src/torres.js`): `SURCOTOR` | 0x01 | u32 largo | llave envuelta | u8 cuántas | por cada una:
 * u8 largo | nombre | u32 largo | torre. null si no tiene esa forma o algún largo no cuadra.
 */
internal class TowerBundle(val wrappedKey: ByteArray, val towers: Map<String, ByteArray>) {
    companion object {
        private val MAGIC = "SURCOTOR".toByteArray(Charsets.US_ASCII)
        private const val FORMAT = 1
        private const val MAX_TOWERS = 4

        fun parse(data: ByteArray): TowerBundle? = runCatching {
            val buffer = java.nio.ByteBuffer.wrap(data)
            val magic = ByteArray(MAGIC.size).also { buffer.get(it) }
            require(magic.contentEquals(MAGIC) && buffer.get().toInt() == FORMAT)
            val wrapped = ByteArray(buffer.int).also { buffer.get(it) }
            val count = buffer.get().toInt() and 0xFF
            require(count in 1..MAX_TOWERS)
            val towers = LinkedHashMap<String, ByteArray>()
            repeat(count) {
                val name = ByteArray(buffer.get().toInt() and 0xFF).also { buffer.get(it) }.toString(Charsets.US_ASCII)
                towers[name] = ByteArray(buffer.int).also { buffer.get(it) }
            }
            require(!buffer.hasRemaining() && wrapped.isNotEmpty())
            TowerBundle(wrapped, towers)
        }.getOrNull()
    }
}
