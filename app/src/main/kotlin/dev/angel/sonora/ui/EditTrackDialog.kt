package dev.angel.sonora.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.SonoraDialog
import dev.angel.sonora.core.ui.component.SonoraTextField

/** "Editar datos…": título, artista y álbum a mano, para cuando nada reconoce bien la canción. */
@Composable
fun EditTrackDialog(track: Track, onDismiss: () -> Unit, onSaved: () -> Unit, viewModel: EditTrackViewModel = hiltViewModel()) {
    var title by rememberSaveable { mutableStateOf(track.title) }
    var artist by rememberSaveable { mutableStateOf(track.artist) }
    var album by rememberSaveable { mutableStateOf(track.album) }
    SonoraDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.edit_track_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(title, { title = it }, R.string.edit_track_name)
                Field(artist, { artist = it }, R.string.edit_track_artist)
                Field(album, { album = it }, R.string.edit_track_album)
            }
        },
        confirmButton = {
            TextButton(onClick = { viewModel.save(track, title, artist, album, onSaved) }, enabled = title.isNotBlank()) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun Field(value: String, onValueChange: (String) -> Unit, label: Int) {
    SonoraTextField(value, onValueChange, Modifier.fillMaxWidth(), label = { Text(stringResource(label)) }, singleLine = true)
}
