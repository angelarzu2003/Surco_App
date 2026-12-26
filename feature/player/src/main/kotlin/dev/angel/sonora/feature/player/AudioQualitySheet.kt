package dev.angel.sonora.feature.player

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.angel.sonora.core.domain.model.AudioOutput
import dev.angel.sonora.core.domain.model.AudioPath
import dev.angel.sonora.core.domain.model.AudioRoute
import dev.angel.sonora.core.domain.model.Authenticity
import dev.angel.sonora.core.domain.model.HeadphonesAdvice
import dev.angel.sonora.core.domain.model.PhoneStep
import dev.angel.sonora.core.domain.model.QualityLevel
import dev.angel.sonora.core.domain.model.SentAudio
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.playback.BROWSER_DEVICE
import dev.angel.sonora.core.domain.playback.CastDevice
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.component.HeadphonesAccess
import dev.angel.sonora.core.ui.component.HeadphonesAdviceNote
import dev.angel.sonora.core.ui.component.NoteAction
import dev.angel.sonora.core.ui.component.NoteCard
import dev.angel.sonora.core.ui.component.SonoraSheet
import dev.angel.sonora.core.ui.component.rememberHeadphonesAccess
import dev.angel.sonora.core.ui.format.bluetoothCodecText
import dev.angel.sonora.core.ui.format.formatKhz
import dev.angel.sonora.core.ui.format.formatMegabytes
import dev.angel.sonora.core.ui.format.joinSubtitle
import dev.angel.sonora.core.ui.format.qualityLevelLabel
import dev.angel.sonora.core.ui.format.resolutionText
import dev.angel.sonora.core.ui.format.sourceLabel
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.player.R as PlayerR

/** "Calidad de audio": se abre tocando la etiqueta del reproductor o desde los ⋮ de la canción que suena. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayingQualitySheet(
    viewModel: PlayerViewModel,
    onFindBetter: (Track) -> Unit,
    onDismiss: () -> Unit,
    path: AudioPathViewModel = hiltViewModel(),
) {
    val track by viewModel.displayTrack.collectAsStateWithLifecycle()
    val stream by viewModel.stream.collectAsStateWithLifecycle()
    val authenticity by viewModel.authenticity.collectAsStateWithLifecycle()
    val route by viewModel.route.collectAsStateWithLifecycle()
    val cast by viewModel.castStatus.collectAsStateWithLifecycle()
    val sent by path.sent.collectAsStateWithLifecycle()
    // También al volver de la app de los audífonos o de los ajustes del teléfono, por si algo cambió ahí.
    LifecycleResumeEffect(Unit) {
        viewModel.refreshRoute()
        onPauseOrDispose {}
    }
    val access = rememberHeadphonesAccess(onAnswer = viewModel::refreshRoute, prepareLink = path::prepareLink)
    val playing = track?.let { PlayingAudio(it, stream?.isOffline == true, authenticity, sent, route, cast.connected) } ?: return

    SonoraSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        AudioQuality(
            playing = playing,
            access = access,
            onUseBestCodec = path::useBestCodec,
            onFindBetter = {
                onDismiss()
                onFindBetter(playing.track)
            },
            modifier = Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding(),
        )
    }
}

/** Lo que se sabe de lo que suena y de por dónde sale. */
internal data class PlayingAudio(
    val track: Track,
    val offline: Boolean = false,
    val authenticity: AuthenticityCheck? = null,
    val sent: SentAudio? = null,
    val route: AudioRoute = AudioRoute(),
    /** Se transmite a la tele o la Xbox: el teléfono solo manda el archivo. */
    val castTo: CastDevice? = null,
) {
    val path: AudioPath get() = AudioPath.of(track, sent, route)
}

