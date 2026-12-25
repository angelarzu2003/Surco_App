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
import androidx.core.graphics.scale
import androidx.core.net.toUri
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Un archivo de texto dentro del paquete del reporte. */
data class PackedFile(val name: String, val text: String)

/** Lo que lleva el correo; [marks] son posiciones de 0 a 1 sobre la [screenshot]. */
data class ReportMail(
    val code: String,
    val subject: String,
    val body: String,
    /** Lo que va dentro del paquete: el resumen (`LEEME.txt`) y, según el caso, el cierre, el registro y lo técnico. */
    val files: List<PackedFile>,
    val screenshot: Uri? = null,
    val marks: List<Offset> = emptyList(),
)

/**
 * Arma el correo del reporte: el texto legible, un solo paquete comprimido (`surco-SR-….zip`) y la captura con las marcas
 * dibujadas encima, aparte para que se vea en el mismo correo. Antes iban hasta cuatro archivos sueltos y el registro
 * solo ya pesaba 2 MB; comprimido queda en menos de la décima parte. Los archivos van en la caché que comparte el
 * FileProvider de la app ("shared/"), y solo la app de correo que se elija los puede leer.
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
            add(File(folder, packageName(mail)).apply { outputStream().use { pack(mail.files, it) } })
            mail.screenshot?.let { screenshotFile(context, it, mail.marks, File(folder, "captura-${mail.code}.png")) }?.let(::add)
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
        }
        return send
    }

    fun packageName(mail: ReportMail): String = "surco-${mail.code}.zip"

    /** Los textos en un .zip, en el orden en que conviene leerlos. */
    fun pack(files: List<PackedFile>, out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            files.forEach { file ->
                zip.putNextEntry(ZipEntry(file.name))
                zip.write(file.text.toByteArray())
                zip.closeEntry()
            }
        }
    }

    /** La captura es una ayuda: si ya no se puede leer (se borró, permiso vencido), el reporte sale sin ella. */
    private fun screenshotFile(context: Context, source: Uri, marks: List<Offset>, out: File): File? = try {
        markedScreenshot(context, source, marks, out)
    } catch (
        // La imagen la presta otra app (la galería, la nube…) y puede fallar de muchas formas.
        @Suppress("TooGenericExceptionCaught") _: Exception,
    ) {
        out.delete()
        null
    }

    /**
     * El correo dirigido a cada app de correo (Gmail, Outlook…) que acepta varios adjuntos: así el selector ofrece solo
     * esas y no WhatsApp o Drive. Antes se usaba `selector = mailto:`, pero en Android 17 (probado en un Vivo) el
     * selector lo ignoraba y salía "Ninguna aplicación puede realizar esta acción" aunque Gmail estuviera instalado.
     * En Android 11+ las apps de correo se ven gracias al `<queries>` del manifiesto.
     */
    fun mailApps(context: Context, email: Intent): List<Intent> {
        val packages = context.packageManager
        val mail = packages.queryIntentActivities(Intent(Intent.ACTION_SENDTO, "mailto:".toUri()), 0)
            .map { it.activityInfo.packageName }
            .distinct()
        // Una app que abre "mailto:" pero no recibe adjuntos (p. ej. una de pagos) no sirve.
        return mail.map { Intent(email).setPackage(it) }.filter { packages.queryIntentActivities(it, 0).isNotEmpty() }
    }

    /** El selector con solo las apps de correo; si hay una sola, se abre directo. null si no hay ninguna. */
    fun mailChooser(apps: List<Intent>, title: String): Intent? = when (apps.size) {
        0 -> null
        1 -> apps.first()
        else -> Intent.createChooser(apps.first(), title).putExtra(Intent.EXTRA_INITIAL_INTENTS, apps.drop(1).toTypedArray())
    }

    /** Lo mismo sin limitarse a apps de correo; la dirección va en el texto, porque WhatsApp o Drive no la leen. */
    fun shareFallback(email: Intent): Intent = Intent(email).apply {
        selector = null
        type = "*/*"
        putExtra(Intent.EXTRA_TEXT, "Para: $ADDRESS\n\n" + email.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
    }

    /** La captura achicada, con un círculo rojo en cada lugar que se tocó. */
    private fun markedScreenshot(context: Context, source: Uri, marks: List<Offset>, out: File): File? {
        val original = decode(context, source) ?: return null
        val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(original.width, original.height))
        // Una captura larguísima y muy angosta daría 0 de ancho.
        val bitmap = original.scale((original.width * scale).toInt().coerceAtLeast(1), (original.height * scale).toInt().coerceAtLeast(1))
            .copy(Bitmap.Config.ARGB_8888, true)
        val side = minOf(bitmap.width, bitmap.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.RED
            style = Paint.Style.STROKE
            strokeWidth = side * MARK_STROKE_SHARE
        }
        val canvas = Canvas(bitmap)
        marks.forEach { canvas.drawCircle(it.x * bitmap.width, it.y * bitmap.height, side * MARK_RADIUS_SHARE, paint) }
        // Con el teléfono lleno no lanza nada: solo dice que no pudo.
        if (!out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }) throw IOException("Captura incompleta")
        return out
    }

    /** Ya achicada al leerla: una foto de 100 megapíxeles entera ocupa 400 MB y cerraba la app. */
    private fun decode(context: Context, source: Uri): Bitmap? {
        val resolver = context.contentResolver
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, options) }
        options.inSampleSize = sampleSize(options.outWidth, options.outHeight)
        options.inJustDecodeBounds = false
        return resolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    /** La mayor potencia de 2 que todavía deja el lado largo en [MAX_SIDE] o más. */
    internal fun sampleSize(width: Int, height: Int): Int {
        var sample = 1
        while (maxOf(width, height) / (sample * 2) >= MAX_SIDE) sample *= 2
        return sample
    }

    private const val PNG_QUALITY = 100
}
