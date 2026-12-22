package dev.angel.sonora.feature.home

import androidx.compose.ui.graphics.Color
import dev.angel.sonora.core.ui.theme.PastelColors
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumeColorsTest {

    @Test
    fun `white text can be read over any artwork color`() {
        val seeds = listOf(Color.White, Color.Black, Color.Yellow, Color(0xFFF6C9DC), Color(0xFF3A3A4A), Color.Cyan, Color(0xFFB8452E))
        seeds.forEach { seed ->
            val colors = ResumeColors.from(seed)
            assertTrue("arriba $seed", PastelColors.contrast(Color.White, colors.top) >= 6f)
            assertTrue("abajo $seed", PastelColors.contrast(Color.White, colors.bottom) >= 6f)
        }
    }
}
