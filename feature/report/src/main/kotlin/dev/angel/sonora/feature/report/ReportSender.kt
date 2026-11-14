package dev.angel.sonora.feature.report

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.core.content.FileProvider
import java.io.File

/** Lo que lleva el correo; [marks] son posiciones de 0 a 1 sobre la [screenshot]. */
internal data class ReportMail(
    val code: String,
    val subject: String,
    val body: String,
    val diagnostics: String,
    val screenshot: Uri?,
    val marks: List<Offset>,
    /** El reporte del último cierre inesperado (va como archivo aparte). */
    val crash: String? = null,
)

/**
 * Arma el correo del reporte: el texto legible, la captura con las marcas dibujadas encima y el archivo técnico
 * (diagnostico-SR-….json). Los archivos van en la caché que comparte el FileProvider de la app ("shared/"), y solo la
 * app de correo que se elija los puede leer.
 */
internal object ReportSender {
    /** A dónde llegan los reportes (lo eligió el dueño de la app). */
    const val ADDRESS = "thomasbaker93846@gmail.com"

    private const val MARK_RADIUS_SHARE = 0.06f
    private const val MARK_STROKE_SHARE = 0.008f
    private const val MAX_SIDE = 1600

    fun intent(context: Context, mail: ReportMail): Intent {
        val folder = File(context.cacheDir, "shared/report").apply { mkdirs() }
        folder.listFiles()?.forEach { it.delete() }
        val files = buildList {
            add(File(folder, "diagnostico-${mail.code}.json").apply { writeText(mail.diagnostics) })
            mail.crash?.let { add(File(folder, "cierre-${mail.code}.txt").apply { writeText(it) }) }
            mail.screenshot?.let { markedScreenshot(context, it, mail.marks, File(folder, "captura-${mail.code}.png")) }?.let(::add)
        }
        val authority = "${context.packageName}.files"
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, authority, it) })
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "message/rfc822"
            putExtra(Intent.EXTRA_EMAIL, arrayOf(ADDRESS))
            putExtra(Intent.EXTRA_SUBJECT, mail.subject)
            putExtra(Intent.EXTRA_TEXT, mail.body)
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            // Sin esto Gmail no puede leer los adjuntos.
            clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            // Solo apps de correo (Gmail, Outlook…): sin esto se ofrecían también WhatsApp o Drive.
            selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        }
        return send
    }

    /** Si hay alguna app de correo (Gmail, Outlook…); en Android 11+ hace falta el <queries> del manifiesto. */
    fun hasEmailApp(context: Context): Boolean =
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), 0).isNotEmpty()

    /** Lo mismo sin limitarse a apps de correo; la dirección va en el texto, porque WhatsApp o Drive no la leen. */
    fun shareFallback(email: Intent): Intent = Intent(email).apply {
        selector = null
        type = "*/*"
        putExtra(Intent.EXTRA_TEXT, "Para: $ADDRESS\n\n" + email.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
    }

    /** La captura achicada, con un círculo rojo en cada lugar que se tocó. */
    private fun markedScreenshot(context: Context, source: Uri, marks: List<Offset>, out: File): File? {
        val original = context.contentResolver.openInputStream(source)?.use(BitmapFactory::decodeStream) ?: return null
        val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(original.width, original.height))
        val bitmap = Bitmap.createScaledBitmap(original, (original.width * scale).toInt(), (original.height * scale).toInt(), true)
            .copy(Bitmap.Config.ARGB_8888, true)
        val side = minOf(bitmap.width, bitmap.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.RED
            style = Paint.Style.STROKE
            strokeWidth = side * MARK_STROKE_SHARE
        }
        val canvas = Canvas(bitmap)
        marks.forEach { canvas.drawCircle(it.x * bitmap.width, it.y * bitmap.height, side * MARK_RADIUS_SHARE, paint) }
        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
        return out
    }

    private const val PNG_QUALITY = 100
}
