package dev.angel.sonora.engine.recommender.ia

import android.content.Context
import android.database.SQLException
import android.os.Debug
import android.os.SystemClock
import androidx.core.content.edit
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.backgroundScope
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.recommendation.IaKeyStatus
import dev.angel.sonora.core.domain.recommendation.IaModels
import dev.angel.sonora.core.domain.repository.Diagnostics
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import javax.crypto.AEADBadTagException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * La IA de recomendaciones para el recomendador (ADR 0035). Si no hay modelo, no se eligió, falla o tarda, devuelve
 * null y todo sigue con el algoritmo de siempre.
 */
internal interface IaScorer {
    /**
     * Puntajes de las candidatas según el historial; null = sin IA para esta petición. [explainFrom]: canciones de tu
     * historial que se pueden mostrar como "Por qué te la recomiendo" (sin las rechazadas ni las hechas con IA).
     */
    suspend fun score(history: List<IaPlay>, candidates: Collection<Track>, nowMs: Long, explainFrom: List<Track> = emptyList()): IaScores?

    /** Las que son música hecha con IA (filtro duro: vale aunque no se use la IA para ordenar). */
    suspend fun aiMade(candidates: Collection<Track>): Set<TrackId>

    /** "Descubre con IA": hasta [limit] canciones del mapa para ti, de artistas que no escuchas; vacío sin IA. */
    suspend fun discover(history: List<IaPlay>, nowMs: Long, limit: Int): List<IaSong>

    /**
     * Hasta [limit] canciones del mapa cerca del promedio de las direcciones de [seeds] (y de las filas [rows], ya
     * conocidas), sin ellas ni las hechas con IA (radio, mejora 5.2; playlist, 5.3). null = sin IA o menos de
     * [minSeeds] semillas en el mapa.
     */
    suspend fun near(seeds: List<Track>, limit: Int, rows: List<Int> = emptyList(), minSeeds: Int = 1): List<IaSong>? = null

    /** Las [limit] más escuchadas de [artist] en el mapa (por su artista principal), sin las hechas con IA (5.2). */
    suspend fun artistTop(artist: String, limit: Int): List<IaSong> = emptyList()

    /** Los idiomas de tu historial para las estaciones (5.4); null = sin IA o un modelo sin la tabla `idioma`. */
    suspend fun languages(history: List<IaPlay>, nowMs: Long): List<String>? = null

    /** Todos los idiomas del modelo (para elegir otro); vacío sin IA. */
    suspend fun allLanguages(): List<String> = emptyList()

    /** Estación de un idioma: hasta [limit] canciones del mapa para ti, solo de ese idioma; vacío sin IA. */
    suspend fun station(code: String, history: List<IaPlay>, nowMs: Long, limit: Int): List<IaSong> = emptyList()

    companion object {
        val NONE: IaScorer = object : IaScorer {
            override suspend fun score(
                history: List<IaPlay>,
                candidates: Collection<Track>,
                nowMs: Long,
                explainFrom: List<Track>,
            ): IaScores? = null

            override suspend fun aiMade(candidates: Collection<Track>): Set<TrackId> = emptySet()

            override suspend fun discover(history: List<IaPlay>, nowMs: Long, limit: Int): List<IaSong> = emptyList()
        }
    }
}

/**
 * Con LiteRT, en el teléfono y sin red. Se carga al primer uso (nunca al abrir la app), corre en
 * `Dispatchers.Default` y se cierra a los [IDLE_MS] sin usarse. Antes de abrir un modelo, [IaIntegrity] confirma que
 * sus archivos son los que se bajaron (si alguno cambió, se recalcula su suma en segundo plano). Cada motivo para no
 * usarlo se anota en el registro de diagnóstico.
 */
