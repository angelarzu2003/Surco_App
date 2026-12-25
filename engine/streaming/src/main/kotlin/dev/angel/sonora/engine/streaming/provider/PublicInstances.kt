package dev.angel.sonora.engine.streaming.provider

import dev.angel.sonora.core.domain.config.StreamingConfig
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.engine.streaming.chain.SourcePolicySource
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
enum class PublicService { INVIDIOUS, }

/**
 * Plan B sin configurar nada: servidores públicos de Invidious. Se toma la lista oficial del proyecto (más unos
 * conocidos, por si la lista no responde), se usa primero el último que funcionó y, si uno falla, se prueba el
 * siguiente y el caído descansa un rato. Son de voluntarios y se caen seguido: por eso el Plan A (NewPipe) sigue siendo
 * el principal, el C pide el audio directo a YouTube y el D es el respaldo final. (Piped, el Plan C anterior, se quitó:
 * en 2026 ningún servidor público respondía.)
 */
@Singleton
class PublicInstances @Inject constructor(
    private val client: OkHttpClient,
    private val config: StreamingConfig,
    private val policy: SourcePolicySource,
) {

    private val mutex = Mutex()
    private val lists = HashMap<PublicService, Pair<Long, List<String>>>()
    private val lastGood = ConcurrentHashMap<PublicService, String>()
    private val restingUntil = ConcurrentHashMap<String, Long>()

    /** Las pruebas lo bajan para no esperar. */
    internal var hungAfterMs = HUNG_AFTER_MS

    init {
        config.invidiousFallback.forEach(::trust)
    }

    /** Corre [block] con un servidor que responda; prueba hasta [MAX_TRIES] antes de rendirse. */
    suspend fun <T> use(service: PublicService, block: suspend (base: String) -> T): T {
        var lastError: Exception? = null
        for (base in candidates(service).take(MAX_TRIES)) {
            val startedAt = System.nanoTime()
            try {
                return block(base).also { lastGood[service] = base }
            } catch (e: CancellationException) {
                // Al que no contesta lo corta la cadena a los pocos segundos: sin descansar, el mismo servidor colgado
                // volvía a ser el primero (y a gastar esos segundos) en cada canción.
                if ((System.nanoTime() - startedAt) / NANOS_PER_MS >= hungAfterMs) rest(service, base, HUNG_REST_MS)
                throw e
            } catch (
                // Caído, bloqueado por YouTube o con una respuesta rara: que descanse y se prueba el siguiente.
                @Suppress("TooGenericExceptionCaught") e: Exception,
            ) {
                lastError = e
                rest(service, base, REST_MS)
            }
        }
        throw IOException("Ningún servidor público de ${service.name.lowercase()} respondió", lastError)
    }

    private fun rest(service: PublicService, base: String, forMs: Long) {
        restingUntil[base] = System.currentTimeMillis() + forMs
        lastGood.remove(service, base)
    }

    private suspend fun candidates(service: PublicService): List<String> {
        val all = list(service).filter(policy.current::allowsServer)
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
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            Faults.note(ErrorCode.SOURCE_PUBLIC_SERVERS, e)
            emptyList()
        }
        // Una lista aprobada y firmada manda sobre la que publica el proyecto de Invidious.
        val result = policy.current.approvedServers.ifEmpty { fetched.take(MAX_LISTED) + config.invidiousFallback }.distinct()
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
    }.filter { it.startsWith("https://") && isPublicHost(it) }

    companion object {
        private const val MAX_TRIES = 3
        private const val MAX_LISTED = 12
        private const val REST_MS = 30L * 60 * 1000

        /** Colgado: pudo ser la red del teléfono, así que descansa menos. */
        private const val HUNG_AFTER_MS = 2_000L
        private const val HUNG_REST_MS = 5L * 60 * 1000
        private const val NANOS_PER_MS = 1_000_000L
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
         * dominios de país de dos partes ("example.co.uk") se toman tres, para no confiar en todo "co.uk". En un dominio
         * que muchos comparten se confía solo en el servidor ("yo.duckdns.org", nunca "duckdns.org").
         */
        internal fun registrableDomain(url: String): String? {
            val host = url.toHttpUrlOrNull()?.host ?: return null
            val labels = host.split('.')
            SHARED_DOMAINS.firstOrNull { host.endsWith(".$it") }?.let { shared ->
                return labels.takeLast(shared.count { it == '.' } + 2).joinToString(".")
            }
            val keep = if (labels.size > 2 && labels[labels.size - 2].length <= SHORT_SECOND_LEVEL) 3 else 2
            return labels.takeLast(keep.coerceAtMost(labels.size)).joinToString(".")
        }

        private const val SHORT_SECOND_LEVEL = 3

        /** Donde cualquiera puede crear su propio subdominio: ser vecino de un servidor conocido no da confianza. */
        private val SHARED_DOMAINS = setOf(
            "duckdns.org", "github.io", "gitlab.io", "pages.dev", "workers.dev", "onrender.com", "netlify.app", "vercel.app",
            "herokuapp.com", "fly.dev", "web.app", "firebaseapp.com", "deno.dev", "ngrok.io", "ngrok-free.app", "ngrok.app",
            "trycloudflare.com", "ts.net", "ddns.net", "no-ip.org", "dynv6.net", "freemyip.com", "mooo.com", "nip.io", "sslip.io",
            "azurewebsites.net", "amazonaws.com", "cloudfront.net", "railway.app", "replit.app", "repl.co", "glitch.me", "koyeb.app",
        )

        /** Una lista de internet no debe poder mandar a la app a la red local del teléfono. */
        internal fun isPublicHost(url: String): Boolean {
            val host = url.toHttpUrlOrNull()?.host ?: return false
            return '.' in host && !host.endsWith(".local") && !host.endsWith(".internal") && host.last().isLetter() && ':' !in host
        }
    }
}
