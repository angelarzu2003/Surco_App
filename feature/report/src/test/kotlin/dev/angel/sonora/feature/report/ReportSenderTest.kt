package dev.angel.sonora.feature.report

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ResolveInfo
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class ReportSenderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val packages = shadowOf(context.packageManager)

    // Como lo arma ReportSender.intent (que necesita el FileProvider de la app, que aquí no está).
    private val email = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "message/rfc822"
        putExtra(Intent.EXTRA_EMAIL, arrayOf(ReportSender.ADDRESS))
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(Uri.parse("content://x/diagnostico"), Uri.parse("content://x/cierre")))
    }

    private fun app(pkg: String) = ResolveInfo().apply {
        activityInfo = ActivityInfo().apply {
            packageName = pkg
            name = "$pkg.Compose"
        }
    }

    private fun opensMailto(vararg pkgs: String) =
        pkgs.forEach { packages.addResolveInfoForIntent(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), app(it)) }

    private fun takesAttachments(pkg: String) = packages.addResolveInfoForIntent(Intent(email).setPackage(pkg), app(pkg))

    @Test
    fun `a huge photo is read already reduced`() {
        assertEquals("captura del teléfono, tal cual", 1, ReportSender.sampleSize(1080, 2400))
        assertEquals(2, ReportSender.sampleSize(4000, 3000))
        assertEquals("108 megapíxeles", 4, ReportSender.sampleSize(12_000, 9_000))
        assertEquals("no es una imagen", 1, ReportSender.sampleSize(-1, -1))
    }

    @Test
    fun `everything goes in one small package, with the summary first`() {
        val log = "2026-12-23 10:00:00.000 [reproducción] canción: siguiente sola (youtube, 25 en cola)\n".repeat(20_000)
        val files = listOf(PackedFile("LEEME.txt", "Canción · ¿qué pasó?"), PackedFile("registro.txt", log))
        val out = ByteArrayOutputStream()

        ReportSender.pack(files, out)

        val read = ZipInputStream(out.toByteArray().inputStream()).use { zip ->
            generateSequence { zip.nextEntry }.map { PackedFile(it.name, zip.readBytes().decodeToString()) }.toList()
        }
        assertEquals(files, read)
        assertTrue("${out.size()} de ${log.length}", out.size() * 10 < log.length)
        assertEquals("surco-SR-1.zip", ReportSender.packageName(ReportMail("SR-1", "", "", files)))
    }

    @Test
    fun `only mail apps that take attachments are offered, each with the whole mail`() {
        opensMailto("com.google.android.gm", "com.mercadopago.wallet")
        takesAttachments("com.google.android.gm")
        val apps = ReportSender.mailApps(context, email)
        assertEquals(listOf("com.google.android.gm"), apps.map { it.`package` })
        val mail = apps.single()
        assertEquals(Intent.ACTION_SEND_MULTIPLE, mail.action)
        assertNull("sin el filtro que Android 17 ignoraba", mail.selector)
        assertEquals(2, mail.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)!!.size)
        assertTrue(ReportSender.ADDRESS in mail.getStringArrayExtra(Intent.EXTRA_EMAIL)!!)
    }

    @Test
    fun `one mail app opens directly and several go to the chooser`() {
        opensMailto("com.google.android.gm", "com.microsoft.office.outlook")
        takesAttachments("com.google.android.gm")
        takesAttachments("com.microsoft.office.outlook")
        val apps = ReportSender.mailApps(context, email)
        assertEquals("com.google.android.gm", ReportSender.mailChooser(apps.take(1), "Enviar")!!.`package`)
        val chooser = ReportSender.mailChooser(apps, "Enviar")!!
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertEquals(1, chooser.getParcelableArrayExtra(Intent.EXTRA_INITIAL_INTENTS, Intent::class.java)!!.size)
    }

    @Test
    fun `without mail apps there is no mail chooser`() {
        assertNull(ReportSender.mailChooser(ReportSender.mailApps(context, email), "Enviar"))
    }
}
