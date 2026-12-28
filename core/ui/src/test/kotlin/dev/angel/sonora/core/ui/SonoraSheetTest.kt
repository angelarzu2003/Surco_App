package dev.angel.sonora.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@OptIn(ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es-w411dp-h780dp-420dpi")
class SonoraSheetTest {

    @get:Rule
    val compose = createComposeRule()

    /** Llega un resultado o aparece una opción justo cuando la hoja termina de subir. */
    @Test
    fun `a sheet that grows while it settles still answers`() {
        lateinit var sheet: SheetState
        var rows by mutableIntStateOf(9)
        val touched = mutableListOf<Int>()
        compose.setContent {
            SonoraTheme {
                sheet = rememberModalBottomSheetState()
                SonoraSheet(onDismissRequest = {}, sheetState = sheet) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        repeat(rows) { row ->
                            Text("Fila $row", Modifier.fillMaxWidth().clickable { touched += row }.padding(20.dp))
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        assertEquals("empieza a medias", SheetValue.PartiallyExpanded, sheet.currentValue)

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("Fila 4").performTouchInput { swipeUp(startY = centerY, endY = centerY - 500f, durationMillis = 100) }
        compose.mainClock.advanceTimeBy(100)
        rows++
        // Lo que tarda una persona en leer y tocar.
        compose.mainClock.advanceTimeBy(1_000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        compose.onNodeWithText("Fila 1").performClick()
        assertEquals("abierta del todo", SheetValue.Expanded, sheet.currentValue)
        assertFalse("ya no se mueve", sheet.isAnimationRunning)
        assertEquals("responde", listOf(1), touched)
    }
}
