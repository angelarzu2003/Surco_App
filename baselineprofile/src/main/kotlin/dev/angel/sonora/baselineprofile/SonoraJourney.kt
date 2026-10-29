package dev.angel.sonora.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

internal const val PACKAGE = "dev.angel.sonora"
private const val WAIT_MS = 15_000L

/** Sin pedir permisos en pantalla: la biblioteca necesita leer la música. */
internal fun MacrobenchmarkScope.grantPermissions() {
    listOf("android.permission.READ_MEDIA_AUDIO", "android.permission.POST_NOTIFICATIONS").forEach {
        device.executeShellCommand("pm grant $PACKAGE $it")
    }
}

/** Espera a que Inicio muestre algo (en español o en inglés). */
internal fun MacrobenchmarkScope.waitForHome() {
    device.wait(Until.hasObject(By.text(Pattern.compile("Energize|Energía|Relax"))), WAIT_MS)
}

/** Lo que más se usa: desplazar Inicio, abrir Biblioteca, Descargas y Ajustes, y volver. */
internal fun MacrobenchmarkScope.browse() {
    waitForHome()
    device.findObject(By.scrollable(true))?.let { list ->
        list.setGestureMargin(device.displayWidth / GESTURE_MARGIN_DIVISOR)
        list.fling(Direction.DOWN)
        device.waitForIdle()
        list.fling(Direction.UP)
    }
    listOf("Library|Biblioteca", "Downloads|Descargas", "Explore|Explorar", "Home|Inicio").forEach { tab ->
        device.findObject(By.text(Pattern.compile(tab)))?.click()
        device.waitForIdle()
    }
}

/**
 * Subpantallas: un género de Explorar, las pestañas de Biblioteca, Búsqueda y Ajustes. Sin esto su código corre
 * interpretado la primera vez que se abren y la transición se traba (en el emulador, ~110 ms en armar una lista).
 */
internal fun MacrobenchmarkScope.openSubscreens() {
    tap("Explore|Explorar")
    tap("Electronic|Electrónica")
    device.wait(Until.hasObject(By.text(Pattern.compile("Audius|Jamendo|YouTube"))), WAIT_MS)
    device.pressBack()
    device.waitForIdle()
    tap("Library|Biblioteca")
    listOf("Songs|Canciones", "Albums|Álbumes", "Artists|Artistas", "Playlists|Listas").forEach(::tap)
    tapDescription("Search|Buscar")
    runCatching { device.wait(Until.findObject(By.clazz("android.widget.EditText")), TAP_WAIT_MS)?.text = "a" }
    device.waitForIdle()
    device.pressBack()
    device.pressBack()
    device.waitForIdle()
    tapDescription("Settings|Ajustes")
    runCatching { device.wait(Until.findObject(By.scrollable(true)), TAP_WAIT_MS)?.fling(Direction.DOWN) }
    device.waitForIdle()
    device.pressBack()
    device.waitForIdle()
    tap("Home|Inicio")
}

private fun MacrobenchmarkScope.tap(text: String) = tapWhenReady(By.text(Pattern.compile(text)))

private fun MacrobenchmarkScope.tapDescription(description: String) = tapWhenReady(By.desc(Pattern.compile(description)))

/** Durante la transición la pantalla se recompone y el nodo encontrado puede quedar viejo: se espera y se reintenta. */
private fun MacrobenchmarkScope.tapWhenReady(selector: BySelector) {
    repeat(TAP_ATTEMPTS) {
        try {
            device.wait(Until.findObject(selector), TAP_WAIT_MS)?.click()
            device.waitForIdle()
            return
        } catch (_: StaleObjectException) {
            device.waitForIdle()
        }
    }
}

private const val TAP_ATTEMPTS = 3
private const val TAP_WAIT_MS = 5_000L
private const val GESTURE_MARGIN_DIVISOR = 5
