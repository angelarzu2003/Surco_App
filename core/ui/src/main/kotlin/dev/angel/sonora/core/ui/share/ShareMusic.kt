package dev.angel.sonora.core.ui.share

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import dev.angel.sonora.core.domain.model.SharedMusic
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R

/** Abre "Compartir" de Android con [text] (WhatsApp, Telegram, copiar…). */
fun Context.shareText(text: String, chooserTitle: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    try {
        startActivity(Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (
        // Sin ninguna app para compartir (casi imposible): no pasa nada.
        @Suppress("SwallowedException") _: ActivityNotFoundException,
    ) {
        Unit
    }
}

/** Compartir una canción: su nombre, su artista y su enlace de YouTube Music ([SharedMusic]). */
@Composable
fun rememberShareSong(): (Track) -> Unit {
    val context = LocalContext.current
    val title = LocalResources.current.getString(R.string.share_song)
    return { track -> context.shareText(SharedMusic.songText(track), title) }
}

/** Compartir una lista: su nombre y cada canción con su enlace; otro Surco la importa entera ([SharedMusic]). */
@Composable
fun rememberSharePlaylist(): (String, List<Track>) -> Unit {
    val context = LocalContext.current
    val resources = LocalResources.current
    return { name, tracks ->
        val text = SharedMusic.playlistText(
            name,
            tracks,
            resources.getQuantityString(R.plurals.count_songs, tracks.size, tracks.size),
        ) { more -> resources.getQuantityString(R.plurals.share_more_songs, more, more) }
        context.shareText(text, resources.getString(R.string.share_playlist))
    }
}
