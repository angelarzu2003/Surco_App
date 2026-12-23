package dev.angel.sonora.core.ui.actions

import android.content.ActivityNotFoundException
import android.content.Context
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.ui.R

/**
 * Abre un selector de Android (archivo, carpeta, foto). Hay teléfonos que lo traen desactivado o recortado: ahí tocar el
 * botón cerraba la app; ahora se avisa.
 */
fun <I> ActivityResultLauncher<I>.launchOrTell(context: Context, input: I) {
    try {
        launch(input)
    } catch (e: ActivityNotFoundException) {
        Faults.note(ErrorCode.PHONE_NO_PICKER, e)
        Toast.makeText(context, R.string.no_system_picker, Toast.LENGTH_LONG).show()
    }
}