@Singleton
internal class LiteRtIaScorer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val models: IaModels,
    private val diagnostics: Diagnostics,
    private val integrity: IaIntegrity,
    private val keys: IaModelKeys,
) : IaScorer {

    private val scope = backgroundScope(Dispatchers.Default)
    private val lock = Mutex()
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private var loaded: Loaded? = null
    private var closing: Job? = null
    private var lastReason: String? = null

    init {
        // Un modelo nuevo instalado (actualización automática o a mano): se suelta el abierto y el siguiente uso abre el
        // nuevo. Si no, mientras se usara seguido seguía el anterior (se cierra solo tras 3 min sin usarse).
        scope.launch {
            models.state.map { it.installedInfo }.distinctUntilChanged().drop(1).collect { lock.withLock { release() } }
        }
    }

    /** Lo abierto de un modelo: carpeta, versión y el motor (mapa, índice y torres). */
    private class Loaded(
        val dir: File,
        /** Cuándo se escribió su manifiesto: si cambia, la carpeta tiene otro modelo (una actualización). */
        val stamp: Long,
        val version: String,
        val engine: IaEngine,
        val index: SongIndex,
        val towers: IaTowers,
        val batch: Int,
        val rarity: IaManifest.Rarity,
    ) {
        var coverageLogged = false

        fun close() {
            towers.close()
            index.close()
        }
    }

    override suspend fun score(history: List<IaPlay>, candidates: Collection<Track>, nowMs: Long, explainFrom: List<Track>): IaScores? =
        withContext(Dispatchers.Default) {
            lock.withLock {
                val model = open() ?: return@withLock null
                model.engine.alpha = model.rarity.alpha(models.state.value.rarity)
                // Primero se buscan las filas en canciones.db (quedan guardadas): el tiempo límite es solo el del cálculo.
                try {
                    val known = history.distinctBy { it.track.id }.count { model.index.row(it.track) != null }
                    candidates.forEach { model.index.row(it) }
                    logCoverage(model, known, history.distinctBy { it.track.id }.size)
                } catch (
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    closeLater()
                    return@withLock skip("canciones.db: ${e.message}")
                }
                val start = SystemClock.elapsedRealtime()
                try {
                    val user = model.engine.user(history, nowMs) ?: return@withLock skip("ninguna escucha del historial está en el mapa")
                    val scores = model.engine.score(user, candidates, explainFrom)
                    val took = SystemClock.elapsedRealtime() - start
                    val goal = GOAL_MS * (1 + candidates.size / model.batch)
                    // Solo se anota: con el cálculo ya hecho, tirarlo por unos milisegundos dejaba las recomendaciones sin IA.
                    if (took > goal) diagnostics.event(AREA, "orden con IA lento: $took ms con ${candidates.size} candidatas")
                    lastReason = null
                    scores
                } catch (
                    // Sea lo que sea, se sigue con el algoritmo de siempre: la IA nunca deja Inicio ni la radio sin canciones.
                    @Suppress("TooGenericExceptionCaught") e: Exception,
                ) {
                    skip("error: ${e.message}")
                } finally {
                    closeLater()
                }
            }
        }

    override suspend fun aiMade(candidates: Collection<Track>): Set<TrackId> = withContext(Dispatchers.Default) {
        lock.withLock {
            val published = models.aiArtists().mapTo(HashSet(), IaKeys::clave)
            try {
                val index = indexForFilter()
                val artists = published + (index?.aiArtists?.also(::rememberAiArtists) ?: cachedAiArtists())
                if (index == null && artists.isEmpty()) return@withLock emptySet()
                candidates.filter { index.isAiMade(it, artists) }.mapTo(HashSet()) { it.id }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                diagnostics.event(AREA, "filtro IA sin la base: ${e.message}")
                val artists = published + cachedAiArtists()
                candidates.filter { null.isAiMade(it, artists) }.mapTo(HashSet()) { it.id }
            } finally {
                closeLater()
            }
        }
    }

    override suspend fun discover(history: List<IaPlay>, nowMs: Long, limit: Int): List<IaSong> = withContext(Dispatchers.Default) {
        lock.withLock {
            val model = open() ?: return@withLock emptyList()
            model.engine.alpha = model.rarity.alpha(models.state.value.rarity)
            val start = SystemClock.elapsedRealtime()
            try {
                val rows = model.engine.discover(history, nowMs, limit * DISCOVERY_POOL)
                val songs = IaDiscovery.pick(rows.mapNotNull(model.index::song), history, aiArtistKeys(model.index), limit)
                diagnostics.event(AREA, "descubre con IA: ${songs.size} en ${SystemClock.elapsedRealtime() - start} ms")
                songs
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                skip("descubre con IA: ${e.message}") ?: emptyList()
            } finally {
                closeLater()
            }
        }
    }

    override suspend fun near(seeds: List<Track>, limit: Int, rows: List<Int>, minSeeds: Int): List<IaSong>? =
        withOpen("vecinas en el mapa") { model ->
            val seedRows = (seeds.mapNotNull(model.index::row) + rows).distinct()
            if (seedRows.size < minSeeds) {
                null
            } else {
                // Recorrer el mapa entero tarda (4 M de filas): la misma radio (más canciones, repetirla) no lo repite.
                val key = seedRows.sorted().joinToString(",") + "|" + limit
                nearCache.getOrPut(key) { clean(model, model.engine.near(seedRows, limit * NEAR_POOL)).take(limit) }
            }
        }

    override suspend fun artistTop(artist: String, limit: Int): List<IaSong> = withOpen("canciones del artista") { model ->
        clean(model, model.index.artistTop(IaKeys.mainArtist(artist), limit))
    }.orEmpty()

    override suspend fun languages(history: List<IaPlay>, nowMs: Long): List<String>? =
        withOpen("idiomas del historial") { model -> model.engine.languages(history, nowMs) }

    override suspend fun allLanguages(): List<String> = withOpen("idiomas del modelo") { model -> model.index.languages() }.orEmpty()

    override suspend fun station(code: String, history: List<IaPlay>, nowMs: Long, limit: Int): List<IaSong> =
        withOpen("estación $code") { model ->
            val perArtist = HashMap<String, Int>()
            clean(model, model.engine.station(code, history, nowMs, limit * DISCOVERY_POOL)).filter { song ->
                val main = IaKeys.mainArtist(song.artist)
                val count = perArtist.getOrDefault(main, 0)
                (count < IaDiscovery.PER_ARTIST).also { if (it) perArtist[main] = count + 1 }
            }.take(limit)
        }.orEmpty()

    /** Vecinas ya buscadas en el mapa abierto (las últimas [NEAR_CACHE]); se olvidan al cerrarlo. */
    private val nearCache = object : LinkedHashMap<String, List<IaSong>>(NEAR_CACHE, LOAD_FACTOR, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<IaSong>>?) = size > NEAR_CACHE
    }

    /** Lo que se puede proponer de [rows]: con nombre, sin las hechas con IA ni las de sus artistas. */
    private fun clean(model: Loaded, rows: List<Int>): List<IaSong> {
        val ai = aiArtistKeys(model.index)
        return rows.mapNotNull(model.index::song).filterNot { song ->
            song.aiMade || IaKeys.clave(song.artist) in ai || IaKeys.mainArtist(song.artist) in ai
        }
    }

    /** [block] con el modelo abierto (y [lock] tomado); sin modelo, o ante un error (anotado), null. */
    private suspend fun <T> withOpen(what: String, block: (Loaded) -> T?): T? = withContext(Dispatchers.Default) {
        lock.withLock {
            val model = open() ?: return@withLock null
            model.engine.alpha = model.rarity.alpha(models.state.value.rarity)
            val start = SystemClock.elapsedRealtime()
            try {
                block(model).also { diagnostics.event(AREA, "$what: ${SystemClock.elapsedRealtime() - start} ms") }
            } catch (
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                skip("$what: ${e.message}")
            } finally {
                closeLater()
            }
        }
    }

    /** Artistas de música hecha con IA: los del modelo y los de la lista publicada (como claves). */
    private fun aiArtistKeys(index: SongIndex): Set<String> = index.aiArtists + models.aiArtists().mapTo(HashSet(), IaKeys::clave)

    /** El índice para el filtro de música hecha con IA: el del modelo abierto, o solo la base si no se usa la IA. */
    private fun indexForFilter(): SongIndex? {
        loaded?.let { return it.index }
        if (filterOnly == null) {
            // Solo una base comprobada: antes se abría la de la carpeta compartida sin mirar si otra app la cambió.
            val db = models.activeDir()?.takeIf { integrity.quickCheck(it, REQUIRED) == IaIntegrity.Status.TRUSTED }
                ?.let { File(it, DB) }?.takeIf { it.isFile }
            filterOnly = db?.let { runCatching { SqliteSongIndex(it) }.getOrNull() }
        }
        return filterOnly
    }

    private var filterOnly: SongIndex? = null

    /** Abre el modelo elegido (con [lock] tomado); null con el motivo anotado si no se puede usar. Nunca lanza un error. */
    private fun open(): Loaded? = try {
        openChosen()
    } catch (
        @Suppress("TooGenericExceptionCaught") e: Exception,
    ) {
        Faults.note(ErrorCode.IA_FILES, e)
        skip("no se pudo abrir (${e.javaClass.simpleName})")
    }

    private fun openChosen(): Loaded? {
        val dir = models.activeDir()
        if (dir != null && loaded?.dir == dir && loaded?.stamp == File(dir, MANIFEST).lastModified()) return loaded
        release()
        if (dir == null) return null
        val manifest = File(dir, MANIFEST).takeIf { it.isFile }?.let { IaManifest.parse(it.readText()) }
        val problem = problem(dir, manifest)
        return if (problem != null || manifest == null) skip(problem.orEmpty()) else load(dir, manifest)
    }

    /** Por qué no se puede usar el modelo de [dir]; null si se puede. */
    private fun problem(dir: File, manifest: IaManifest?): String? {
        val missing = REQUIRED.filterNot { File(dir, it).isFile }
        return when {
            manifest == null -> "falta manifiesto.json o no se entiende"

            manifest.format != IaManifest.SUPPORTED_FORMAT -> "formato ${manifest.format} desconocido"

            manifest.encryption?.problem() != null -> manifest.encryption.problem()

            missing.isNotEmpty() -> "faltan ${missing.joinToString()}"

            else -> when (integrityOf(dir, manifest)) {
                IaIntegrity.Status.TRUSTED -> null
                IaIntegrity.Status.NEEDS_CHECK -> "comprobando los archivos de la versión ${manifest.version}"
                IaIntegrity.Status.UNKNOWN -> "el modelo no se bajó desde Surco (no hay sumas guardadas): no se usa"
                IaIntegrity.Status.TAMPERED -> "un archivo del modelo cambió fuera de Surco: no se usa hasta volver a bajarlo"
            }
        }
    }

    /** Lo rápido ahora; si algún archivo cambió de sello, su suma se recalcula en segundo plano y mientras tanto no se usa. */
    private fun integrityOf(dir: File, manifest: IaManifest): IaIntegrity.Status {
        var status = integrity.quickCheck(dir, REQUIRED)
        if (status == IaIntegrity.Status.UNKNOWN && adoptLegacy(dir, manifest)) status = IaIntegrity.Status.NEEDS_CHECK
        if (status == IaIntegrity.Status.NEEDS_CHECK) checkInBackground(dir)
        return status
    }

    private fun checkInBackground(dir: File) {
        if (checking == dir.path) return
        checking = dir.path
        scope.launch(Dispatchers.IO) {
            try {
                val status = integrity.fullCheck(dir)
                val result = if (status == IaIntegrity.Status.TRUSTED) "comprobados" else "cambiados fuera de Surco ($status)"
                diagnostics.event(AREA, "archivos del modelo ${dir.name}: $result")
            } finally {
                checking = null
            }
        }
    }

    @Volatile private var checking: String? = null

    /**
     * Modelos bajados con la 2.0.79 o antes, que no tienen sumas guardadas en privado: si esa versión ya se había
     * comprobado, se adoptan una sola vez las sumas de su manifiesto (y la marca vieja se borra). Así la IA no se apaga
     * al actualizar; desde ahí, cualquier cambio en la carpeta se nota igual que en un modelo recién bajado.
     */
    private fun adoptLegacy(dir: File, manifest: IaManifest): Boolean {
        val key = KEY_VERIFIED + dir.name + ":" + manifest.version
        if (!prefs.getBoolean(key, false) || manifest.files.isEmpty()) return false
        val own = IaIntegrity.sha256(File(dir, MANIFEST)) ?: return false
        integrity.trust(dir, manifest.files.mapValues { it.value.sha256 } + (MANIFEST to own))
        prefs.edit { remove(key) }
        diagnostics.event(AREA, "modelo ${dir.name} de una versión anterior: se adoptan sus sumas")
        return true
    }

    /**
     * Abre la base, el mapa y las torres; si algo falla, cierra lo ya abierto y anota el motivo. Un modelo cifrado
     * (ADR 0039) necesita su llave: si no está, se pide en segundo plano y mientras tanto sigue lo de siempre.
     */
    private fun load(dir: File, manifest: IaManifest): Loaded? {
        var index: SongIndex? = null
        fun fail(reason: String): Loaded? {
            index?.close()
            return skip(reason)
        }
        val key = if (manifest.encryption == null) null else keys.aesKey(manifest) ?: return fail(missingKey(dir, manifest))
        return try {
            val songs = SqliteSongIndex(File(dir, DB)).also { index = it }
            val start = SystemClock.elapsedRealtime()
            val towers = try {
                // Formato 2: las torres de este teléfono, guardadas en su memoria privada (no las de GitHub).
                LiteRtTowers.open(dir, manifest, key) { name -> keys.towerFile(manifest, name) }
            } finally {
                key?.fill(0)
            }
            if (key != null) diagnostics.event(AREA, "torres descifradas en ${SystemClock.elapsedRealtime() - start} ms")
            val engine = IaEngine(SongMap.open(File(dir, MAP)), songs, towers, manifest)
            Loaded(
                dir,
                File(dir, MANIFEST).lastModified(),
                manifest.version,
                engine,
                songs,
                towers,
                manifest.songBatch.coerceAtLeast(1),
                manifest.rarity,
            ).also {
                loaded = it
                diagnostics.event(AREA, "modelo ${manifest.version} abierto")
                selfTestOnce(it)
            }
        } catch (e: IOException) {
            fail("no se pudo abrir: ${e.message}")
        } catch (e: IllegalStateException) {
            fail("formas distintas al manifiesto: ${e.message}")
        } catch (e: IllegalArgumentException) {
            fail("no se pudo abrir: ${e.message}")
        } catch (e: SQLException) {
            fail("canciones.db: ${e.message}")
        } catch (e: AEADBadTagException) {
            Faults.note(ErrorCode.IA_KEY, e)
            fail("modelo o llave no coinciden")
        } catch (e: GeneralSecurityException) {
            fail("no se pudo descifrar el modelo (${e.javaClass.simpleName})")
        }
    }

    /** Por qué no hay llave; si se puede, se pide al portero en segundo plano (él mismo no repite tras un rechazo). */
    private fun missingKey(dir: File, manifest: IaManifest): String = when (val status = keys.statusOf(manifest)) {
        is IaKeyStatus.Rejected -> "llave del modelo rechazada: ${status.reason}"

        else -> {
            if (requesting != dir.path) {
                requesting = dir.path
                scope.launch {
                    try {
                        keys.ensure(dir)
                    } finally {
                        requesting = null
                    }
                }
            }
            "llave del modelo pendiente"
        }
    }

    @Volatile private var requesting: String? = null

    /**
     * Una vez por versión, en segundo plano: repite los casos de `prueba.json` y anota en el registro si el teléfono
     * calcula lo mismo que la PC, cuánto tardó y cuánta memoria usa.
     */
    private fun selfTestOnce(model: Loaded) {
        val key = KEY_TESTED + model.dir.name + ":" + model.version
        val file = File(model.dir, TEST)
        // prueba.json es opcional: solo se lee si se bajó con el modelo (tiene suma guardada y se comprobó con él).
        if (prefs.contains(key) || !file.isFile || !integrity.covers(model.dir, TEST)) return
        prefs.edit { putBoolean(key, true) }
        scope.launch {
            lock.withLock {
                if (loaded !== model) return@withLock
                val start = SystemClock.elapsedRealtime()
                val results = try {
                    IaSelfTest.run(model.engine, file.readText())?.let(IaSelfTest::describe) ?: "no se entiende"
                } catch (e: IOException) {
                    "error: ${e.message}"
                } catch (e: IllegalArgumentException) {
                    "error: ${e.message}"
                } catch (e: IllegalStateException) {
                    "error: ${e.message}"
                }
                val took = SystemClock.elapsedRealtime() - start
                val runtime = Runtime.getRuntime()
                val java = (runtime.totalMemory() - runtime.freeMemory()) / MB
                val native = Debug.getNativeHeapAllocatedSize() / MB
                diagnostics.event(AREA, "prueba.json ${model.version}: $results · $took ms · memoria Java $java MB, nativa $native MB")
            }
            closeLater()
        }
    }

    /** Cuántas canciones de tu historial reconoce el mapa: una vez por apertura del modelo; solo números, nunca nombres. */
    private fun logCoverage(model: Loaded, known: Int, total: Int) {
        if (model.coverageLogged || total == 0) return
        model.coverageLogged = true
        diagnostics.event(AREA, "historial reconocido: $known de $total canciones (${known * PERCENT / total} %)")
    }

    /** Se cierra todo a los [IDLE_MS] sin usar: así la memoria vuelve al teléfono. */
    private fun closeLater() {
        closing?.cancel()
        closing = scope.launch {
            delay(IDLE_MS)
            lock.withLock { release() }
        }
    }

    private fun release() {
        nearCache.clear()
        loaded?.close()
        loaded = null
        filterOnly?.close()
        filterOnly = null
    }

    /** Anota el motivo (una vez por motivo seguido, para no llenar el registro) y devuelve null. */
    private fun <T> skip(reason: String): T? {
        if (reason != lastReason) diagnostics.event(AREA, "sin IA: $reason")
        lastReason = reason
        return null
    }

    /** La lista de artistas con IA se guarda: si un día `canciones.db` no abre, el filtro sigue. */
    private fun rememberAiArtists(artists: Set<String>) {
        if (artists.isNotEmpty() && prefs.getStringSet(KEY_AI_ARTISTS, null)?.size != artists.size) {
            prefs.edit { putStringSet(KEY_AI_ARTISTS, artists) }
        }
    }

    private fun cachedAiArtists(): Set<String> = prefs.getStringSet(KEY_AI_ARTISTS, null).orEmpty()

    private companion object {
        const val AREA = "ia"
        const val PREFS = "ia"
        const val KEY_VERIFIED = "verificado:"
        const val KEY_AI_ARTISTS = "artistas_ia"
        const val MANIFEST = "manifiesto.json"
        const val USER = "usuario.tflite"
        const val SONG = "cancion.tflite"
        const val MAP = "mapa.bin"
        const val DB = "canciones.db"
        const val TEST = "prueba.json"
        const val KEY_TESTED = "probado:"
        const val MB = 1024L * 1024L
        const val PERCENT = 100

        /** Vecinas que se buscan en el mapa por cada canción que se propone (se descartan las repetidas o de IA). */
        const val DISCOVERY_POOL = 8

        /** Vecinas de más que se buscan para la radio y la playlist: algunas se descartan (hechas con IA). */
        const val NEAR_POOL = 2

        /** Búsquedas de vecinas que se recuerdan (radios recientes, sugerencias de una lista). */
        const val NEAR_CACHE = 32
        const val LOAD_FACTOR = 0.75f
        val REQUIRED = listOf(MANIFEST, USER, SONG, MAP, DB)

        /** La meta por cada lote de candidatas (500 en menos de 50 ms): si tarda más, se anota. */
        const val GOAL_MS = 50L

        /** Los intérpretes quedan abiertos unos minutos entre una actualización y otra. */
        const val IDLE_MS = 3 * 60_000L
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class IaScorerModule {
    @Binds
    abstract fun iaScorer(impl: LiteRtIaScorer): IaScorer
}
