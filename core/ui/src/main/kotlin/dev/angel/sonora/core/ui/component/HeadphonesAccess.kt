package dev.angel.sonora.core.ui.component

import android.Manifest
import android.annotation.SuppressLint
import android.content.IntentSender
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.HeadphonesAdvice
import dev.angel.sonora.core.domain.model.HeadphonesLink
import dev.angel.sonora.core.ui.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Lo que pregunta Android para la calidad de los audífonos: el permiso de Bluetooth y, una sola vez, vincularlos. */
@Stable
class HeadphonesAccess internal constructor(
    private val scope: CoroutineScope,
    private val prepare: suspend () -> IntentSender?,
    private val show: (IntentSender) -> Unit,
    val allow: () -> Unit,
) {
    /** Android está buscando los audífonos antes de preguntar. */
    var searching by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    fun link() {
        if (searching) return
        searching = true
        failed = false
        scope.launch {
            try {
                val question = prepare()
                if (question != null) show(question) else failed = true
            } finally {
                searching = false
            }
        }
    }
}

/** [onAnswer] corre cuando el usuario contesta; [prepareLink] trae la pregunta para vincularlos (null si no se puede). */
@SuppressLint("InlinedApi") // Solo se pide donde existe: antes de Android 13 la ruta nunca dice que falta.
@Composable
fun rememberHeadphonesAccess(onAnswer: () -> Unit, prepareLink: suspend () -> IntentSender?): HeadphonesAccess {
    val scope = rememberCoroutineScope()
    val answered by rememberUpdatedState(onAnswer)
    val prepare by rememberUpdatedState(prepareLink)
    val allow = rememberPermissionRequest(Manifest.permission.BLUETOOTH_CONNECT) { answered() }
    val question = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { answered() }
    val ask by rememberUpdatedState(allow)
    return remember(scope, question) {
        HeadphonesAccess(scope, { prepare() }, { question.launch(IntentSenderRequest.Builder(it).build()) }, { ask() })
    }
}

/** El consejo sobre los audífonos con su botón: el mismo en "Calidad de audio" y en "Tus audífonos". */
@Composable
fun HeadphonesAdviceNote(
    advice: HeadphonesAdvice,
    route: AudioRoute,
    access: HeadphonesAccess,
    onUseBest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    when (advice) {
        HeadphonesAdvice.ALLOW -> NoteCard(
            Icons.Rounded.Headphones,
            stringResource(R.string.headphones_permission_desc),
            modifier,
            action = NoteAction(stringResource(R.string.headphones_permission), access.allow),
        )

        HeadphonesAdvice.LINK -> NoteCard(
            Icons.Rounded.Headphones,
            stringResource(if (access.failed) R.string.headphones_link_failed else R.string.headphones_link_desc),
            modifier,
            action = NoteAction(
                stringResource(if (access.searching) R.string.headphones_link_searching else R.string.headphones_link),
                access::link,
                enabled = !access.searching,
            ),
        )

        HeadphonesAdvice.USE_BEST -> {
            val best = route.headphones?.best?.kind?.displayName.orEmpty()
            val use = NoteAction(stringResource(R.string.headphones_use, best), onUseBest)
            NoteCard(
                Icons.Rounded.Headphones,
                stringResource(R.string.headphones_below_best, best, route.headphones?.inUse?.kind?.displayName.orEmpty()),
                modifier,
                // Sin vincular, Android no deja que una app pida el códec.
                action = use.takeIf { route.link == HeadphonesLink.LINKED },
            )
        }

        HeadphonesAdvice.LEAVE_LE_AUDIO ->
            NoteCard(Icons.Rounded.Headphones, stringResource(R.string.headphones_le_audio), modifier)

        HeadphonesAdvice.TURN_ON_LDAC ->
            NoteCard(Icons.Rounded.Headphones, stringResource(R.string.headphones_ldac_off), modifier)

        HeadphonesAdvice.ALL_GOOD ->
            NoteCard(Icons.Rounded.CheckCircle, stringResource(R.string.headphones_all_good), modifier, good = true)
    }
}
