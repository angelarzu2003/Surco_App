package dev.angel.sonora.feature.report

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MusicOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import dev.angel.sonora.core.ui.R
import dev.angel.sonora.core.ui.actions.LocalMessenger
import dev.angel.sonora.core.ui.actions.launchOrTell
import dev.angel.sonora.core.ui.actions.rememberSafeScope
import dev.angel.sonora.core.ui.component.PrimaryButton
import dev.angel.sonora.core.ui.component.SonoraTextField
import dev.angel.sonora.core.ui.glass.GlassCard
import dev.angel.sonora.core.ui.glass.LiquidIconButton
import dev.angel.sonora.core.ui.glass.LocalFloatingBarsPadding
import dev.angel.sonora.core.ui.glass.SonoraTopBar
import dev.angel.sonora.core.ui.glass.TopBarTitle
import dev.angel.sonora.core.ui.share.SaveToDownloads
import dev.angel.sonora.core.ui.theme.Dimens
import dev.angel.sonora.feature.report.R as ReportR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * "Reportar un problema" (Ajustes → al final): cuatro pasos con botones grandes. 1) Qué pasó. 2) En qué pantalla (ya
 * viene elegida la última por la que pasaste) y si fue con la canción que suena. 3) Una captura opcional donde se
 * toca para marcar el problema. 4) Contarlo con tus palabras (opcional) y Enviar: se abre tu app de correo con todo
 * listo y dirigido a quien hace la app.
 */
@Composable
fun ReportRoute(onBack: () -> Unit, viewModel: ReportViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val names = reportNames()
    val context = LocalContext.current
    val sendWith = stringResource(ReportR.string.report_send_with)
    val saved = stringResource(ReportR.string.report_copy_saved)
    val failed = stringResource(ReportR.string.report_copy_failed)
    val notReady = stringResource(ReportR.string.report_not_ready)
    val messenger = LocalMessenger.current
    val scope = rememberSafeScope()
    val done = {
        viewModel.finish()
        onBack()
    }
    val goBack = {
        when {
            state.sent != null -> done()
            !viewModel.back() -> onBack()
        }
    }
    BackHandler(onBack = goBack)
    val open: suspend (ReportMail) -> Unit = { mail ->
        // Con el teléfono lleno no se puede armar el archivo: se dice, en vez de cerrar la app justo al avisar de un problema.
        val email = withContext(Dispatchers.IO) { nullOnFault(ErrorCode.PHONE_LOW_SPACE) { ReportSender.intent(context, mail) } }
        if (email == null) {
            messenger.show(notReady)
        } else {
            openMail(context, email, sendWith)
            viewModel.opened(mail)
        }
    }
    val actions = SentActions(
        openAgain = { mail -> scope.launch { open(mail) } },
        saveCopy = { mail ->
            scope.launch {
                val copied = withContext(Dispatchers.IO) {
                    SaveToDownloads.save(context, ReportSender.packageName(mail), "application/zip") { ReportSender.pack(mail.files, it) }
                }
                messenger.show(if (copied) saved else failed)
            }
        },
        done = done,
    )
    // Prepararlo tarda un momento: tocar dos veces abría dos correos.
    var sending by remember { mutableStateOf(false) }
    val send: () -> Unit = {
        if (!sending) {
            sending = true
            scope.launch {
                val mail = nullOnFault(ErrorCode.PHONE_LOW_SPACE) { viewModel.mail(names) }
                if (mail == null) messenger.show(notReady) else open(mail)
            }.invokeOnCompletion { sending = false }
        }
    }
    ReportScreen(state, viewModel, actions, onBack = goBack, onSend = send)
}

/** Lo que se puede hacer cuando el correo ya se abrió. */
private class SentActions(val openAgain: (ReportMail) -> Unit, val saveCopy: (ReportMail) -> Unit, val done: () -> Unit)

