package dev.angel.sonora.core.ui.share

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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

/** Lo que se quiere compartir: una canción o una lista con su nombre. */
sealed interface ShareRequest {
    data class Song(val track: Track) : ShareRequest

    data class Playlist(val name: String, val tracks: List<Track>) : ShareRequest
}

/** Quien pide compartir; [ShareMusicHost] pregunta con quién antes de abrir "Compartir" de Android. */
fun interface ShareMusic {
    fun share(request: ShareRequest)
}

/** Sin [ShareMusicHost] (vistas previas, pruebas) se comparte directo para cualquier persona, como antes. */
val LocalShareMusic = staticCompositionLocalOf<ShareMusic?> { null }

/**
 * Antes de compartir pregunta con quién: con alguien que tiene Surco (un código de Surco, sin enlaces de YouTube; se abre
 * en Surco) o con cualquier persona (un enlace de YouTube Music por canción, que se abre en cualquier teléfono). La
 * pregunta vive aquí, arriba de todo, porque el menú desde el que se pide se cierra al tocar "Compartir".
 */
@Composable
fun ShareMusicHost(content: @Composable () -> Unit) {
    var pending by remember { mutableStateOf<ShareRequest?>(null) }
    val host = remember { ShareMusic { pending = it } }
    CompositionLocalProvider(LocalShareMusic provides host, content = content)
    pending?.let { request ->
        val context = LocalContext.current
        val resources = LocalResources.current
        val title = when (request) {
            is ShareRequest.Song -> stringResource(R.string.share_song)
            is ShareRequest.Playlist -> stringResource(R.string.share_playlist)
        }
        fun send(inSurco: Boolean) {
            pending = null
            context.shareText(shareTextFor(request, inSurco, resources), title)
        }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.share_who_title)) },
            text = {
                Column {
                    ShareChoice(Icons.Rounded.MusicNote, R.string.share_in_surco, R.string.share_in_surco_detail) { send(inSurco = true) }
                    ShareChoice(Icons.Rounded.Groups, R.string.share_anyone, R.string.share_anyone_detail) { send(inSurco = false) }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun ShareChoice(icon: ImageVector, label: Int, detail: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(stringResource(label), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun shareTextFor(request: ShareRequest, inSurco: Boolean, resources: Resources): String = when (request) {
    is ShareRequest.Song -> if (inSurco) {
        SharedMusic.surcoSongText(request.track, resources.getString(R.string.share_surco_hint_song))
    } else {
        SharedMusic.songText(request.track)
    }

    is ShareRequest.Playlist -> {
        val count = resources.getQuantityString(R.plurals.count_songs, request.tracks.size, request.tracks.size)
        val more = { n: Int -> resources.getQuantityString(R.plurals.share_more_songs, n, n) }
        if (inSurco) {
            SharedMusic.surcoPlaylistText(request.name, request.tracks, count, resources.getString(R.string.share_surco_hint_list), more)
        } else {
            SharedMusic.playlistText(request.name, request.tracks, count, more)
        }
    }
}

/** Compartir una canción: pregunta con quién ([ShareMusicHost]) y manda su texto. */
@Composable
fun rememberShareSong(): (Track) -> Unit {
    val host = LocalShareMusic.current
    val context = LocalContext.current
    val resources = LocalResources.current
    return { track ->
        host?.share(ShareRequest.Song(track))
            ?: context.shareText(shareTextFor(ShareRequest.Song(track), false, resources), resources.getString(R.string.share_song))
    }
}

/** Compartir una lista: pregunta con quién ([ShareMusicHost]); otro Surco la importa entera. */
@Composable
fun rememberSharePlaylist(): (String, List<Track>) -> Unit {
    val host = LocalShareMusic.current
    val context = LocalContext.current
    val resources = LocalResources.current
    return { name, tracks ->
        val request = ShareRequest.Playlist(name, tracks)
        host?.share(request) ?: context.shareText(shareTextFor(request, false, resources), resources.getString(R.string.share_playlist))
    }
}
