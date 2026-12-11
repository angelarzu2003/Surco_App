package dev.angel.sonora.update

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dev.angel.sonora.engine.recommender.ia.IaPortero
import dev.angel.sonora.engine.recommender.ia.IaPorteroReply
import dev.angel.sonora.engine.streaming.net.await
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Habla con el portero de los modelos cifrados (ADR 0039) con el cliente HTTP de la app: un `POST` con la constancia de
 * la llave del teléfono, 15 s como mucho. La respuesta es corta (la llave cifrada o el motivo del rechazo).
 */
@Singleton
class OkHttpIaPortero @Inject constructor(client: OkHttpClient) : IaPortero {

    private val client = client.newBuilder().callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS).build()

    override suspend fun post(url: String, json: String): IaPorteroReply {
        val request = Request.Builder().url(url).post(json.toRequestBody(JSON)).build()
        return client.newCall(request).await().use { response ->
            val source = response.body.source()
            if (source.request(MAX_BODY + 1)) throw IOException("respuesta del portero demasiado grande")
            IaPorteroReply(response.code, source.buffer.readUtf8())
        }
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()
        const val TIMEOUT_SECONDS = 15L
        const val MAX_BODY = 64L * 1024
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class IaPorteroModule {
    @Binds
    abstract fun bindIaPortero(impl: OkHttpIaPortero): IaPortero
}
