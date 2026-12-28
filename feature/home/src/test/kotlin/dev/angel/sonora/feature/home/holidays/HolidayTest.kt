package dev.angel.sonora.feature.home.holidays

import android.content.Context
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.actions.Messenger
import dev.angel.sonora.core.ui.season.SeasonalSnow
import dev.angel.sonora.core.ui.season.rememberSeasonalSnow
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "es")
class HolidayTest {

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `each card is only on its day`() {
        assertNull(Holiday.on(LocalDate.of(2026, 12, 24)))
        assertEquals(Holiday.CHRISTMAS, Holiday.on(LocalDate.of(2026, 12, 25)))
        assertNull("el 26 ya no felicita", Holiday.on(LocalDate.of(2026, 12, 26)))
        assertNull(Holiday.on(LocalDate.of(2026, 12, 31)))
        assertEquals(Holiday.NEW_YEAR, Holiday.on(LocalDate.of(2027, 1, 1)))
        assertNull("el 2 se quita", Holiday.on(LocalDate.of(2027, 1, 2)))
        assertNull("ni el año que viene", Holiday.on(LocalDate.of(2027, 12, 25)))
    }

    @Test
    fun `it snows from christmas to new year`() {
        assertFalse(SeasonalSnow.isSeason(LocalDate.of(2026, 12, 24)))
        listOf(25, 26, 31).forEach { day -> assertTrue("el $day", SeasonalSnow.isSeason(LocalDate.of(2026, 12, day))) }
        assertTrue(SeasonalSnow.isSeason(LocalDate.of(2027, 1, 1)))
        assertFalse(SeasonalSnow.isSeason(LocalDate.of(2027, 1, 2)))
        assertFalse(SeasonalSnow.isSeason(LocalDate.of(2027, 12, 25)))
    }

    @Test
    fun `the snow can be removed and brought back, and the choice is remembered`() {
        var undo: (suspend () -> Unit)? = null
        val messenger = object : Messenger {
            override fun show(message: String, actionLabel: String?, onAction: (suspend () -> Unit)?) {
                undo = onAction
            }
        }
        lateinit var snow: SeasonalSnow
        compose.setContent {
            snow = rememberSeasonalSnow()
            CompositionLocalProvider(LocalMessenger provides messenger) {
                Row { SnowButton(HolidayGreeting(card = null, snow = snow.wanted, onSnowWanted = snow::set)) }
            }
        }
        compose.onNodeWithContentDescription("Quitar nieve").performClick()
        compose.onNodeWithContentDescription("Quitar nieve").assertDoesNotExist()
        assertFalse(savedSnow())

        compose.runOnIdle { runBlocking { undo?.invoke() } }
        compose.onNodeWithContentDescription("Quitar nieve").assertIsDisplayed()
        assertTrue(savedSnow())
    }

    private fun savedSnow(): Boolean = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("felicitaciones", Context.MODE_PRIVATE)
        .getBoolean("nieve-2026", true)

    @Test
    fun `the day changes at midnight even with the app open`() {
        assertEquals(1_000L, Holiday.msToNextDay(LocalDateTime.of(2026, 12, 25, 23, 59, 59)))
        assertEquals(86_400_000L, Holiday.msToNextDay(LocalDateTime.of(2026, 12, 25, 0, 0)))
    }

    @Test
    fun `the christmas card plays its music or closes`() {
        val taps = mutableListOf<String>()
        compose.setContent { HolidayCard(Holiday.CHRISTMAS, onPlayMusic = { taps += "música" }, onClose = { taps += "cerrar" }) }
        compose.onNodeWithText("¡Feliz Navidad!").assertIsDisplayed()
        compose.onNodeWithText("Música navideña").performClick()
        compose.onNodeWithContentDescription("Cerrar").performClick()
        assertEquals(listOf("música", "cerrar"), taps)
    }

    @Test
    fun `the new year card looks for party music`() {
        var searched = ""
        val greeting = HolidayGreeting(Holiday.NEW_YEAR, snow = true)
        compose.setContent { greeting.slot { searched = it }?.invoke() }
        compose.onNodeWithText("¡Feliz año nuevo!").assertIsDisplayed()
        compose.onNodeWithText("Música para celebrar").performClick()
        assertEquals("música para fiesta de año nuevo", searched)
    }
}
