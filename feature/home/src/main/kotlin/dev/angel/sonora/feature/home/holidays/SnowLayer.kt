package dev.angel.sonora.feature.home.holidays

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.component.SecondaryButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.feature.home.R

/** La nieve y, mientras cae, el botón para quitarla: abajo, al alcance del pulgar y encima de las barras. */
@Composable
internal fun SnowLayer(greeting: HolidayGreeting, modifier: Modifier = Modifier) {
    val messenger = LocalMessenger.current
    val removed = stringResource(R.string.snow_removed)
    val undo = stringResource(R.string.snow_undo)
    Box(modifier) {
        if (greeting.snow) Snowfall(onDone = greeting.onSnowDone)
        AnimatedVisibility(
            visible = greeting.snow,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = LocalFloatingBarsPadding.current + 12.dp),
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
        ) {
            SecondaryButton(
                onClick = {
                    greeting.onSnowWanted(false)
                    messenger.show(removed, undo) { greeting.onSnowWanted(true) }
                },
            ) {
                Icon(Icons.Rounded.AcUnit, contentDescription = null, modifier = Modifier.size(20.dp))
                Text(stringResource(R.string.snow_remove))
            }
        }
    }
}
