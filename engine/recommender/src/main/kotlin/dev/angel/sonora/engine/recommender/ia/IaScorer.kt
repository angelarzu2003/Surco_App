package dev.angel.sonora.engine.recommender.ia

import android.content.Context
import android.database.SQLException
import android.os.Debug
import android.os.SystemClock
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.core.domain.model.Track
import dev.angel.sonora.core.domain.model.TrackId
import dev.angel.sonora.core.domain.recommendation.IaModels
import dev.angel.sonora.core.domain.repository.Diagnostics
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * La IA de recomendaciones para el recomendador (ADR 0035). Si no hay modelo, no se eligió, falla o tarda, devuelve
 * null y todo sigue con el algoritmo de siempre.
 */
internal interface IaScorer {
    /** Puntajes de las candidatas según el historial; null = sin IA para esta petición. */
    suspend fun score(history: List<IaPlay>, candidates: Collection<Track>, nowMs: Long): IaScores?

    /** Las que son música hecha con IA (filtro duro: vale aunque no se use la IA para ordenar). */
    suspend fun aiMade(candidates: Collection<Track>): Set<TrackId>

    /** "Descubre con IA": hasta [limit] canciones del mapa para ti, de artistas que no escuchas; vacío sin IA. */
    suspend fun discover(history: List<IaPlay>, nowMs: Long, limit: Int): List<IaSong>

    companion object {
        val NONE: IaScorer = object : IaScorer {
            override suspend fun score(history: List<IaPlay>, candidates: Collection<Track>, nowMs: Long): IaScores? = null

            override suspend fun aiMade(candidates: Collection<Track>): Set<TrackId> = emptySet()

            override suspend fun discover(history: List<IaPlay>, nowMs: Long, limit: Int): List<IaSong> = emptyList()
        }
    }
}

/**
 * Con LiteRT, en el teléfono y sin red. Se carga al primer uso (nunca al abrir la app), corre en
 * `Dispatchers.Default` y se cierra a los [IDLE_MS] sin usarse. Antes de usar una versión se comprueban sus `sha256`
 * (una vez por versión, en segundo plano). Cada motivo para no usarla se anota en el registro de diagnóstico.
 */
