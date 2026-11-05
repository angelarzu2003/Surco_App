package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.model.QuickAccessItem
import dev.angel.sonora.core.domain.model.QuickAccessTarget
import kotlinx.coroutines.flow.Flow

/** "Acceso rápido" de Inicio (ADR 0031): lo fijado y lo que más se escucha. */
interface QuickAccessRepository {
    fun observe(): Flow<List<QuickAccessItem>>

    suspend fun setPinned(target: QuickAccessTarget, pinned: Boolean)
}
