package dev.angel.sonora.core.domain.repository

import dev.angel.sonora.core.domain.model.QuickAccessItem
import dev.angel.sonora.core.domain.model.QuickAccessTarget
import kotlinx.coroutines.flow.Flow

/** "Acceso rápido" de Inicio (ADR 0031): lo fijado y lo que más se escucha. */
interface QuickAccessRepository {
    fun observe(): Flow<List<QuickAccessItem>>

    suspend fun setPinned(target: QuickAccessTarget, pinned: Boolean)

    /** No vuelve a salir en Acceso rápido (se fija o se escucha y sigue sin salir; quitarlo es para siempre). */
    suspend fun hide(target: QuickAccessTarget)

    /**
     * Deslizar para actualizar en Inicio: otra selección de tus artistas y mixes (lo fijado y lo que más escuchas se
     * quedan; el resto rota entre lo que también es de tu gusto).
     */
    fun reshuffle()
}
