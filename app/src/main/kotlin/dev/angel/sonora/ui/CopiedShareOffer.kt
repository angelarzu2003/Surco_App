package dev.angel.sonora.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import dev.angel.sonora.core.domain.model.SharedMusic
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.copiedText

/**
 * Si al abrir Surco hay copiado un código de Surco (de "Compartir con alguien que tiene Surco"), ofrece abrirlo. WhatsApp no
 * convierte `surco://…` en enlace: así basta con copiar el mensaje y abrir Surco. Cada copia se ofrece una sola vez, y
 * solo si es reciente: Android avisa "Surco pegó contenido del portapapeles" cada vez que se lee.
 */
@Composable
internal fun CopiedShareOffer(onOpen: (String) -> Unit) {
    val context = LocalContext.current
    // Android 10+ solo deja leer lo copiado con la ventana de la app enfocada.
    val focused = LocalWindowInfo.current.isWindowFocused
    var offer by remember { mutableStateOf<Pair<String, SharedMusic.Shared>?>(null) }
    LaunchedEffect(focused) {
        if (focused) offer = copiedShare(context) ?: offer
    }
    val (text, shared) = offer ?: return
    val first = shared.songs.first()
    AlertDialog(
        onDismissRequest = { offer = null },
        title = { Text(stringResource(R.string.share_clipboard_title)) },
        text = {
            Text(
                shared.name?.let { "«$it» · " + pluralStringResource(R.plurals.count_songs, shared.songs.size, shared.songs.size) }
                    ?: listOf(first.title, first.artist).filter(String::isNotBlank).joinToString(" — "),
            )
        },
        confirmButton = {
            TextButton(onClick = {
                offer = null
                onOpen(text)
            }) { Text(stringResource(R.string.share_clipboard_open)) }
        },
        dismissButton = { TextButton(onClick = { offer = null }) { Text(stringResource(R.string.share_clipboard_ignore)) } },
    )
}

/** Lo copiado, si es un código de Surco nuevo y reciente; marca la copia como vista. */
private fun copiedShare(context: Context): Pair<String, SharedMusic.Shared>? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    // La descripción se lee sin que Android avise: solo se mira el texto si es una copia nueva, reciente y de texto.
    val description = clipboard.primaryClipDescription ?: return null
    val stamp = description.timestamp
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    val fresh = System.currentTimeMillis() - stamp in 0..RECENT_MS && prefs.getLong(KEY_SEEN, 0L) != stamp
    val readable = description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) && !description.isPrivate()
    if (!fresh || !readable) return null
    prefs.edit { putLong(KEY_SEEN, stamp) }
    val text = clipboard.copiedText() ?: return null
    if (!SharedMusic.hasSurcoCode(text)) return null
    return SharedMusic.parse(text)?.let { text to it }
}

/** Una contraseña o un código que su app marcó como privado: no se lee. */
private fun ClipDescription.isPrivate(): Boolean = extras?.getBoolean(EXTRA_IS_SENSITIVE) == true

/** [ClipDescription.EXTRA_IS_SENSITIVE], que Android nombra desde la 13: antes ya la ponían los gestores de contraseñas. */
private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"

private const val PREFS = "compartir"
private const val KEY_SEEN = "copia_vista"

/** Solo lo copiado en los últimos 10 minutos: lo de antes no viene a cuento. */
private const val RECENT_MS = 10 * 60 * 1000L