/** Sin app de correo (pasa en algunos teléfonos), se ofrece compartir con la dirección en el texto. */
private fun openMail(context: Context, email: Intent, title: String) {
    val fallback = Intent.createChooser(ReportSender.shareFallback(email), title)
    try {
        context.startActivity(ReportSender.mailChooser(ReportSender.mailApps(context, email), title) ?: fallback)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(fallback)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReportScreen(
    state: ReportUiState,
    viewModel: ReportViewModel,
    sentActions: SentActions,
    onBack: () -> Unit,
    onSend: () -> Unit,
) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = Color.Transparent,
        topBar = {
            SonoraTopBar(
                navigationIcon = {
                    LiquidIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back), onClick = onBack)
                },
                title = { TopBarTitle(stringResource(ReportR.string.report_title)) },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dimens.ScreenPadding)
                // Las barras flotantes (mini reproductor y pestañas) tapaban el botón Enviar.
                .padding(bottom = LocalFloatingBarsPadding.current),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.sent?.let { mail ->
                Thanks(mail, sentActions)
                return@Column
            }
            val step = state.step.ordinal + 1
            Text(
                stringResource(ReportR.string.report_step, step, ReportStep.entries.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LinearProgressIndicator(progress = { step / ReportStep.entries.size.toFloat() }, modifier = Modifier.fillMaxWidth())
            when (state.step) {
                ReportStep.KIND -> KindStep(viewModel::choose)
                ReportStep.WHERE -> WhereStep(state, viewModel)
                ReportStep.SCREENSHOT -> ScreenshotStep(state, viewModel)
                ReportStep.DETAILS -> DetailsStep(state, viewModel, onSend)
            }
            Spacer(Modifier.size(24.dp))
        }
    }
}

/** Paso 1: botones grandes con lo que suele pasar. */
@Composable
private fun KindStep(onChoose: (ReportKind) -> Unit) {
    Question(stringResource(ReportR.string.report_kind_question))
    // De dos en dos y del mismo ancho (con FlowRow, una descripción larga dejaba una casilla sola en su fila).
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ReportKind.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(IntrinsicSize.Max)) {
                row.forEach { kind -> KindTile(kind, Modifier.weight(1f).fillMaxHeight()) { onChoose(kind) } }
            }
        }
    }
}

