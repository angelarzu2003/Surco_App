package dev.angel.sonora.engine.playback

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.session.CacheBitmapLoader
import com.google.common.util.concurrent.ListenableFuture
import dev.angel.sonora.core.domain.streaming.OfflineCovers

/**
 * La portada de la notificación y la pantalla de bloqueo: la guardada con la descarga si la hay (sin red, antes salían
 * vacías) y, si no, la de siempre.
 */
@OptIn(UnstableApi::class)
internal class OfflineCoverBitmapLoader(private val inner: BitmapLoader, private val covers: OfflineCovers) : BitmapLoader {
    override fun supportsMimeType(mimeType: String): Boolean = inner.supportsMimeType(mimeType)

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = inner.decodeBitmap(data)

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = inner.loadBitmap(covers.file(uri.toString())?.toUri() ?: uri)

    companion object {
        fun create(context: Context, covers: OfflineCovers): BitmapLoader = CacheBitmapLoader(
            OfflineCoverBitmapLoader(DataSourceBitmapLoader.Builder(context).setMakeShared(true).build(), covers),
        )
    }
}
