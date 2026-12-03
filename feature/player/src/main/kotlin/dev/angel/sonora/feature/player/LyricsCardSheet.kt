package dev.angel.sonora.feature.player

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.angel.sonora.core.domain.model.Lyrics
import dev.angel.sonora.core.ui.component.Artwork
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.theme.Dimens
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Elegir hasta cinco líneas de la letra y compartirlas como imagen con la portada. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LyricsCardSheet(lyrics: Lyrics, startAt: Int, song: LyricsCardSong, onDismiss: () -> Unit) {
    val lines = remember(lyrics) { LyricsTranslationViewModel.linesOf(lyrics).filter { it.isNotBlank() } }
    val first = remember(lyrics) { firstLine(lyrics, startAt) }
    var chosen by remember(lyrics) { mutableStateOf(setOf(first)) }
    val layer = rememberGraphicsLayer()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val chooser = stringResource(R.string.lyrics_card_share)
    SonoraSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Dimens.ScreenPadding).padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.lyrics_card_title), style = MaterialTheme.typography.titleLarge)
            LyricsCard(
                chosen.sorted().mapNotNull(lines::getOrNull),
                song,
                Modifier.drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                },
            )
            Text(
                pluralStringResource(R.plurals.lyrics_card_chosen, chosen.size, chosen.size, MAX_LINES),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(Modifier.heightIn(max = LIST_HEIGHT), state = rememberLazyListState(first)) {
                itemsIndexed(lines, key = { index, _ -> index }) { index, line ->
                    VerseRow(line, on = index in chosen) { chosen = toggled(chosen, index) }
                }
            }
            Button(
                onClick = { scope.launch { shareLyricsImage(context, layer.toImageBitmap(), chooser) } },
                enabled = chosen.isNotEmpty(),
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.padding(end = 8.dp).size(18.dp))
                Text(chooser)
            }
        }
    }
}

@Composable
private fun VerseRow(line: String, on: Boolean, onToggle: () -> Unit) {
    Text(
        line,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = on, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(vertical = 10.dp),
    )
}

@Composable
private fun LyricsCard(lines: List<String>, song: LyricsCardSong, modifier: Modifier) {
    val top = cardTop(song.tint)
    val bottom = lerp(top, Color.Black, CARD_SHADE)
    val soft = Color.White.copy(alpha = SOFT_ALPHA)
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.verticalGradient(listOf(top, bottom))).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Artwork(song.artworkUri, contentDescription = null, modifier = Modifier.size(56.dp))
            Column(Modifier.weight(1f)) {
                val title = MaterialTheme.typography.titleMedium
                val artist = MaterialTheme.typography.bodyMedium
                Text(song.title, color = Color.White, style = title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = soft, style = artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            lines.forEach { Text(it, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
        }
        Text("Surco", color = soft, style = MaterialTheme.typography.labelMedium)
    }
}

/** La línea que suena, contada sin los renglones vacíos (la lista no los muestra). */
internal fun firstLine(lyrics: Lyrics, startAt: Int): Int {
    if (!lyrics.isSynced || startAt < 0) return 0
    return (lyrics.synced.take(startAt + 1).count { it.text.isNotBlank() } - 1).coerceAtLeast(0)
}

/** El color de la portada, aclarado u oscurecido solo lo necesario para que no salga negro y se lea el texto blanco. */
internal fun cardTop(tint: Color): Color {
    var color = tint.copy(alpha = 1f)
    while (color.luminance() > CARD_MAX_LUMINANCE) color = lerp(color, Color.Black, CARD_STEP)
    while (color.luminance() < CARD_MIN_LUMINANCE) color = lerp(color, Color.White, CARD_STEP)
    return color
}

/** Quita la línea si ya estaba; si ya hay [MAX_LINES], no agrega más. */
internal fun toggled(chosen: Set<Int>, index: Int): Set<Int> = when {
    index in chosen -> chosen - index
    chosen.size >= MAX_LINES -> chosen
    else -> chosen + index
}

/** Comparte la imagen desde la caché (`shared/`, la única carpeta de imágenes que expone el FileProvider de la app). */
private suspend fun shareLyricsImage(context: Context, image: ImageBitmap, chooserTitle: String) {
    val file = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, SHARED_FOLDER).apply { mkdirs() }
        File(folder, FILE_NAME).also { out ->
            out.outputStream().use { image.asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
        }
    }
    val uri = FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/png")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    context.startActivity(Intent.createChooser(send, chooserTitle).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

internal const val MAX_LINES = 5
private const val CARD_SHADE = 0.35f
private const val CARD_MAX_LUMINANCE = 0.16f
private const val CARD_MIN_LUMINANCE = 0.03f
private const val CARD_STEP = 0.1f
private const val SOFT_ALPHA = 0.75f
private const val SHARED_FOLDER = "shared"
private const val FILE_NAME = "surco-letra.png"
private const val AUTHORITY_SUFFIX = ".files"
private const val PNG_QUALITY = 100
private val LIST_HEIGHT = 220.dp
