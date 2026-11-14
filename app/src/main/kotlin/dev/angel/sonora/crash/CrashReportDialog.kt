package dev.angel.sonora.crash

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.angel.sonora.R
import dev.angel.sonora.core.ui.component.SonoraDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Al abrir tras un cierre inesperado: avisar a soporte (abre "Reportar un problema" con el cierre adjunto, que se borra
 * al mandarlo) o descartarlo. Se pregunta una sola vez por cierre.
 */
@Composable
fun CrashReportDialog(onReport: () -> Unit) {
    val context = LocalContext.current
    var report by remember { mutableStateOf<String?>(null) }
    // Se lee del disco fuera del hilo principal: el primer cuadro de la app no espera a este archivo.
    LaunchedEffect(Unit) { report = withContext(Dispatchers.IO) { CrashReports.pending(context) } }
    report ?: return
    val close = {
        CrashReports.discard(context)
        report = null
    }
    SonoraDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.crash_title)) },
        text = { Text(stringResource(R.string.crash_message)) },
        confirmButton = {
            TextButton(onClick = {
                // No se borra aquí: lo borra el reporte cuando lo manda (si se sale sin mandarlo, se ofrece otra vez).
                report = null
                onReport()
            }) { Text(stringResource(R.string.crash_share)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.crash_discard)) } },
    )
}
