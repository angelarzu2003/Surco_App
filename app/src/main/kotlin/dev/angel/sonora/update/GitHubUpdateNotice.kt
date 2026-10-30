package dev.angel.sonora.update

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.BuildConfig
import dev.angel.sonora.core.domain.repository.AppUpdate
import dev.angel.sonora.core.domain.repository.UpdateNotice
import dev.angel.sonora.engine.streaming.net.await
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Aviso de versión nueva: pregunta a GitHub por el último "Release" del repositorio de Sonora y lo compara con la
 * versión instalada. El repositorio es privado: sin una clave de lectura (`githubToken` en secrets.properties) GitHub
 * responde "no existe" y no se avisa nada. Una vez por arranque como mucho.
 */
@Singleton
class GitHubUpdateNotice @Inject constructor(private val client: OkHttpClient) : UpdateNotice {

    private val _available = MutableStateFlow<AppUpdate?>(null)
    override val available: StateFlow<AppUpdate?> = _available.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var checked = false

    override fun check() {
        if (checked) return
        checked = true
        scope.launch {
            _available.value = try {
                latest()?.takeIf { isNewer(it.version, BuildConfig.VERSION_NAME) }
            } catch (e: CancellationException) {
                throw e
            } catch (
                // Sin red, sin clave o GitHub caído: no hay nada que avisar.
                @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
            ) {
                null
            }
        }
    }

    private suspend fun latest(): AppUpdate? {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$REPOSITORY/releases/latest")
            .header("Accept", "application/vnd.github+json")
            .apply { BuildConfig.GITHUB_TOKEN.takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") } }
            .build()
        return client.newCall(request).await().use { response ->
            if (!response.isSuccessful) return null
            val release = JSONObject(response.body.string())
            AppUpdate(
                version = release.getString("tag_name").removePrefix("v"),
                url = release.getString("html_url"),
                notes = release.optString("body"),
            )
        }
    }

    internal companion object {
        const val REPOSITORY = "angelarzu2003/sonara-app-mussic"

        /** "1.3.0" contra "1.2.1-exp": se comparan los números, sin el sufijo. */
        fun isNewer(candidate: String, installed: String): Boolean {
            fun parts(version: String) = version.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val a = parts(candidate)
            val b = parts(installed)
            for (i in 0 until maxOf(a.size, b.size)) {
                val x = a.getOrElse(i) { 0 }
                val y = b.getOrElse(i) { 0 }
                if (x != y) return x > y
            }
            return false
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class UpdateModule {
    @Binds
    abstract fun bindUpdateNotice(impl: GitHubUpdateNotice): UpdateNotice
}
