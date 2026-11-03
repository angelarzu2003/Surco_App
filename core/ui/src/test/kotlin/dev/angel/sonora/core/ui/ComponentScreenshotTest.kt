package dev.angel.sonora.core.ui

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.model.ThemeMode
import dev.angel.sonora.core.testing.testTrack
import dev.angel.sonora.core.ui.component.EmptyState
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SecondaryButton
import dev.angel.sonora.core.ui.component.SectionHeader
import dev.angel.sonora.core.ui.component.SkeletonTrackRow
import dev.angel.sonora.core.ui.component.SonoraTextField
import dev.angel.sonora.core.ui.component.TrackRow
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.GlassChip
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.theme.PastelPresets
import dev.angel.sonora.core.ui.theme.SonoraTheme
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Capturas de los componentes en los 4 temas (Oscuro, Claro, Rosa y "Tu color"). `recordRoborazziDebug` guarda las de
 * referencia en src/test/screenshots; `verifyRoborazziDebug` falla si alguno cambió de aspecto sin querer. Las pruebas
 * normales (`testDebugUnitTest`) solo comprueban que se dibujan.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "es-w411dp-h891dp-xxhdpi", sdk = [35])
class ComponentScreenshotTest {

    /** Como "Quitar animaciones" del teléfono: el esqueleto queda quieto y la captura no espera un latido infinito. */
    @Before
    fun noAnimations() {
        val resolver = ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver
        Settings.Global.putFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
    }

    @Test
    fun dark() = capture("oscuro", AppSettings(themeMode = ThemeMode.DARK))

    @Test
    fun light() = capture("claro", AppSettings(themeMode = ThemeMode.LIGHT))

    @Test
    fun pink() = capture("rosa", AppSettings(themeMode = ThemeMode.PINK))

    @Test
    fun customColor() =
        capture("tu-color", AppSettings(themeMode = ThemeMode.PINK, pastelPalette = PastelPresets.CUSTOM, customColor = CUSTOM_COLOR))

    private fun capture(name: String, settings: AppSettings) {
        captureRoboImage("src/test/screenshots/componentes-$name.png") {
            SonoraTheme(settings) { Gallery() }
        }
    }

    /** Una muestra de cada componente compartido, en sus estados principales. */
    @androidx.compose.runtime.Composable
    private fun Gallery() {
        Column(
            Modifier.background(MaterialTheme.colorScheme.background).padding(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionHeader("Botones")
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PrimaryButton(onClick = {}) { Text("Reproducir") }
                SecondaryButton(onClick = {}) { Text("Aleatorio") }
            }
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PrimaryButton(onClick = {}, enabled = false) { Text("Deshabilitado") }
                SecondaryButton(onClick = {}, enabled = false) { Text("Deshabilitado") }
            }
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidIconButton(Icons.Rounded.Search, "Buscar", onClick = {})
                GlassChip(selected = true, onClick = {}, label = "Canciones")
                GlassChip(selected = false, onClick = {}, label = "Álbumes")
            }
            SonoraTextField(value = "Mi lista", onValueChange = {
            }, label = { Text("Nombre") }, modifier = Modifier.padding(horizontal = 20.dp))
            GlassCard {
                TrackRow(testTrack(1, title = "Aftermath", artist = "Caravan Palace"), onClick = {}, onMoreClick = {}, isCurrent = true)
                TrackRow(testTrack(2, title = "Luz de neón", artist = "Faros"), onClick = {}, onMoreClick = {})
                SkeletonTrackRow()
            }
            EmptyState(
                icon = Icons.Rounded.Search,
                title = "Sin resultados",
                message = "Prueba con otro nombre.",
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    private companion object {
        const val CUSTOM_COLOR = 0xFF7FB3D5.toInt()
    }
}
