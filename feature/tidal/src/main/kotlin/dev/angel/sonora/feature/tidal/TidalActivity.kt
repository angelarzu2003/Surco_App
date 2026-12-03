package dev.angel.sonora.feature.tidal

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import dev.angel.sonora.core.domain.model.AppSettings
import dev.angel.sonora.core.domain.repository.SettingsRepository
import dev.angel.sonora.core.ui.theme.SonoraTheme
import dev.angel.sonora.core.ui.theme.isAppInDarkTheme
import javax.inject.Inject

/** "Tu suscripción de TIDAL". Pantalla propia: recibe el regreso del navegador sin tocar la navegación de Surco. */
@AndroidEntryPoint
class TidalActivity : ComponentActivity() {

    @Inject lateinit var settingsRepository: SettingsRepository

    private val viewModel: TidalViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val settings by settingsRepository.settings.collectAsStateWithLifecycle(AppSettings())
            val dark = isAppInDarkTheme(settings)
            DisposableEffect(dark) {
                val style = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                onDispose {}
            }
            SonoraTheme(settings) {
                Surface { TidalScreen(viewModel, onLogin = ::openLogin, onBack = ::finish) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.takeIf { it.scheme == SCHEME && it.host == HOST }?.query?.let(viewModel::finishLogin)
    }

    private fun openLogin() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, viewModel.startLogin().toUri()))
        } catch (_: ActivityNotFoundException) {
            // Sin navegador no hay forma segura de entrar.
            viewModel.finishLogin("")
        }
    }

    companion object {
        private const val SCHEME = "surco"
        private const val HOST = "tidal-login"

        fun open(context: Context) = context.startActivity(Intent(context, TidalActivity::class.java))
    }
}
