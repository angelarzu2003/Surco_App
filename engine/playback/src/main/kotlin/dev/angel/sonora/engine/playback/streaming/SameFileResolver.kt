package dev.angel.sonora.engine.playback.streaming

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import java.io.File
import java.io.IOException

/** La canción que se estaba leyendo ya tiene otro archivo. */
internal class SongFileChanged : IOException("La canción cambió de archivo")

/**
 * Una canción puede cambiar de archivo mientras suena: terminó de bajar, o bajó en una calidad mejor. El reproductor sigue
 * con el de antes mientras lo tenga abierto; al adelantarla lo abre otra vez, y a la mitad del nuevo no entendía nada: la
 * daba por mala y pasaba a la siguiente. Avisarlo deja que [StreamRecovery] la abra desde el principio en el mismo segundo.
 * Uno por canción abierta.
 */
@OptIn(UnstableApi::class)
internal class SameFileResolver(private val resolve: (DataSpec) -> DataSpec) : ResolvingDataSource.Resolver {
    private var opened = false
    private var version: Any? = null

    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val resolved = resolve(dataSpec)
        val now = versionOf(resolved.uri)
        val changed = opened && now != version
        opened = true
        version = now
        if (changed) throw SongFileChanged()
        return resolved
    }

    /**
     * El archivo y cómo está ahora (con el mismo nombre puede haber bajado con más kbps); null si no es un archivo: la
     * dirección de una canción en línea sí puede cambiar a la mitad.
     */
    private fun versionOf(uri: Uri): Any? = uri.path?.takeIf { Util.isLocalFileUri(uri) }?.let(::File)?.let {
        Triple(it.path, it.length(), it.lastModified())
    }
}
