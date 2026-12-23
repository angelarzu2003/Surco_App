package dev.angel.sonora.core.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.theme.Dimens

/** "Reproducir" y "Aleatorio", mitad y mitad, bajo la portada de una lista, un álbum o un artista. */
@Composable
fun PlayShuffleButtons(onPlay: () -> Unit, onShuffle: () -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PrimaryButton(onClick = onPlay, modifier = Modifier.weight(1f), enabled = enabled) {
            ButtonLabel(Icons.Rounded.PlayArrow, stringResource(R.string.action_play))
        }
        SecondaryButton(onClick = onShuffle, modifier = Modifier.weight(1f), enabled = enabled) {
            ButtonLabel(Icons.Rounded.Shuffle, stringResource(R.string.action_shuffle))
        }
    }
}

/** Con letra grande el texto se achica un poco en vez de quedar "Reprodu…". El espacio entre los dos lo pone el botón. */
@Composable
private fun ButtonLabel(icon: ImageVector, text: String) {
    Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
    Text(
        text,
        style = MaterialTheme.typography.bodyLarge,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(minFontSize = MIN_LABEL_SP.sp, maxFontSize = MAX_LABEL_SP.sp, stepSize = 0.5.sp),
    )
}

private const val MIN_LABEL_SP = 9
private const val MAX_LABEL_SP = 16
