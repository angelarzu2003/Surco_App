package dev.angel.sonora.feature.library

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.navArgument
import dev.angel.sonora.core.domain.model.PlaylistId
import dev.angel.sonora.core.ui.navigation.openScreen
import dev.angel.sonora.core.ui.navigation.screen

const val LIBRARY_ROUTE = "library"

enum class CollectionType { ALBUM, ARTIST, GENRE, FOLDER, LIKED }

internal object CollectionArgs {
    const val TYPE = "type"
    const val VALUE = "value"
    const val PATTERN = "collection/{$TYPE}?$VALUE={$VALUE}"
}

fun NavController.navigateToCollection(type: CollectionType, value: String? = null) {
    val query = value?.let { "?${CollectionArgs.VALUE}=${Uri.encode(it)}" }.orEmpty()
    openScreen("collection/${type.name}$query")
}

fun NavController.navigateToAlbum(albumId: Long) = navigateToCollection(CollectionType.ALBUM, albumId.toString())

fun NavController.navigateToArtist(name: String) = navigateToCollection(CollectionType.ARTIST, name)

/** [downloads]: lo que enseña la pestaña "Descargas" (la pone la app, que conoce las descargas). */
fun NavGraphBuilder.libraryScreens(
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlaylist: (PlaylistId) -> Unit,
    onOpenCollection: (CollectionType, String?) -> Unit,
    onImportLink: () -> Unit,
    onImportFile: (String) -> Unit,
    onBack: () -> Unit,
    onChooseFolders: () -> Unit,
    downloads: @Composable () -> Unit,
) {
    screen(LIBRARY_ROUTE) {
        LibraryRoute(
            onOpenSearch,
            onOpenSettings,
            onOpenPlaylist,
            onOpenCollection,
            onImportLink,
            onImportFile,
            onChooseFolders,
            downloads,
        )
    }
    screen(
        route = CollectionArgs.PATTERN,
        arguments = listOf(
            navArgument(CollectionArgs.TYPE) { type = NavType.StringType },
            navArgument(CollectionArgs.VALUE) {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
        ),
    ) {
        CollectionRoute(onBack = onBack, onOpenAlbum = { onOpenCollection(CollectionType.ALBUM, it.toString()) })
    }
}
