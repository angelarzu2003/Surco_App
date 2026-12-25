package dev.angel.sonora.feature.settings

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.angel.sonora.core.domain.diagnostics.screenScope
import dev.angel.sonora.core.domain.recommendation.IaModels
import dev.angel.sonora.core.domain.recommendation.IaModelsState
import dev.angel.sonora.core.domain.recommendation.IaRarity
import dev.angel.sonora.core.domain.recommendation.IaVariant
import dev.angel.sonora.core.domain.recommendation.RecommendationAlgorithm
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow

/** Ajustes → Algoritmo de recomendación (ADR 0035): elegir, bajar, actualizar o borrar un modelo de IA. */
@HiltViewModel
class IaAlgorithmViewModel @Inject constructor(private val models: IaModels) : ViewModel(screenScope()) {
    val state: StateFlow<IaModelsState> = models.state

    init {
        models.refresh()
    }

    fun choose(algorithm: RecommendationAlgorithm) = models.choose(algorithm)

    fun download(variant: IaVariant) = models.download(variant)

    fun cancel() = models.cancelDownload()

    fun setWifiOnly(wifiOnly: Boolean) = models.setWifiOnly(wifiOnly)

    fun remove(variant: IaVariant) = models.remove(variant)

    fun setRarity(rarity: IaRarity) = models.setRarity(rarity)
}
