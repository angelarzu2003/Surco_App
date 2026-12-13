package dev.angel.sonora.engine.recommender.ia

import dev.angel.sonora.core.domain.recommendation.IaRarity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * `manifiesto.json` de la carpeta `ia/`: tamaños, entradas y salidas de cada `.tflite` y la suma de cada archivo. Nada de
 * esto va escrito en el código: cambia con cada modelo. Acepta los nombres en español o en inglés ("archivos"/"files",
 * "entradas"/"inputs"…): el formato exacto lo escribe la PC (ADR 0035).
 */
internal data class IaManifest(
    val format: Int,
    val version: String,
    val history: Int,
    val inputDim: Int,
    val outputDim: Int,
    val timeSteps: Int,
    val songBatch: Int,
    val files: Map<String, FileInfo>,
    val models: Map<String, ModelInfo>,
    /** La sección `cifrado` (ADR 0039); null = modelo sin cifrar, que se usa como siempre. */
    val encryption: Encryption? = null,
    /** Los alfas de la corrección de popularidad (`rareza`); los modelos viejos no la traen y usan los medidos. */
    val rarity: Rarity = Rarity(),
) {
    /**
     * `"rareza": {"normal": 0.02, "mas_desconocidas": 0.04}`. Lo que venga se limita a [MAX_RARITY]: desde 0.08 el
     * modelo deja de servir (medido el 10/12).
     */
    data class Rarity(val normal: Float = DEFAULT_NORMAL, val moreUnknown: Float = DEFAULT_MORE_UNKNOWN) {
        fun alpha(choice: IaRarity): Float = when (choice) {
            IaRarity.NORMAL -> normal
            IaRarity.MORE_UNKNOWN -> moreUnknown
            IaRarity.OFF -> 0f
        }.coerceIn(0f, MAX_RARITY)
    }

    data class FileInfo(val sha256: String, val bytes: Long?)

    /** Qué archivos van cifrados y a qué portero se le pide la llave. */
    data class Encryption(val format: Int?, val files: List<String>, val portero: String?) {
        /** Por qué no se puede usar el cifrado de este modelo; null si se puede. */
        fun problem(): String? = when {
            format != SUPPORTED_ENCRYPTION -> "cifrado de formato $format desconocido"
            !allowedPortero(portero) -> "el portero del modelo no es https://….workers.dev/torres"
            else -> null
        }
    }

    data class Tensor(val name: String, val shape: List<Int>)

    data class ModelInfo(val inputs: List<Tensor>, val outputs: List<Tensor>)

    companion object {
        const val SUPPORTED_FORMAT = 1

        /**
         * Formato 2 (ADR 0042): cada teléfono recibe sus torres cifradas con su propia llave; la del modelo nunca sale
         * del portero. El 1 (la llave del modelo para cada teléfono) se retiró sin llegar a publicarse.
         */
        const val SUPPORTED_ENCRYPTION = 2
        const val DEFAULT_NORMAL = 0.02f
        const val DEFAULT_MORE_UNKNOWN = 0.04f
        const val MAX_RARITY = 0.07f
        private const val PORTERO_HOST = ".workers.dev"
        private const val PORTERO_PATH = "/torres"

        /**
         * Solo `https://<algo>.workers.dev/torres`, sin usuario, puerto ni nada más. El manifiesto va firmado; esto es una
         * defensa más por si un día no lo estuviera.
         */
        fun allowedPortero(url: String?): Boolean {
            val uri = url?.let { runCatching { java.net.URI(it) }.getOrNull() } ?: return false
            val host = uri.host?.lowercase() ?: return false
            return uri.scheme == "https" && host.endsWith(PORTERO_HOST) && host.length > PORTERO_HOST.length &&
                uri.rawPath == PORTERO_PATH && uri.rawQuery == null && uri.rawFragment == null && uri.port == -1 && uri.rawUserInfo == null
        }
        const val USER_MODEL = "usuario"
        const val SONG_MODEL = "cancion"

        /** null si no se entiende (falta un tamaño o no es JSON): la app sigue con el algoritmo de hoy. */
        fun parse(text: String): IaManifest? {
            val root = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
            val sizes = (root.pick("tamanos", "tamaños", "sizes") as? JsonObject) ?: root
            val version = root.text("version") ?: root.int("version")?.toString()
            val numbers = listOf(
                root.int("formato", "format"),
                sizes.int("historial", "history"),
                sizes.int("dim_entrada", "input_dim"),
                sizes.int("dim_salida", "output_dim"),
                sizes.int("escalones_tiempo", "time_steps"),
            )
            val songBatch = sizes.int("lote_canciones", "song_batch")
            val present = numbers.filterNotNull()
            if (version == null || songBatch == null || present.size != numbers.size) return null
            val next = present.iterator()
            return IaManifest(
                next.next(), version, next.next(), next.next(), next.next(), next.next(), songBatch,
                files(
                    root,
                ),
                models(root),
                encryption(root),
                rarity(root),
            )
        }

        private fun rarity(root: JsonObject): Rarity {
            val obj = root.pick("rareza", "rarity") as? JsonObject ?: return Rarity()
            fun value(vararg names: String, default: Float) =
                runCatching { obj.pick(*names)?.jsonPrimitive?.content?.toFloat() }.getOrNull()?.takeIf { it.isFinite() } ?: default
            return Rarity(
                normal = value("normal", default = DEFAULT_NORMAL),
                moreUnknown = value("mas_desconocidas", "more_unknown", default = DEFAULT_MORE_UNKNOWN),
            )
        }

        private fun encryption(root: JsonObject): Encryption? {
            val obj = root.pick("cifrado", "encryption") as? JsonObject ?: return null
            val files = (obj.pick("archivos", "files") as? JsonArray).orEmpty().mapNotNull {
                runCatching { it.jsonPrimitive.takeIf { p -> p.isString }?.content }.getOrNull()
            }
            return Encryption(obj.int("formato", "format"), files, obj.text("portero", "gatekeeper"))
        }

        private fun files(root: JsonObject): Map<String, FileInfo> {
            val list = root.pick("archivos", "files") ?: return emptyMap()
            val entries = when (list) {
                is JsonObject -> list.entries.mapNotNull { (name, value) -> (value as? JsonObject)?.let { name to it } }

                is JsonArray -> list.mapNotNull { item ->
                    (item as? JsonObject)?.let { obj -> obj.text("nombre", "name")?.let { it to obj } }
                }

                else -> emptyList()
            }
            return entries.mapNotNull { (name, obj) ->
                obj.text("sha256")?.let { name to FileInfo(it.lowercase(), obj.long("bytes")) }
            }.toMap()
        }

        private fun models(root: JsonObject): Map<String, ModelInfo> {
            // Bajo "modelos", o cada uno en la raíz con su nombre de archivo ("usuario.tflite": {"entradas": …}).
            val list = root.pick("modelos", "models") as? JsonObject ?: root
            return list.entries.mapNotNull { (name, value) ->
                val obj = (value as? JsonObject)?.takeIf { it.pick("entradas", "inputs") != null } ?: return@mapNotNull null
                name.removeSuffix(".tflite") to ModelInfo(tensors(obj.pick("entradas", "inputs")), tensors(obj.pick("salidas", "outputs")))
            }.toMap()
        }

        private fun tensors(element: JsonElement?): List<Tensor> = (element as? JsonArray).orEmpty().mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val shape = (obj.pick("forma", "shape") as? JsonArray)?.mapNotNull { it.jsonPrimitive.intOrNull } ?: return@mapNotNull null
            Tensor(obj.text("nombre", "name").orEmpty(), shape)
        }

        private fun JsonObject.pick(vararg names: String): JsonElement? = names.firstNotNullOfOrNull { this[it] }

        private fun JsonObject.int(vararg names: String): Int? = runCatching { pick(*names)?.jsonPrimitive?.intOrNull }.getOrNull()

        private fun JsonObject.long(vararg names: String): Long? = runCatching { pick(*names)?.jsonPrimitive?.longOrNull }.getOrNull()

        private fun JsonObject.text(vararg names: String): String? =
            runCatching { pick(*names)?.jsonPrimitive?.takeIf { it.isString }?.content }.getOrNull()
    }
}
