package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.engine.streaming.net.get
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient

/** Servicios públicos de YouTube que mantienen voluntarios. */
enum class PublicService { INVIDIOUS, PIPED }

/**
 * Planes B y C sin configurar nada: servidores públicos de Invidious (B) y Piped (C). Se toma la lista oficial de
 * cada proyecto (más unos conocidos, por si la lista no responde), se usa primero el último que funcionó y, si uno
 * falla, se prueba el siguiente y el caído descansa un rato. Son de voluntarios y se caen seguido: por eso el Plan A
 * (NewPipe, dentro de la app) sigue siendo el principal y el D el respaldo final.
 */
@Singleton
class PublicInstances @Inject constructor(private val client: OkHttpClient, private val config: StreamingConfig) {

    private val mutex = Mutex()
    private val lists = HashMap<PublicService, Pair<Long, List<String>>>()
    private val lastGood = ConcurrentHashMap<PublicService, String>()
    private val restingUntil = ConcurrentHashMap<String, Long>()

    init {
        (config.invidiousFallback + config.pipedFallback).forEach(::trust)
    }

    /** Corre [block] con un servidor que responda; prueba hasta [MAX_TRIES] antes de rendirse. */
    suspend fun <T> use(service: PublicService, block: suspend (base: String) -> T): T {
        var lastError: Exception? = null
        for (base in candidates(service).take(MAX_TRIES)) {
            try {
                return block(base).also { lastGood[service] = base }
            } catch (e: CancellationException) {
                throw e
            } catch (
                // Caído, bloqueado por YouTube o con una respuesta rara: que descanse y se prueba el siguiente.
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                lastError = e
                restingUntil[base] = System.currentTimeMillis() + REST_MS
                lastGood.remove(service, base)
            }
        }
        throw IOException("Ningún servidor público de ${service.name.lowercase()} respondió", lastError)
    }

    private suspend fun candidates(service: PublicService): List<String> {
        val all = list(service)
        val now = System.currentTimeMillis()
        val awake = all.filter { (restingUntil[it] ?: 0) < now }.ifEmpty { all }
        return (listOfNotNull(lastGood[service]?.takeIf { it in awake }) + awake).distinct()
    }

    private suspend fun list(service: PublicService): List<String> = mutex.withLock {
        val now = System.currentTimeMillis()
        lists[service]?.let { (at, cached) -> if (now - at < LIST_TTL_MS) return@withLock cached }
        val fetched = try {
            fetch(service)
        } catch (e: CancellationException) {
            throw e
        } catch (
            // Sin la lista oficial quedan los conocidos; se vuelve a pedir en la próxima búsqueda.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            emptyList()
        }
        val fallback = if (service == PublicService.INVIDIOUS) config.invidiousFallback else config.pipedFallback
        val result = (fetched.take(MAX_LISTED) + fallback).distinct()
        result.forEach(::trust)
        lists[service] = (if (fetched.isEmpty()) now - LIST_TTL_MS + RETRY_LIST_MS else now) to result
        result
    }

    private suspend fun fetch(service: PublicService): List<String> = when (service) {
        // [["nombre", {"type": "https", "api": true, "uri": "https://…"}], …], ya ordenada por salud.
        PublicService.INVIDIOUS -> Json.parseToJsonElement(client.get(config.invidiousInstancesUrl.toHttpUrl())).jsonArray
            .mapNotNull { entry -> (entry as? JsonArray)?.getOrNull(1) as? JsonObject }
            .filter { it["type"]?.jsonPrimitive?.contentOrNull == "https" && it["api"]?.jsonPrimitive?.booleanOrNull == true }
            .mapNotNull { it["uri"]?.jsonPrimitive?.contentOrNull?.trimEnd('/') }

        // [{"api_url": "https://…", "up_to_date": true, …}, …]
        PublicService.PIPED -> Json.parseToJsonElement(client.get(config.pipedInstancesUrl.toHttpUrl())).jsonArray
            .mapNotNull { it as? JsonObject }
            .filter { it["up_to_date"]?.jsonPrimitive?.booleanOrNull != false }
            .mapNotNull { it["api_url"]?.jsonPrimitive?.contentOrNull?.trimEnd('/') }
    }.filter { it.startsWith("https://") }

    companion object {
        private const val MAX_TRIES = 3
        private const val MAX_LISTED = 12
        private const val REST_MS = 30L * 60 * 1000
        private const val LIST_TTL_MS = 6L * 60 * 60 * 1000
        private const val RETRY_LIST_MS = 5L * 60 * 1000

        /** Dominios de los servidores públicos conocidos: el audio que entregan pasa por ellos (o sus subdominios). */
        private val trustedDomains: MutableSet<String> = ConcurrentHashMap.newKeySet()

        private fun trust(base: String) {
            registrableDomain(base)?.let(trustedDomains::add)
        }

        /** ¿[host] es de un servidor público conocido? (lo consulta la política de URLs de audio). */
        fun isPublicInstanceHost(host: String): Boolean = trustedDomains.any { host == it || host.endsWith(".$it") }

        /**
         * "https://yt.example.com" → "example.com": el audio suele venir de otro subdominio del mismo servidor. Con
         * dominios de país de dos partes ("example.co.uk") se toman tres, para no confiar en todo "co.uk".
         */
        internal fun registrableDomain(url: String): String? {
            val host = url.toHttpUrlOrNull()?.host ?: return null
            val labels = host.split('.')
            val keep = if (labels.size > 2 && labels[labels.size - 2].length <= SHORT_SECOND_LEVEL) 3 else 2
            return labels.takeLast(keep.coerceAtMost(labels.size)).joinToString(".")
        }

        private const val SHORT_SECOND_LEVEL = 3
    }
}
