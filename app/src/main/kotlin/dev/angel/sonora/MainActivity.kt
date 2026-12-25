package dev.angel.sonora

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.domain.model.DeviceIntegrity
import dev.angel.sonora.core.domain.repository.UserDataFolder
import dev.angel.sonora.core.ui.actions.LocalPendingUpdate
import dev.angel.sonora.core.ui.actions.LocalReorderLocked
import dev.angel.sonora.core.ui.actions.LocalVideosEnabled
import dev.angel.sonora.core.ui.actions.PendingUpdate
import dev.angel.sonora.core.ui.performance.LocalEcoMode
import dev.angel.sonora.core.ui.performance.isLowEndDevice
import dev.angel.sonora.core.ui.share.ShareMusicHost
import dev.angel.sonora.core.ui.theme.SonoraTheme
import dev.angel.sonora.core.ui.theme.isAppInDarkTheme
import dev.angel.sonora.shortcuts.AppShortcut
import dev.angel.sonora.ui.SonoraAppUi
import dev.angel.sonora.ui.TamperedScreen
import dev.angel.sonora.ui.applyRefreshRate
import dev.angel.sonora.update.UpdateCheckWorker
import dev.angel.sonora.update.UpdateIntentToken
import dev.angel.sonora.widget.PlayerWidgetUpdater
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    @Inject lateinit var userData: UserDataFolder

    @Inject lateinit var widgetUpdater: PlayerWidgetUpdater

    @Inject lateinit var integrity: DeviceIntegrity
    private val lowEndDevice by lazy { isLowEndDevice(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Copia modificada o la de producción bajo un depurador (ADR 0041): solo el aviso y la descarga oficial.
        if (integrity.report.blocked) {
            setContent { TamperedScreen(onClose = ::finishAndRemoveTask) }
            return
        }
        // La app ya usa el reproductor: desde aquí el widget (si hay) sigue lo que suena.
        widgetUpdater.start()
        keepSplashUntilThemeIsKnown()
        enableEdgeToEdge()
        readFirst(savedInstanceState)
        // La app abre sin pedir nada: el acceso a la música se da eligiendo una carpeta en Biblioteca.
        viewModel.start()
        // Preguntarle a Android por los accesos del icono puede tardar: no en el hilo que dibuja.
        lifecycleScope.launch(Dispatchers.Default) {
            nullOnFault(ErrorCode.APP_BACKGROUND_TASK) { AppShortcut.publish(this@MainActivity) }
        }
        // Tapjacking: se ignoran los toques si otra app dibuja encima (p. ej. sobre DESCARGAR). Aplica a toda la UI.
        window.decorView.filterTouchesWhenObscured = true
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val dark = isAppInDarkTheme(settings)
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            LaunchedEffect(settings.refreshRateHz) { applyRefreshRate(settings.refreshRateHz) }
            // Versión nueva: Inicio muestra "Actualizar" aunque el cuadro se haya dejado para más tarde.
            val available by viewModel.update.collectAsStateWithLifecycle()
            val pendingUpdate = available?.version?.let { version ->
                remember(version) { PendingUpdate(version, viewModel::showUpdate) }
            }
            SonoraTheme(settings) {
                CompositionLocalProvider(
                    LocalReorderLocked provides settings.reorderLocked,
                    LocalVideosEnabled provides settings.hiddenVideos,
                    LocalEcoMode provides settings.performanceMode.ecoActive(lowEndDevice),
                    LocalPendingUpdate provides pendingUpdate,
                ) {
                    val shared by viewModel.sharedText.collectAsStateWithLifecycle()
                    val shortcut by viewModel.shortcut.collectAsStateWithLifecycle()
                    val update by viewModel.updatePrompt.collectAsStateWithLifecycle()
                    val updateProgress by viewModel.updateProgress.collectAsStateWithLifecycle()
                    // Compartir pregunta antes con quién (con Surco o con cualquiera): la pregunta vive aquí arriba.
                    ShareMusicHost {
                        SonoraAppUi(
                            sharedText = shared,
                            onSharedHandled = viewModel::onSharedHandled,
                            onShared = viewModel::onShared,
                            shortcut = shortcut,
                            onShortcutHandled = viewModel::onShortcutHandled,
                            update = update,
                            updateProgress = updateProgress,
                            onInstallUpdate = viewModel::installUpdate,
                            onPostponeUpdate = viewModel::postponeUpdate,
                        )
                    }
                }
            }
        }
    }

    /** Las carpetas elegidas no avisan cuando cambian: se revisan al volver a la app. */
    override fun onStart() {
        super.onStart()
        // Aquí y no al crearse: el aviso puede llegar después de que la app se abrió sola tras actualizarse.
        UpdateCheckWorker.clearUpdated(this)
        viewModel.onForeground()
    }

    /** Lo escuchado desde el último guardado llega a la carpeta Sonora aunque después cierren la app. */
    override fun onStop() {
        super.onStop()
        userData.saveSoon()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readShared(intent)
        readShortcut(intent)
        readUpdate(intent)
    }

    /**
     * Con qué se abrió la app, una sola vez. Al volver desde Recientes, o si Android la había cerrado y la rehace, llega de
     * nuevo el mismo enlace compartido: la lista se importaba otra vez.
     */
    private fun readFirst(saved: Bundle?) {
        if (saved != null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        readShared(intent)
        readShortcut(intent)
        readUpdate(intent)
    }

    /** Un acceso del icono: buscar, Me gusta, aleatorio o seguir donde ibas. Una sola vez, como lo compartido. */
    private fun readShortcut(intent: Intent?) {
        viewModel.onShortcut(AppShortcut.of(intent) ?: return)
        intent?.action = null
    }

    /** Tocar la notificación "Sonora X disponible": empieza a descargar e instalar. */
    private fun readUpdate(intent: Intent?) {
        if (intent?.action != UpdateCheckWorker.ACTION_UPDATE) return
        // Solo con la clave de la notificación real: otra app no puede disparar la descarga e instalación.
        if (UpdateIntentToken.consume(this, intent.getStringExtra(UpdateIntentToken.EXTRA))) viewModel.installUpdate()
        intent.action = null
    }

    /**
     * "Compartir → Sonora": el enlace de una lista llega como texto. Tocar un código de Surco (`surco://cancion/…` o
     * `surco://lista/…`, de "Compartir con alguien que tiene Surco") llega como enlace y se atiende igual.
     */
    private fun readShared(intent: Intent?) {
        val text = when {
            intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true -> intent.getStringExtra(Intent.EXTRA_TEXT)
            intent?.action == Intent.ACTION_VIEW && intent.data?.scheme == SURCO_SCHEME -> intent.dataString
            else -> return
        }
        text?.takeIf { it.isNotBlank() }?.let(viewModel::onShared)
        // Una sola vez: al rotar la pantalla no se vuelve a importar.
        intent.action = null
    }

    /**
     * No dibuja el primer cuadro (el sistema sigue mostrando su pantalla de inicio) hasta saber el tema guardado:
     * así quien usa Rosa no ve primero la app en oscuro. Con un límite, por si los ajustes tardan.
     */
    private fun keepSplashUntilThemeIsKnown() {
        val start = SystemClock.uptimeMillis()
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    val ready = viewModel.settingsLoaded.value || SystemClock.uptimeMillis() - start > MAX_SPLASH_WAIT_MS
                    if (ready) content.viewTreeObserver.removeOnPreDrawListener(this)
                    return ready
                }
            },
        )
    }

    private companion object {
        const val MAX_SPLASH_WAIT_MS = 1_500L
        const val SURCO_SCHEME = "surco"
    }
}
