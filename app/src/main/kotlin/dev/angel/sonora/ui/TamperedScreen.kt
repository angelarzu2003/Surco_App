package dev.angel.sonora.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.angel.sonora.R
import dev.angel.sonora.update.GitHubUpdateNotice

/**
 * Lo único que muestra una copia modificada de Surco (firmada con otra llave) o la de producción bajo un depurador
 * (ADR 0041): no abre nada más y lleva a la descarga oficial.
 */
@Composable
internal fun TamperedScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    MaterialTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.tampered_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Text(stringResource(R.string.tampered_message), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                Button(onClick = {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, OFFICIAL.toUri()))
                    } catch (_: ActivityNotFoundException) {
                        // Sin navegador: queda el texto con el nombre.
                    }
                }) { Text(stringResource(R.string.tampered_download)) }
                TextButton(onClick = onClose) { Text(stringResource(R.string.tampered_close)) }
            }
        }
    }
}

private const val OFFICIAL = "https://github.com/${GitHubUpdateNotice.REPOSITORY}/releases/latest"
