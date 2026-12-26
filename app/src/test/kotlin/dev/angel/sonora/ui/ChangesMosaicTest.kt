package dev.angel.sonora.ui

import dev.angel.sonora.update.Change
import org.junit.Assert.assertEquals
import org.junit.Test

class ChangesMosaicTest {

    @Test
    fun `rows alternate one and two tiles and nothing is left alone in a half`() {
        assertEquals(emptyList<IntRange>(), mosaicRows(0))
        assertEquals(listOf(0..0, 1..1), mosaicRows(2))
        assertEquals(listOf(0..0, 1..2), mosaicRows(3))
        assertEquals(listOf(0..0, 1..2, 3..3, 4..5, 6..6, 7..7), mosaicRows(8))
    }

    @Test
    fun `the picture comes from the title before the text`() {
        val tour = Change("Recorrido de lo nuevo", "Un paseo por el widget y las letras.")

        assertEquals(ChangePicture.TOUR, ChangePicture.of(tour))
        assertEquals(ChangePicture.YEAR, ChangePicture.of(Change("Tu año en Surco", "Tus artistas.")))
        assertEquals(ChangePicture.DOWNLOAD, ChangePicture.of(Change(null, "Un botón para descargar de un toque.")))
        assertEquals(ChangePicture.BETTER, ChangePicture.of(Change("Mejorar calidad", "Elige cuáles bajar.")))
        assertEquals(ChangePicture.HEADPHONES, ChangePicture.of(Change("Tus audífonos a su máxima calidad", "Pide LDAC.")))
        assertEquals(ChangePicture.SOUND, ChangePicture.of(Change("La calidad a la vista", "Debajo de la línea.")))
    }

    @Test
    fun `an unknown change still gets a picture`() {
        assertEquals(ChangePicture.SONG, ChangePicture.of(Change(null, "Algo que hoy no existe.")))
        // "ia" solo como palabra: no dentro de "historial" ni "copia".
        assertEquals(ChangePicture.SONG, ChangePicture.of(Change(null, "Copia del historial.")))
    }
}
