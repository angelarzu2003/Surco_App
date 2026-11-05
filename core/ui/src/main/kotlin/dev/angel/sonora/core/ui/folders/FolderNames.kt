package dev.angel.sonora.core.ui.folders

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.angel.sonora.core.ui.R

/** Los nombres que Android pone en inglés, en el idioma de la app; "Music/Discos" se traduce por partes. */
@Composable
fun friendlyFolderName(name: String): String = name.split('/').filter { it.isNotEmpty() }.map { part ->
    when (part.lowercase()) {
        "music" -> stringResource(R.string.folder_name_music)
        "download", "downloads" -> stringResource(R.string.folder_name_download)
        "recordings" -> stringResource(R.string.folder_name_recordings)
        "podcasts" -> stringResource(R.string.folder_name_podcasts)
        "audiobooks" -> stringResource(R.string.folder_name_audiobooks)
        else -> part
    }
}.joinToString(" / ")
