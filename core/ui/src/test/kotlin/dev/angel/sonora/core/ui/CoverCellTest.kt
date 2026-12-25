package dev.angel.sonora.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.ui.component.withTextBelow
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w411dp-h891dp-xxhdpi", sdk = [35])
class CoverCellTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `the corner of a cell does not cut the first letter of its last line`() {
        // La esquina más grande que se usa, con el texto más chico y más cerca del borde.
        val cover = RoundedCornerShape(Dimens.CardCorner)
        compose.setContent {
            SonoraTheme(AppSettings(themeMode = ThemeMode.LIGHT)) {
                Column(Modifier.background(MaterialTheme.colorScheme.background)) {
                    Cell(Modifier)
                    Cell(Modifier.clip(cover.withTextBelow()))
                    Cell(Modifier.clip(cover))
                }
            }
        }

        val (whole, inCell, sameCurve) = List(3) { textPixels(it) }
        assertArrayEquals(whole, inCell)
        assertFalse("con la misma curva abajo sí se corta: la prueba lo ve", whole.contentEquals(sameCurve))
    }

    /** Como las de "Acceso rápido" y las de los álbumes de un artista. */
    @Composable
    private fun Cell(modifier: Modifier) {
        Column(modifier.width(98.dp)) {
            Spacer(Modifier.size(98.dp))
            Text(LINE, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 2.dp))
        }
    }

    private fun textPixels(cell: Int): IntArray = compose.onAllNodesWithText(LINE)[cell].captureToImage().toPixelMap().buffer

    private companion object {
        const val LINE = "Hilal"
    }
}
