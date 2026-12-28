package dev.angel.sonora.feature.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toDrawable
import androidx.core.net.toUri
import coil3.SingletonImageLoader
import coil3.asDrawable
import coil3.request.ImageRequest
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lo que se ve con "Solo audio": la foto del video; null mientras carga, si falla, si no hay o si se ve la imagen. */
@Composable
internal fun rememberStill(state: VideoUiState): Drawable? {
    val context = LocalContext.current
    val url = state.details?.thumbnailUrl?.takeIf { state.audioOnly }
    val file = rememberFileThumbnail(state.downloaded?.uri?.takeIf { state.audioOnly })
    val online by produceState<Drawable?>(null, url) {
        value = url?.let { SingletonImageLoader.get(context).execute(ImageRequest.Builder(context).data(it).build()) }
            ?.image?.asDrawable(context.resources)
    }
    return online ?: file?.toDrawable(context.resources)
}

/** La foto de un video del teléfono ([uri]); null mientras carga, si falla o si no hay. */
@Composable
internal fun rememberFileThumbnail(uri: String?): Bitmap? {
    val context = LocalContext.current
    val thumbnail by produceState<Bitmap?>(null, uri) { value = uri?.let { fileThumbnail(context, it) } }
    return thumbnail
}

/** La miniatura que hace Android; en 9 o menos, o si falla, no hay. */
private suspend fun fileThumbnail(context: Context, uri: String): Bitmap? = withContext(Dispatchers.IO) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return@withContext null
    try {
        context.contentResolver.loadThumbnail(uri.toUri(), Size(THUMB_PX, THUMB_PX), null)
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }
}

private const val THUMB_PX = 480