@Singleton
internal class LiteRtIaScorer @Inject constructor(
    @ApplicationContext private val context: Context,
    private val models: IaModels,
    private val diagnostics: Diagnostics,
) : IaScorer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    private var loaded: Loaded? = null
    private var closing: Job? = null
    private var lastReason: String? = null

    /** Lo abierto de un modelo: carpeta, versión y el motor (mapa, índice y torres). */
    private class Loaded(
        val dir: File,
        val version: String,
        val engine: IaEngine,
        val index: SongIndex,
        val towers: IaTowers,
        val batch: Int,
    ) {
        var coverageLogged = false

        fun close() {
            towers.close()
            index.close()
        }
    }

    override suspend fun score(history: List<IaPlay>, candidates: Collection<Track>, nowMs: Long): IaScores? =
        withContext(Dispatchers.Default) {
            lock.withLock {
                val model = open() ?: return@withLock null
                // Primero se buscan las filas en canciones.db (quedan guardadas): el tiempo límite es solo el del cálculo.
                try {
                    val known = history.distinctBy { it.track.id }.count { model.index.row(it.track) != null }
                    candidates.forEach { model.index.row(it) }
                    logCoverage(model, known, history.distinctBy { it.track.id }.size)
                } catch (e: SQLException) {
                    closeLater()
                    return@withLock skip("canciones.db: ${e.message}")
                }
                val start = SystemClock.elapsedRealtime()
                try {
                    val user = model.engine.user(history, nowMs) ?: return@withLock skip("ninguna escucha del historial está en el mapa")
                    val scores = model.engine.score(user, candidates)
                    val took = SystemClock.elapsedRealtime() - start
                    val budget = BUDGET_MS * (1 + candidates.size / model.batch)
                    if (took > budget) return@withLock skip("tardó $took ms con ${candidates.size} candidatas (más de $budget)")
                    lastReason = null
                    scores
                } catch (e: IllegalArgumentException) {
                    skip("error: ${e.message}")
                } catch (e: IllegalStateException) {
                    skip("error: ${e.message}")
                } catch (e: IOException) {
                    skip("error: ${e.message}")
                } finally {
                    closeLater()
                }
            }
        }

    override suspend fun aiMade(candidates: Collection<Track>): Set<TrackId> = withContext(Dispatchers.Default) {
        lock.withLock {
            val index = indexForFilter()
            val fromModel = index?.aiArtists?.also(::rememberAiArtists) ?: cachedAiArtists()
            val artists = fromModel + models.aiArtists().mapTo(HashSet(), IaKeys::clave)
            if (index == null && artists.isEmpty()) return@withLock emptySet()
            try {
                candidates.filter { index.isAiMade(it, artists) }.mapTo(HashSet()) { it.id }
            } catch (e: SQLException) {
                diagnostics.event(AREA, "filtro IA sin la base: ${e.message}")
                candidates.filter { null.isAiMade(it, artists) }.mapTo(HashSet()) { it.id }
            } finally {
                closeLater()
            }
        }
    }

    override suspend fun discover(history: List<IaPlay>, nowMs: Long, limit: Int): List<IaSong> = withContext(Dispatchers.Default) {
        lock.withLock {
            val model = open() ?: return@withLock emptyList()
            val start = SystemClock.elapsedRealtime()
            try {
                val rows = model.engine.discover(history, nowMs, limit * DISCOVERY_POOL)
                val songs = IaDiscovery.pick(rows.mapNotNull(model.index::song), history, aiArtistKeys(model.index), limit)
                diagnostics.event(AREA, "descubre con IA: ${songs.size} en ${SystemClock.elapsedRealtime() - start} ms")
                songs
            } catch (e: IllegalArgumentException) {
                skip("descubre con IA: ${e.message}") ?: emptyList()
            } catch (e: IllegalStateException) {
                skip("descubre con IA: ${e.message}") ?: emptyList()
            } catch (e: SQLException) {
                skip("descubre con IA: ${e.message}") ?: emptyList()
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
            val db = models.activeDir()?.let { File(it, DB) }?.takeIf { it.isFile }
            filterOnly = db?.let { runCatching { SqliteSongIndex(it) }.getOrNull() }
        }
        return filterOnly
    }

    private var filterOnly: SongIndex? = null

    /** Abre el modelo elegido (con [lock] tomado); null con el motivo anotado si no se puede usar. */
    private fun open(): Loaded? {
        val dir = models.activeDir()
        if (dir != null && loaded?.dir == dir) return loaded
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

            missing.isNotEmpty() -> "faltan ${missing.joinToString()}"

            else -> when (verified(dir, manifest)) {
                false -> "un sha256 no coincide (versión ${manifest.version})"
                null -> "comprobando los archivos de la versión ${manifest.version}"
                true -> null
            }
        }
    }

    /** Abre la base, el mapa y las torres; si algo falla, cierra lo ya abierto y anota el motivo. */
    private fun load(dir: File, manifest: IaManifest): Loaded? {
        var index: SongIndex? = null
        fun fail(reason: String): Loaded? {
            index?.close()
            return skip(reason)
        }
        return try {
            val songs = SqliteSongIndex(File(dir, DB)).also { index = it }
            val towers = LiteRtTowers(File(dir, USER), File(dir, SONG), manifest)
            val engine = IaEngine(SongMap.open(File(dir, MAP)), songs, towers, manifest)
            Loaded(dir, manifest.version, engine, songs, towers, manifest.songBatch.coerceAtLeast(1)).also {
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
        }
    }

    /**
     * true si los archivos coinciden con sus `sha256`; null mientras se comprueban (la primera vez de cada versión, en
     * segundo plano: el mapa pesa cientos de MB). El resultado se guarda por versión.
     */
    private fun verified(dir: File, manifest: IaManifest): Boolean? {
        val key = KEY_VERIFIED + dir.name + ":" + manifest.version
        if (prefs.contains(key)) return prefs.getBoolean(key, false)
        if (verifying != key) {
            verifying = key
            scope.launch {
                val ok = manifest.files.all { (name, info) -> sha256(File(dir, name)) == info.sha256 } && manifest.files.isNotEmpty()
                prefs.edit().putBoolean(key, ok).apply()
                diagnostics.event(AREA, "versión ${manifest.version}: archivos ${if (ok) "comprobados" else "con sha256 distinto"}")
            }
        }
        return null
    }

    @Volatile private var verifying: String? = null

    /**
     * Una vez por versión, en segundo plano: repite los casos de `prueba.json` y anota en el registro si el teléfono
     * calcula lo mismo que la PC, cuánto tardó y cuánta memoria usa.
     */
    private fun selfTestOnce(model: Loaded) {
        val key = KEY_TESTED + model.dir.name + ":" + model.version
        val file = File(model.dir, TEST)
        if (prefs.contains(key) || !file.isFile) return
        prefs.edit().putBoolean(key, true).apply()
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
            prefs.edit().putStringSet(KEY_AI_ARTISTS, artists).apply()
        }
    }

    private fun cachedAiArtists(): Set<String> = prefs.getStringSet(KEY_AI_ARTISTS, null).orEmpty()

    private fun sha256(file: File): String? = try {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(HASH_BUFFER)
            var read = input.read(buffer)
            while (read >= 0) {
                digest.update(buffer, 0, read)
                read = input.read(buffer)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    } catch (_: IOException) {
        null
    }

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
        val REQUIRED = listOf(MANIFEST, USER, SONG, MAP, DB)

        /** Por cada lote de candidatas: más que esto y esa vez se usa el algoritmo de siempre (meta: 500 en menos de 50 ms). */
        const val BUDGET_MS = 50L

        /** Los intérpretes quedan abiertos unos minutos entre una actualización y otra. */
        const val IDLE_MS = 3 * 60_000L
        const val HASH_BUFFER = 256 * 1024
    }
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class IaScorerModule {
    @Binds
    abstract fun iaScorer(impl: LiteRtIaScorer): IaScorer
}
