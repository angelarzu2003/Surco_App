package dev.angel.sonora.core.ui.navigation

import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.NavHostController

/**
 * Abre [route] salvo que ya sea la pantalla de arriba: con dos toques seguidos en la misma canción, lista o artista se
 * abrían dos pantallas iguales y había que volver dos veces. `launchSingleTop` no sirve aquí: de un artista a otro
 * parecido cambiaría la pantalla en vez de abrir la nueva encima.
 */
fun NavController.openScreen(route: String) {
    if (openedRoute() == route) return
    navigate(route)
    currentBackStackEntry?.takeIf { it.lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED) }
        ?.savedStateHandle?.set(OPENED_ROUTE, route)
}

private fun NavController.openedRoute(): String? = currentBackStackEntry
    ?.takeIf { it.lifecycle.currentState.isAtLeast(Lifecycle.State.CREATED) }
    ?.savedStateHandle?.get<String>(OPENED_ROUTE)

/**
 * Volver una sola vez por pantalla. Mientras una pantalla se va todavía recibe toques: el segundo toque en la flecha
 * sacaba también la de abajo y, si era la primera, la app quedaba en blanco. Lo mismo al borrar una lista, que pide
 * volver por el botón y porque la lista ya no existe.
 */
class BackOnce(private val navController: NavHostController) : () -> Unit {
    private var leaving: String? = null

    override fun invoke() {
        val current = navController.currentBackStackEntry ?: return
        if (navController.previousBackStackEntry == null) return
        if (navController.visibleEntries.value.any { it.id == leaving }) return
        leaving = current.id
        navController.popBackStack()
    }
}

private const val OPENED_ROUTE = "surco:ruta"