@Composable
private fun KindTile(kind: ReportKind, modifier: Modifier, onClick: () -> Unit) {
    GlassCard(
        modifier.heightIn(min = 112.dp).clip(RoundedCornerShape(TILE_CORNER)).clickable(role = Role.Button, onClick = onClick),
        inset = 0.dp,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(kind.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(kindName(kind), style = MaterialTheme.typography.titleSmall)
            Text(kindHint(kind), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Paso 2: la pantalla (elegida de antemano) y la canción, si había una sonando. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhereStep(state: ReportUiState, viewModel: ReportViewModel) {
    Question(stringResource(ReportR.string.report_where_question))
    Hint(stringResource(ReportR.string.report_where_hint))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        state.screens.forEach { screen ->
            FilterChip(
                selected = state.screen == screen,
                onClick = { viewModel.chooseScreen(screen) },
                label = { Text(screenName(screen)) },
            )
        }
    }
    state.song?.let { song ->
        GlassCard(inset = 0.dp) {
            ListItem(
                headlineContent = { Text(stringResource(ReportR.string.report_with_song)) },
                supportingContent = { Text("${song.title} — ${song.artist}") },
                trailingContent = { Switch(checked = state.includeSong, onCheckedChange = null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable(role = Role.Switch) { viewModel.setIncludeSong(!state.includeSong) },
            )
        }
    }
    PrimaryButton(onClick = viewModel::next, modifier = Modifier.fillMaxWidth()) { Text(stringResource(ReportR.string.report_next)) }
}

/** Paso 3: una captura (opcional) en la que se toca para marcar dónde está el problema. */
@Composable
private fun ScreenshotStep(state: ReportUiState, viewModel: ReportViewModel) {
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let(viewModel::setScreenshot) }
    val context = LocalContext.current
    val choose = { pick.launchOrTell(context, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    Question(stringResource(ReportR.string.report_shot_question))
    val shot = state.screenshot
    if (shot == null) {
        Hint(stringResource(ReportR.string.report_shot_hint))
        OutlinedButton(onClick = choose, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
            Text(stringResource(ReportR.string.report_shot_pick))
        }
        PrimaryButton(onClick = viewModel::next, modifier = Modifier.fillMaxWidth()) { Text(stringResource(ReportR.string.report_skip)) }
        return
    }
    Hint(stringResource(ReportR.string.report_shot_mark))
    MarkableShot(shot, state.marks, viewModel::mark)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = viewModel::clearMarks, enabled = state.marks.isNotEmpty()) {
            Text(stringResource(ReportR.string.report_shot_clear))
        }
        TextButton(onClick = choose) { Text(stringResource(ReportR.string.report_shot_other)) }
        TextButton(onClick = { viewModel.setScreenshot(null) }) { Text(stringResource(ReportR.string.report_shot_remove)) }
    }
    PrimaryButton(onClick = viewModel::next, modifier = Modifier.fillMaxWidth()) { Text(stringResource(ReportR.string.report_next)) }
}

/** La captura entera; cada toque deja un círculo rojo (las posiciones se guardan de 0 a 1 para dibujarlas igual al mandar). */
@Composable
private fun MarkableShot(shot: android.net.Uri, marks: List<Offset>, onMark: (Offset) -> Unit) {
    val red = Color(MARK_COLOR)
    AsyncImage(
        model = shot,
        contentDescription = stringResource(ReportR.string.report_shot_description),
        contentScale = ContentScale.FillWidth,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(TILE_CORNER))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(TILE_CORNER))
            .pointerInput(Unit) {
                detectTapGestures { at -> onMark(Offset(at.x / size.width, at.y / size.height)) }
            }
            .drawWithContent {
                drawContent()
                val radius = minOf(size.width, size.height) * MARK_RADIUS_SHARE
                marks.forEach { mark ->
                    drawCircle(red, radius, Offset(mark.x * size.width, mark.y * size.height), style = Stroke(width = MARK_STROKE.toPx()))
                }
            },
    )
}

/** Paso 4: contarlo (opcional), qué datos van y Enviar. */
@Composable
private fun DetailsStep(state: ReportUiState, viewModel: ReportViewModel, onSend: () -> Unit) {
    if (state.crash != null) {
        Text(
            stringResource(ReportR.string.report_crash_attached),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    Question(stringResource(ReportR.string.report_details_question))
    SonoraTextField(
        value = state.description,
        onValueChange = viewModel::setDescription,
        placeholder = { Text(stringResource(ReportR.string.report_details_hint)) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
    )
    GlassCard(inset = 0.dp) {
        ListItem(
            headlineContent = { Text(stringResource(ReportR.string.report_technical)) },
            supportingContent = { Text(stringResource(ReportR.string.report_technical_desc)) },
            trailingContent = { Switch(checked = state.includeTechnical, onCheckedChange = null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable(role = Role.Switch) { viewModel.setIncludeTechnical(!state.includeTechnical) },
        )
    }
    Hint(stringResource(ReportR.string.report_privacy))
    PrimaryButton(onClick = onSend, modifier = Modifier.fillMaxWidth()) { Text(stringResource(ReportR.string.report_send)) }
}

/** El correo se abrió en otra app: si se cerró sin mandarlo, desde aquí se abre otra vez o se guarda el paquete. */
@Composable
private fun Thanks(mail: ReportMail, actions: SentActions) {
    Spacer(Modifier.size(24.dp))
    Question(stringResource(ReportR.string.report_thanks_title))
    Text(stringResource(ReportR.string.report_thanks_body, mail.code), style = MaterialTheme.typography.bodyMedium)
    PrimaryButton(onClick = actions.done, modifier = Modifier.fillMaxWidth()) { Text(stringResource(ReportR.string.report_done)) }
    Hint(stringResource(ReportR.string.report_not_sent))
    OutlinedButton(onClick = { actions.openAgain(mail) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(ReportR.string.report_open_again))
    }
    OutlinedButton(onClick = { actions.saveCopy(mail) }, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(ReportR.string.report_save_copy))
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Question(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
}

private val ReportKind.icon: ImageVector
    get() = when (this) {
        ReportKind.NOT_PLAYING -> Icons.Rounded.MusicOff
        ReportKind.CRASH -> Icons.Rounded.BugReport
        ReportKind.LOOKS_WRONG -> Icons.Rounded.Palette
        ReportKind.RECOMMENDATION -> Icons.Rounded.ThumbDown
        ReportKind.DOWNLOAD -> Icons.Rounded.Download
        ReportKind.OTHER -> Icons.AutoMirrored.Rounded.HelpOutline
    }

@Composable
private fun kindName(kind: ReportKind): String = stringResource(
    when (kind) {
        ReportKind.NOT_PLAYING -> ReportR.string.report_kind_audio
        ReportKind.CRASH -> ReportR.string.report_kind_crash
        ReportKind.LOOKS_WRONG -> ReportR.string.report_kind_screen
        ReportKind.RECOMMENDATION -> ReportR.string.report_kind_recommendation
        ReportKind.DOWNLOAD -> ReportR.string.report_kind_download
        ReportKind.OTHER -> ReportR.string.report_kind_other
    },
)

@Composable
private fun kindHint(kind: ReportKind): String = stringResource(
    when (kind) {
        ReportKind.NOT_PLAYING -> ReportR.string.report_kind_audio_hint
        ReportKind.CRASH -> ReportR.string.report_kind_crash_hint
        ReportKind.LOOKS_WRONG -> ReportR.string.report_kind_screen_hint
        ReportKind.RECOMMENDATION -> ReportR.string.report_kind_recommendation_hint
        ReportKind.DOWNLOAD -> ReportR.string.report_kind_download_hint
        ReportKind.OTHER -> ReportR.string.report_kind_other_hint
    },
)

@Composable
private fun screenName(screen: Screen): String = stringResource(
    when (screen) {
        Screen.HOME -> ReportR.string.screen_home
        Screen.RECAP -> ReportR.string.screen_recap
        Screen.ONBOARDING -> ReportR.string.screen_onboarding
        Screen.LIBRARY -> ReportR.string.screen_library
        Screen.COLLECTION -> ReportR.string.screen_collection
        Screen.PLAYLIST -> ReportR.string.screen_playlist
        Screen.SEARCH -> ReportR.string.screen_search
        Screen.ONLINE_ALBUM -> ReportR.string.screen_online_album
        Screen.ONLINE_ARTIST -> ReportR.string.screen_online_artist
        Screen.QUALITY -> ReportR.string.screen_quality
        Screen.EXPLORE -> ReportR.string.screen_explore
        Screen.OFFLINE -> ReportR.string.screen_offline
        Screen.DOWNLOADED -> ReportR.string.screen_downloaded
        Screen.IMPROVE_QUALITY -> ReportR.string.screen_improve_quality
        Screen.SETTINGS -> ReportR.string.screen_settings
        Screen.FOLDERS -> ReportR.string.screen_folders
        Screen.PLAYER -> ReportR.string.screen_player
        Screen.REPORT, Screen.OTHER -> ReportR.string.screen_other
    },
)

/** Los nombres que van en el correo, en el idioma de la app. */
@Composable
private fun reportNames(): ReportNames {
    val labels = ReportLabels(
        problem = stringResource(ReportR.string.report_mail_problem),
        where = stringResource(ReportR.string.report_mail_where),
        before = stringResource(ReportR.string.report_mail_before),
        song = stringResource(ReportR.string.report_mail_song),
        description = stringResource(ReportR.string.report_mail_description),
        code = stringResource(ReportR.string.report_mail_code),
        codes = stringResource(ReportR.string.report_mail_codes),
    )
    val kinds = ReportKind.entries.associateWith { kindName(it) }
    val screens = Screen.entries.associateWith { screenName(it) }
    return remember(labels, kinds, screens) { ReportNames(labels, { kinds.getValue(it) }, { screens.getValue(it) }) }
}

private val TILE_CORNER = 16.dp
private val MARK_STROKE = 3.dp
private const val MARK_RADIUS_SHARE = 0.06f
private const val MARK_COLOR = 0xFFFF3B30
