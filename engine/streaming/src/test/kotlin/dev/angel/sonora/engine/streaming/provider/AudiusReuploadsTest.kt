package dev.angel.sonora.engine.streaming.provider

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Títulos reales de la búsqueda de Audius del 05/12/2026. */
class AudiusReuploadsTest {

    @Test
    fun `videos and songs of another artist uploaded by someone else are reuploads`() {
        assertTrue(AudiusReuploads.isReupload("Bad Bunny  Tití Me Preguntó Official Video  Un Verano Sin Ti", "Roberto"))
        assertTrue(
            AudiusReuploads.isReupload("Ella Baila Sola - (Video Oficial) - Eslabon Armado y Peso Pluma - DEL Records 2023", "Francisco"),
        )
        assertTrue(AudiusReuploads.isReupload("Queen - Bohemian Rhapsody (with lyrics)", "chandra hidayat"))
        assertTrue(AudiusReuploads.isReupload("Queen - Bohemian Rhapsody Lyrics (320 kbps)", "Putrapetir"))
        assertTrue(AudiusReuploads.isReupload("KAROL G - Provenza (Official Video)_ca48oMV59LU", "Zafeer"))
        assertTrue(AudiusReuploads.isReupload("The Weeknd - Blinding Lights", "Panda Studio Music"))
    }

    @Test
    fun `remixes, covers and the uploader's own songs are not`() {
        assertFalse(AudiusReuploads.isReupload("Bad Bunny - Titi Me Pregunto (MVMA Dubstep Remix)", "MVMA"))
        assertFalse(AudiusReuploads.isReupload("Queen - Bohemian Rhapsody (fingerstyle cover)", "sean"))
        assertFalse(AudiusReuploads.isReupload("Karol G - Provenza (Justin Beatz Remix)", "Justin Beatz"))
        assertFalse(AudiusReuploads.isReupload("Night Drive", "Faros"))
        assertFalse(AudiusReuploads.isReupload("Faros - Night Drive", "Faros"))
        assertFalse(AudiusReuploads.isReupload("Night Drive - Faros", "Faros"))
    }
}