/** El nivel, qué significa y el camino del sonido: la canción, el teléfono y por dónde sale. Debajo, qué lo mejoraría. */
@Composable
internal fun AudioQuality(
    playing: PlayingAudio,
    access: HeadphonesAccess,
    onUseBestCodec: () -> Unit,
    onFindBetter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val level = playing.track.quality
    Column(
        modifier.fillMaxWidth().padding(horizontal = Dimens.ScreenPadding).padding(bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        QualityTitle(level)
        QualityFrame(level) {
            val brush = qualityBrush(level, plain = MaterialTheme.colorScheme.onSurfaceVariant)
            QualityWave(level, brush, Modifier.padding(bottom = 14.dp))
            QualityMeaning(level, playing.track.sampleRateHz)
            SongStep(playing)
            if (playing.castTo == null) PhoneStep(playing)
            OutputStep(playing)
        }
        QualityNotes(playing, access, onUseBestCodec, onFindBetter)
    }
}

@Composable
private fun QualityTitle(level: QualityLevel) {
    val label = qualityLevelLabel(level)
    val style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
    // En dos partes para que el degradado cubra solo el nivel; con letra grande, el nivel baja a otra línea.
    FlowRow(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (label == null) {
            Text(stringResource(PlayerR.string.quality_sheet_title), style = style)
        } else {
            Text(stringResource(PlayerR.string.quality_sheet_title_of, "").trim(), style = style)
            Text(label, style = style.copy(brush = qualityBrush(level, plain = MaterialTheme.colorScheme.onSurface)))
        }
    }
}

/** El marco de todo el camino: con degradado si la canción es sin pérdida. */
@Composable
private fun QualityFrame(level: QualityLevel, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Dimens.CardCorner)
    val edge = if (level.isLossless) {
        Brush.linearGradient(listOf(colors.primary, colors.tertiary, colors.tertiary.copy(alpha = 0.55f)))
    } else {
        SolidColor(colors.onSurface.copy(alpha = 0.16f))
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.onSurface.copy(alpha = 0.05f), shape)
            .border(1.5.dp, edge, shape)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

@Composable
private fun QualityMeaning(level: QualityLevel, sampleRateHz: Int?) {
    // Sin pérdida, pero grabada con menos detalle que un CD (una nota de voz, un disco viejo pasado a 22 kHz).
    val belowCd = level == QualityLevel.LOSSLESS && sampleRateHz != null && sampleRateHz < CD_SAMPLE_RATE_HZ
    val (title, meaning) = when (level) {
        QualityLevel.HI_RES -> PlayerR.string.quality_hi_res_title to PlayerR.string.quality_hi_res_meaning

        QualityLevel.LOSSLESS -> if (belowCd) {
            PlayerR.string.quality_below_cd_title to PlayerR.string.quality_below_cd_meaning
        } else {
            PlayerR.string.quality_lossless_title to PlayerR.string.quality_lossless_meaning
        }

        QualityLevel.HIGH -> PlayerR.string.quality_high_title to PlayerR.string.quality_high_meaning

        QualityLevel.STANDARD -> PlayerR.string.quality_standard_title to PlayerR.string.quality_standard_meaning

        QualityLevel.LOW -> PlayerR.string.quality_low_title to PlayerR.string.quality_low_meaning

        QualityLevel.UNKNOWN -> PlayerR.string.quality_unknown_title to PlayerR.string.quality_unknown_meaning
    }
    val plain = MaterialTheme.colorScheme.onSurface
    Text(
        stringResource(title),
        style = MaterialTheme.typography.titleMedium.copy(brush = qualityBrush(level, plain), fontWeight = FontWeight.Bold),
        textAlign = TextAlign.Center,
    )
    Text(
        stringResource(meaning),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.padding(horizontal = 12.dp).padding(top = 4.dp, bottom = 20.dp),
    )
}

@Composable
private fun SongStep(playing: PlayingAudio) {
    val track = playing.track
    val lossless = track.codec.isLossless
    val label = qualityLevelLabel(track.quality)
    val real = playing.authenticity?.takeIf { it.result == Authenticity.GENUINE }
    val size = track.sizeBytes?.takeIf { it > 0 }?.let { stringResource(R.string.download_size, formatMegabytes(it)) }
    PathStep(
        icon = Icons.Rounded.MusicNote,
        title = label?.let { stringResource(PlayerR.string.quality_song_of, it) } ?: stringResource(PlayerR.string.quality_song),
        details = joinSubtitle(
            track.codec.displayName.ifEmpty { track.mimeType },
            track.bitrateKbps?.takeUnless { lossless }?.let { stringResource(R.string.quality_kbps, it) },
            resolutionText(track.bitDepth.takeIf { lossless }, track.sampleRateHz),
        ),
        more = listOfNotNull(joinSubtitle(source(playing), size), real?.let { authenticityText(it) }),
    )
}

/** De dónde suena, dicho para quien escucha: el teléfono, una descarga o internet. */
@Composable
private fun source(playing: PlayingAudio): String = when {
    !playing.track.isRemote -> sourceLabel(playing.track.source)
    playing.offline -> stringResource(PlayerR.string.quality_from_download)
    else -> stringResource(PlayerR.string.quality_online)
}

@Composable
private fun PhoneStep(playing: PlayingAudio) {
    PathStep(
        icon = Icons.Rounded.Smartphone,
        title = stringResource(PlayerR.string.quality_phone, Build.MODEL),
        details = playing.sent?.let { phoneText(playing.path, it) } ?: stringResource(PlayerR.string.quality_phone_waiting),
    )
}

/** "24-bit / 96 kHz · sin cambios", o lo que Android y la app le hacen a la canción. */
@Composable
private fun phoneText(path: AudioPath, sent: SentAudio): String {
    val touched = sent.equalizer || sent.volumeLeveled
    val rate = path.sampleRateHz
    val how = when (path.step) {
        PhoneStep.BIT_PERFECT -> stringResource(PlayerR.string.quality_phone_bit_perfect)

        PhoneStep.TO_THE_CHIP -> stringResource(PlayerR.string.quality_phone_chip)

        PhoneStep.CONVERTED -> rate?.let {
            stringResource(PlayerR.string.quality_phone_converted, formatKhz(sent.sampleRateHz), formatKhz(it))
        }

        PhoneStep.AS_IS -> if (touched) null else stringResource(PlayerR.string.quality_phone_same)

        null -> null
    }
    return joinSubtitle(
        if (path.step == PhoneStep.CONVERTED) null else resolutionText(path.bitsPerSample, rate),
        how,
        if (sent.equalizer) stringResource(PlayerR.string.quality_phone_equalizer) else null,
        if (sent.volumeLeveled) stringResource(PlayerR.string.quality_phone_leveled) else null,
    )
}

@Composable
private fun OutputStep(playing: PlayingAudio) {
    val route = playing.route
    val cast = playing.castTo
    val kind = stringResource(
        when (route.output) {
            AudioOutput.SPEAKER -> PlayerR.string.output_speaker
            AudioOutput.WIRED -> PlayerR.string.output_wired
            AudioOutput.USB -> PlayerR.string.output_usb
            AudioOutput.BLUETOOTH -> PlayerR.string.output_bluetooth
            AudioOutput.UNKNOWN -> PlayerR.string.output_unknown
        },
    )
    // Android le pone el nombre del teléfono al altavoz y a los audífonos con cable: ahí se dice qué es.
    val name = route.deviceName?.takeIf { route.output == AudioOutput.BLUETOOTH || route.output == AudioOutput.USB }
    val codec = route.headphones?.inUse
    PathStep(
        icon = if (cast != null) Icons.Rounded.Cast else outputIcon(route.output),
        title = stringResource(
            PlayerR.string.quality_output_of,
            when {
                cast == null -> name ?: kind
                cast.id == BROWSER_DEVICE.id -> stringResource(PlayerR.string.cast_browser_title)
                else -> cast.name
            },
        ),
        details = when {
            cast != null -> stringResource(PlayerR.string.quality_output_cast)
            codec != null -> bluetoothCodecText(codec)
            name != null -> kind
            else -> null
        },
        last = true,
    )
}

private fun outputIcon(output: AudioOutput): ImageVector = when (output) {
    AudioOutput.BLUETOOTH -> Icons.Rounded.Bluetooth
    AudioOutput.USB -> Icons.Rounded.Usb
    AudioOutput.SPEAKER -> Icons.AutoMirrored.Rounded.VolumeUp
    AudioOutput.WIRED, AudioOutput.UNKNOWN -> Icons.Rounded.Headphones
}

/** Un paso del camino: su ícono, unido al siguiente por una línea que se estira con el texto. */
@Composable
private fun PathStep(icon: ImageVector, title: String, details: String?, more: List<String> = emptyList(), last: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .background(colors.tertiary.copy(alpha = 0.22f), CircleShape)
                    .border(1.dp, colors.tertiary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(17.dp), tint = colors.onSurface)
            }
            if (!last) {
                val line = Brush.verticalGradient(listOf(colors.primary.copy(alpha = 0.8f), colors.tertiary))
                Box(Modifier.width(1.5.dp).weight(1f).background(line))
            }
        }
        Column(Modifier.weight(1f).padding(top = 4.dp, bottom = if (last) 0.dp else 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (!details.isNullOrEmpty()) Text(details, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            more.filter { it.isNotEmpty() }.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
    }
}

/** Qué mejoraría el sonido, si algo lo haría; si todo va bien con los audífonos, también se dice. */
@Composable
private fun QualityNotes(playing: PlayingAudio, access: HeadphonesAccess, onUseBestCodec: () -> Unit, onFindBetter: () -> Unit) {
    val path = playing.path
    val doubtful = playing.authenticity?.takeIf { it.result != Authenticity.GENUINE }
    if (doubtful != null) {
        NoteCard(Icons.Rounded.Info, authenticityText(doubtful) + ". " + stringResource(PlayerR.string.authenticity_note))
    }
    if (path.songLimits) {
        NoteCard(
            Icons.Rounded.MusicNote,
            stringResource(PlayerR.string.quality_song_limits),
            action = NoteAction(stringResource(PlayerR.string.action_find_better), onFindBetter),
        )
    }
    val otherNotes = doubtful != null || path.songLimits
    val advice = path.advice?.takeIf { playing.castTo == null && !(it == HeadphonesAdvice.ALL_GOOD && otherNotes) }
    if (advice != null) HeadphonesAdviceNote(advice, playing.route, access, onUseBestCodec)
}

@Composable
private fun authenticityText(check: AuthenticityCheck): String {
    val khz = formatKhz(check.cutoffHz.toInt())
    return when (check.result) {
        Authenticity.GENUINE -> stringResource(PlayerR.string.authenticity_genuine, khz)
        Authenticity.FROM_LOW_BITRATE_MP3 -> stringResource(PlayerR.string.authenticity_mp3_low, khz)
        Authenticity.FROM_HIGH_BITRATE_LOSSY -> stringResource(PlayerR.string.authenticity_mp3_high, khz)
        Authenticity.UPSAMPLED -> stringResource(PlayerR.string.authenticity_upsampled, khz)
    }
}

private const val CD_SAMPLE_RATE_HZ = 44_100
