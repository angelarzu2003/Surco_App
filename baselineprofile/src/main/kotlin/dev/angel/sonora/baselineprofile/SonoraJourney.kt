package dev.angel.sonora.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.Until
import java.util.regex.Pattern

internal const val PACKAGE = "dev.angel.sonora.benchmark"
private const val WAIT_MS = 15_000L

/** Sin pedir permisos en pantalla: la biblioteca necesita leer la música. */
internal fun MacrobenchmarkScope.grantPermissions() {
    listOf("android.permission.READ_MEDIA_AUDIO", "android.permission.POST_NOTIFICATIONS").forEach {
        device.executeShellCommand("pm grant $PACKAGE $it")
    }
}

/** Espera a que Inicio muestre algo (en español o en inglés): sus secciones desde la 2.0.97. */
internal fun MacrobenchmarkScope.waitForHome() {
    device.wait(Until.hasObject(By.text(Pattern.compile("Selecciones rápidas|Quick picks|Acceso rápido|Speed dial"))), WAIT_MS)
}

/** Lo que más se usa: desplazar Inicio, abrir Biblioteca, Descargas y Ajustes, y volver. */
internal fun MacrobenchmarkScope.browse() {
    waitForHome()
    flingList(Direction.DOWN)
    flingList(Direction.UP)
    listOf("Library|Biblioteca", "Offline|Sin conexión", "Explore|Explorar", "Home|Inicio").forEach { tab ->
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

/**
 * Lo de la 2.0.118: reproducir desde Inicio, abrir y cerrar el reproductor (la portada viaja), pausar y volver a Inicio,
 * donde sale la tarjeta "Sigue donde te quedaste".
 */
internal fun MacrobenchmarkScope.playAndResume() {
    waitForHome()
    flingList(Direction.UP)
    tapDescription("Play all|Reproducir todo")
    device.wait(Until.hasObject(By.desc(Pattern.compile(PAUSE))), WAIT_MS)
    tapDescription(PAUSE)
    pressHome()
    startActivityAndWait()
    val card = By.text(Pattern.compile("Pick up where you left off|Sigue donde te quedaste"))
    device.wait(Until.hasObject(card), TAP_WAIT_MS)
    tapWhenReady(card)
    device.pressBack()
    device.waitForIdle()
    flingList(Direction.DOWN)
    flingList(Direction.UP)
}

/** La primera vez sale el recorrido y luego la oferta de recuperar un respaldo: se quitan para medir la app sin cuadros. */
internal fun MacrobenchmarkScope.dismissFirstRun() {
    device.wait(Until.findObject(By.text(Pattern.compile("Skip|Saltar"))), FIRST_RUN_WAIT_MS)?.click()
    device.wait(Until.findObject(By.text(Pattern.compile("Start fresh|Empezar de cero"))), FIRST_RUN_WAIT_MS)?.click()
    device.waitForIdle()
}

/** Ajustes → Rendimiento: elige el modo ([label] en inglés o español) y vuelve a Inicio. */
internal fun MacrobenchmarkScope.setPerformance(label: String) {
    tapDescription("Settings|Ajustes")
    val target = By.text(Pattern.compile(label))
    device.wait(Until.hasObject(By.scrollable(true)), TAP_WAIT_MS)
    // Ajustes se recompone mientras baja: se busca la lista otra vez en cada paso en vez de seguir un nodo viejo.
    repeat(SETTINGS_SCROLLS) {
        if (device.hasObject(target)) return@repeat
        try {
            device.findObject(By.scrollable(true))?.scroll(Direction.DOWN, SCROLL_PERCENT)
        } catch (_: StaleObjectException) {
            device.waitForIdle()
        }
    }
    tapWhenReady(target)
    device.pressBack()
    device.waitForIdle()
}

/** Biblioteca → Canciones. */
internal fun MacrobenchmarkScope.openSongs() {
    tap("Library|Biblioteca")
    tap("Songs|Canciones")
    device.wait(Until.hasObject(By.scrollable(true)), TAP_WAIT_MS)
}

/**
 * Desliza la lista principal (la más alta: en Biblioteca la fila de pestañas también se desplaza, de lado). Inicio se
 * recompone mientras carga y el nodo puede quedar viejo: se busca otra vez y se reintenta.
 */
internal fun MacrobenchmarkScope.flingList(direction: Direction) {
    repeat(TAP_ATTEMPTS) {
        try {
            val list = device.findObjects(By.scrollable(true)).maxByOrNull { it.visibleBounds.height() } ?: return
            list.setGestureMargin(device.displayWidth / GESTURE_MARGIN_DIVISOR)
            list.fling(direction)
            device.waitForIdle()
            return
        } catch (_: StaleObjectException) {
            device.waitForIdle()
        }
    }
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

private const val PAUSE = "Pause|Pausar"
private const val TAP_ATTEMPTS = 3
private const val SETTINGS_SCROLLS = 12
private const val SCROLL_PERCENT = 0.8f
private const val FIRST_RUN_WAIT_MS = 4_000L
private const val TAP_WAIT_MS = 5_000L
private const val GESTURE_MARGIN_DIVISOR = 5
