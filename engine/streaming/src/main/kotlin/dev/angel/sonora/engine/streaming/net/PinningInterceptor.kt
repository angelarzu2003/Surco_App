package dev.angel.sonora.engine.streaming.net

import java.security.MessageDigest
import java.security.cert.Certificate
import java.util.Base64
import javax.net.ssl.SSLPeerUnverifiedException
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Fijación de clave pública por "confianza en el primer uso" para el servicio yt-dlp (Plan B): su certificado lo
 * emite tu tailnet, así que no se conoce al compilar. La primera conexión guarda las huellas de toda la cadena (la
 * hoja y la intermedia, que sirve de pin de respaldo); después, si ninguna coincide, se corta la conexión antes de
 * enviar el token. Ajustes permite olvidarlas si renovaste el certificado.
 */
class PinningInterceptor(private val pins: () -> Set<String>, private val remember: (Set<String>) -> Unit) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        // Sin TLS no hay nada que fijar (en la app el tráfico sin cifrar está prohibido por network_security_config).
        if (!chain.request().url.isHttps) return chain.proceed(chain.request())
        val certificates = chain.connection()?.handshake()?.peerCertificates.orEmpty()
        val seen = certificates.map(::spkiSha256).toSet()
        val known = pins()
        when {
            seen.isEmpty() -> throw SSLPeerUnverifiedException("Sin certificado del servicio")

            known.isEmpty() -> remember(seen)

            seen.none { it in known } -> throw SSLPeerUnverifiedException(
                "El certificado del servicio yt-dlp cambió; si lo renovaste, olvídalo en Ajustes",
            )
        }
        return chain.proceed(chain.request())
    }

    companion object {
        /** Huella de la clave pública (SubjectPublicKeyInfo), como el pinning de OkHttp: estable al renovar. */
        fun spkiSha256(certificate: Certificate): String =
            "sha256/" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(certificate.publicKey.encoded))
    }
}
