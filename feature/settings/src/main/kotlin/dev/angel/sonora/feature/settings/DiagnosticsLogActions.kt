package dev.angel.sonora.feature.settings

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import dev.angel.sonora.core.ui.share.SaveToDownloads
import java.io.File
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

    fun saveToDownloads(context: Context, text: String): Boolean =
        SaveToDownloads.save(context, name(), "text/plain") { it.write(text.toByteArray()) }
}
