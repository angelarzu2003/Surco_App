package dev.angel.sonora.core.data.problems

import org.junit.Assert.assertEquals
import org.junit.Test

class RedactionTest {

    /** El nombre de la canción lleva espacios: antes solo se ocultaba hasta el primero y el resto se mandaba. */
    @Test
    fun `a storage path is hidden whole, even with spaces, and what happened stays`() {
        val expected = mapOf(
            "/storage/emulated/0/Music/Mi canción (en vivo).mp3: open failed: ENOENT (No such file or directory)" to
                "<ruta>: open failed: ENOENT (No such file or directory)",
            "/storage/4BA6-190A/Mis cosas/a b.m4a (Permission denied)" to "<ruta> (Permission denied)",
            "/sdcard/Surco/datos/Lista de Ana.json" to "<ruta>",
            "no se pudo abrir \"/data/user/0/dev.angel.sonora/files/a b.txt\" ahora" to "no se pudo abrir \"<ruta>\" ahora",
            "/mnt/media_rw/4BA6-190A/x y.mp3: EACCES (Permission denied)" to "<ruta>: EACCES (Permission denied)",
        )
        expected.forEach { (text, clean) -> assertEquals(clean, Redaction.clean(text)) }
    }

    @Test
    fun `addresses keep only the server and content links are hidden`() {
        assertEquals(
            "HTTP 403 en https://rr1.googlevideo.com/… para content://<oculto>",
            Redaction.clean("HTTP 403 en https://rr1.googlevideo.com/videoplayback?sig=abc&pot=def para content://media/external/audio/12"),
        )
    }

    /** Vista en el emulador (23/12/2026): el fallo traía la dirección del teléfono en su red. */
    @Test
    fun `the phone's address never leaves, and times and versions stay`() {
        val expected = mapOf(
            "failed to connect to api.audius.co/104.18.2.7 (port 443) from /10.0.2.16 (port 41230) after 15000ms" to
                "failed to connect to api.audius.co/<ip> (port 443) from <ip> (port 41230) after 15000ms",
            "from /2806:2f0:9000::1f3a (port 5)" to "from <ip> (port 5)",
            "from /fe80::1%wlan0 (port 5)" to "from <ip> (port 5)",
            "to host/2606:4700:0:1:2:3:4:5 (port 443)" to "to host/<ip> (port 443)",
            "2026-12-23 12:34:56 Surco 3.0.0 (330)" to "2026-12-23 12:34:56 Surco 3.0.0 (330)",
        )
        expected.forEach { (text, clean) -> assertEquals(clean, Redaction.clean(text)) }
    }

    @Test
    fun `stack lines are left alone`() {
        val frame = "\tat dev.angel.sonora.Clase.metodo(/storage/algo.kt:12)"
        assertEquals("java.lang.Error\n$frame", Redaction.clean("java.lang.Error\n$frame"))
    }
}
