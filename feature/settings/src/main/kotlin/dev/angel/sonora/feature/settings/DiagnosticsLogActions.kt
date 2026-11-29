package dev.angel.sonora.feature.settings

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Sacar el registro de diagnóstico del teléfono: compartirlo (correo, WhatsApp…) o dejarlo en Descargas. */
internal object DiagnosticsLogActions {

    private fun name(): String = "surco-registro-" + SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.ROOT).format(Date()) + ".txt"

    /** Por la caché que comparte el FileProvider de la app ("shared/"), como los reportes. */
    fun share(context: Context, text: String): Intent {
        val folder = File(context.cacheDir, "shared/registro").apply { mkdirs() }
        folder.listFiles()?.forEach { it.delete() }
        val file = File(folder, name()).apply { writeText(text) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Registro de diagnóstico de Surco")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(send, null)
    }

    /** En Descargas: con MediaStore desde Android 10 (sin permisos); antes, directo a la carpeta. */
    fun saveToDownloads(context: Context, text: String): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name())
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Sin lugar")
            context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } ?: throw IOException("Sin archivo")
        } else {
            @Suppress("DEPRECATION")
            val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
            File(folder, name()).writeText(text)
        }
        true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
