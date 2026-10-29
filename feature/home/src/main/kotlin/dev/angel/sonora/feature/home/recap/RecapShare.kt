package dev.angel.sonora.feature.home.recap

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Comparte la tarjeta como PNG. El archivo queda en la caché (carpeta `shared/`, la única que expone el FileProvider,
 * que no es exportado: solo la app elegida recibe permiso de lectura de esta imagen).
 */
internal suspend fun shareRecapImage(context: Context, image: ImageBitmap, chooserTitle: String) {
    val file = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, SHARED_FOLDER).apply { mkdirs() }
        File(folder, FILE_NAME).also { out ->
            out.outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
        }
    }
    val uri = FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    // Como ClipData también: así el permiso de lectura llega al selector (para la vista previa), no solo a la app elegida.
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** Debe coincidir con el `<provider>` del manifiesto de la app y con `res/xml/shared_paths.xml`. */
private const val AUTHORITY_SUFFIX = ".files"
private const val SHARED_FOLDER = "shared"
private const val FILE_NAME = "sonora-resumen.png"

/** PNG no tiene pérdida: el valor se ignora, pero la API lo pide. */
private const val PNG_QUALITY = 100
