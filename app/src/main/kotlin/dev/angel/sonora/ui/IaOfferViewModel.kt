package dev.angel.sonora.ui

import android.content.Context
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.angel.sonora.R
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.recommendation.RecommendationAlgorithm
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.update.IaModelManager
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * La IA de recomendaciones es opcional (ADR 0035): se ofrece al actualizar ("Descargar con modelo ligero") y, una sola
 * vez, al abrir la primera versión que la trae. Lo elegido al actualizar se hace al abrir la versión nueva.
 */
@HiltViewModel
class IaOfferViewModel @Inject constructor(@ApplicationContext context: Context, private val models: IaModelManager) :
    ViewModel(screenScope()) {

    private val _offer = MutableStateFlow(false)

    /** Mostrar el cuadro "Recomendaciones con IA" (una vez, solo a quien actualizó y no eligió nada). */
    val offer: StateFlow<Boolean> = _offer.asStateFlow()

    init {
        models.applyAfterUpdate()
        // Al abrir la app, junto con el aviso de versión nueva: los modelos que ya tiene se actualizan solos.
        models.autoUpdate()
        _offer.value = models.shouldOffer() && wasUpdated(context)
    }

    /** En el cuadro de actualización: ofrecer también "Descargar con modelo ligero" (si todavía no tiene IA). */
    val offerWithUpdate: Boolean
        get() = models.state.value.algorithm == RecommendationAlgorithm.CURRENT && models.state.value.installed.isEmpty()

    fun updateWithLight() = models.chooseLightAfterUpdate()

    fun accept() {
        models.markOffered()
        models.choose(RecommendationAlgorithm.IA_LIGHT)
        _offer.value = false
    }

    fun decline() {
        models.markOffered()
        _offer.value = false
    }

    /** Se instaló desde cero: ahí no se pregunta (se ve en Ajustes); solo al pasar de una versión sin IA. */
    private fun wasUpdated(context: Context): Boolean = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        info.lastUpdateTime > info.firstInstallTime
    }.getOrDefault(false)
}

/** "Recomendaciones con IA": bajar el modelo ligero (con Wi-Fi) o dejarlo para después (queda en Ajustes). */
@Composable
internal fun IaOfferDialog(viewModel: IaOfferViewModel = hiltViewModel()) {
    val offer by viewModel.offer.collectAsStateWithLifecycle()
    if (!offer) return
    SonoraDialog(
        onDismissRequest = viewModel::decline,
        title = { Text(stringResource(R.string.ia_offer_title)) },
        text = { Text(stringResource(R.string.ia_offer_message)) },
        confirmButton = { TextButton(onClick = viewModel::accept) { Text(stringResource(R.string.ia_offer_download)) } },
        dismissButton = { TextButton(onClick = viewModel::decline) { Text(stringResource(R.string.ia_offer_later)) } },
    )
}
