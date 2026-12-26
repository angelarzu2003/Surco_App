package dev.angel.sonora.engine.playback.route

import android.content.Context
import androidx.core.content.edit
import dev.angel.sonora.core.domain.model.BluetoothCodec
import dev.angel.sonora.core.domain.model.BluetoothCodecKind
import dev.angel.sonora.core.domain.model.Headphones
import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lo último que Android avisó de cada par de audífonos (códec en uso y los que soportan). Android solo lo avisa al
 * conectarlos o al cambiar de códec: guardándolo, "Tus audífonos" lo muestra aunque la app se haya cerrado después.
 * De cada par se guarda una huella de su dirección, no la dirección; como mucho [MAX_DEVICES], los más recientes.
 */
class HeadphonesStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun all(): List<Headphones> = runCatching {
        val list = JSONArray(prefs.getString(KEY, "[]"))
        (0 until list.length()).map { read(list.getJSONObject(it)) }
    }.getOrDefault(emptyList()).sortedByDescending { it.seenAtMs }

    fun get(id: String): Headphones? = all().firstOrNull { it.id == id }

    fun save(headphones: Headphones) {
        val kept = (listOf(headphones) + all().filterNot { it.id == headphones.id }).take(MAX_DEVICES)
        prefs.edit { putString(KEY, JSONArray(kept.map(::write)).toString()) }
    }

    private fun write(h: Headphones) = JSONObject()
        .put("id", h.id)
        .put("nombre", h.name)
        .put("usa", h.inUse?.let(::writeCodec))
        .put("soporta", JSONArray(h.capabilities.map(::writeCodec)))
        .put("visto", h.seenAtMs)

    private fun read(o: JSONObject) = Headphones(
        id = o.getString("id"),
        name = o.optString("nombre").takeIf { it.isNotBlank() && it != "null" },
        inUse = o.optJSONObject("usa")?.let(::readCodec),
        capabilities = o.optJSONArray("soporta")?.let { array ->
            (0 until array.length()).mapNotNull { readCodec(array.getJSONObject(it)) }
        }
            .orEmpty(),
        seenAtMs = o.optLong("visto"),
    )

    private fun writeCodec(c: BluetoothCodec) = JSONObject()
        .put("codec", c.kind.name)
        .put("hz", c.sampleRateHz ?: 0)
        .put("bits", c.bitsPerSample ?: 0)
        .put("kbps", c.fixedKbps ?: 0)

    private fun readCodec(o: JSONObject): BluetoothCodec? {
        val kind = BluetoothCodecKind.entries.firstOrNull { it.name == o.optString("codec") } ?: return null
        fun number(name: String) = o.optInt(name).takeIf { it > 0 }
        return BluetoothCodec(kind, number("hz"), number("bits"), number("kbps"))
    }

    companion object {
        private const val PREFS = "audifonos"
        private const val KEY = "vistos"
        private const val MAX_DEVICES = 10
        private const val ID_HEX_CHARS = 16

        /** Huella corta de la dirección Bluetooth: sirve para reconocer el par sin guardar la dirección. */
        fun idFor(address: String): String = MessageDigest.getInstance("SHA-256")
            .digest(address.uppercase().toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(ID_HEX_CHARS)
    }
}
