package dev.angel.sonora.feature.report

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Qué tipo de problema es; lo primero que se elige (y lo que sale en el asunto del correo). */
enum class ReportKind(val code: String) {
    NOT_PLAYING("audio"),
    CRASH("cierre"),
    LOOKS_WRONG("pantalla"),
    RECOMMENDATION("recomendacion"),
    DOWNLOAD("descarga"),
    OTHER("otro"),
}

/** Las pantallas por su ruta de navegación, con nombres que se entienden en el correo. */
enum class Screen(val prefix: String) {
    HOME("home"),
    RECAP("home/recap"),
    ONBOARDING("home/onboarding"),
    LIBRARY("library"),
    COLLECTION("collection"),
    PLAYLIST("playlist"),
    SEARCH("search"),
    ONLINE_ALBUM("online-album"),
    ONLINE_ARTIST("online-artist"),
    QUALITY("quality-options"),
    EXPLORE("explore"),
    OFFLINE("downloads"),
    DOWNLOADED("downloads/list"),
    IMPROVE_QUALITY("downloads/quality"),
    SETTINGS("settings"),
    FOLDERS("settings/folders"),
    PLAYER("player"),
    REPORT("report"),
    OTHER(""),
    ;

    companion object {
        /** La que más se parece: "settings/folders" antes que "settings". */
        fun of(route: String?): Screen {
            val path = route.orEmpty()
            fun matches(screen: Screen) =
                path == screen.prefix || path.startsWith(screen.prefix + "/") || path.startsWith(screen.prefix + "?")
            return entries.filter { it != OTHER && matches(it) }.maxByOrNull { it.prefix.length } ?: OTHER
        }
    }
}

/** Una pantalla por la que se pasó, con la hora. */
data class TrailStep(val screen: Screen, val route: String, val atMs: Long)

/**
 * Por dónde anduvo la persona antes de reportar (las últimas pantallas): el reporte dice "pasó en el Reproductor,
 * después de Inicio → Búsqueda" sin que nadie lo escriba. Solo en memoria; nada se guarda ni se manda sin el reporte.
 */
object ReportTrail {
    private const val MAX_STEPS = 15
    private val steps = ArrayDeque<TrailStep>()

    @Synchronized
    fun visit(route: String?, atMs: Long = System.currentTimeMillis()) {
        val screen = Screen.of(route)
        if (screen == Screen.REPORT || steps.lastOrNull()?.screen == screen) return
        steps.addLast(TrailStep(screen, route.orEmpty(), atMs))
        while (steps.size > MAX_STEPS) steps.removeFirst()
    }

    /** De la más reciente a la más vieja. */
    @Synchronized
    fun recent(): List<TrailStep> = steps.reversed()

    @Synchronized
    internal fun clear() = steps.clear()
}

/** La canción de la que se habla, con lo técnico de cómo sonó. */
data class ReportSong(val title: String, val artist: String, val uri: String, val provider: String?, val format: String?)

/** Lo que se manda: elegido por la persona más lo que la app sabe sola. */
data class ReportDraft(
    val code: String,
    val kind: ReportKind,
    val kindLabel: String,
    val screen: Screen,
    val screenLabel: String,
    val trail: List<String>,
    val song: ReportSong?,
    val description: String,
    val appVersion: String,
    val device: String,
    val android: String,
    /** Lo que ha fallado, en códigos ("REP-01·R05 (3)"); vacío si no hay nada anotado. */
    val codes: String = "",
)

/** Asunto y texto del correo: se leen de un vistazo y el código sirve para buscarlo. */
object ReportText {
    fun subject(draft: ReportDraft): String = "Surco ${draft.appVersion} · ${draft.kindLabel} · ${draft.screenLabel} · ${draft.code}"

    fun body(draft: ReportDraft, labels: ReportLabels): String = buildString {
        appendLine("${labels.problem}: ${draft.kindLabel}")
        appendLine("${labels.where}: ${draft.screenLabel}")
        if (draft.trail.isNotEmpty()) appendLine("${labels.before}: ${draft.trail.joinToString(" → ")}")
        draft.song?.let { song ->
            appendLine("${labels.song}: ${song.title} — ${song.artist}")
            appendLine("    ${song.uri}${song.provider?.let { " · $it" }.orEmpty()}${song.format?.let { " · $it" }.orEmpty()}")
        }
        if (draft.description.isNotBlank()) {
            appendLine()
            appendLine("${labels.description}:")
            appendLine(draft.description.trim())
        }
        appendLine()
        appendLine("Surco ${draft.appVersion} · Android ${draft.android} · ${draft.device}")
        if (draft.codes.isNotEmpty()) appendLine("${labels.codes}: ${draft.codes}")
        appendLine("${labels.code}: ${draft.code}")
    }

    /** "SR-K3F9QZ": corto para dictarlo, con la hora para que no se repita. */
    fun newCode(nowMs: Long): String = "SR-" + nowMs.toString(CODE_RADIX).uppercase(Locale.ROOT).takeLast(CODE_LENGTH)

    /** "23/12 14:03:22": el reporte se lee en español y casi siempre el mismo día. */
    fun time(atMs: Long): String = SimpleDateFormat("dd/MM HH:mm:ss", Locale.ROOT).format(Date(atMs))

    private const val CODE_RADIX = 36
    private const val CODE_LENGTH = 6
}

/** Los títulos de cada parte del correo, en el idioma de la app. */
data class ReportLabels(
    val problem: String,
    val where: String,
    val before: String,
    val song: String,
    val description: String,
    val code: String,
    val codes: String = "Fallos anotados",
)
