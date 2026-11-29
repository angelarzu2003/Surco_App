package dev.angel.sonora.engine.recommender.ia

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
) {
    data class FileInfo(val sha256: String, val bytes: Long?)

    data class Tensor(val name: String, val shape: List<Int>)

    data class ModelInfo(val inputs: List<Tensor>, val outputs: List<Tensor>)

    companion object {
        const val SUPPORTED_FORMAT = 1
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
            )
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
