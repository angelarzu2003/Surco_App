package dev.angel.sonora.engine.recommender.ia

import java.io.IOException

/**
 * El "portero" (ADR 0039 y 0042): un servicio en Cloudflare que entrega las torres de un modelo, cifradas con una llave
 * solo para este teléfono, a teléfonos que demuestran con la constancia de llave de Android que son la app original en
 * un teléfono sin modificar. La app lo implementa con su cliente HTTP.
 */
interface IaPortero {
    /** `POST` de [json] a [url]. Lanza [IOException] sin red o si no responde a tiempo. */
    @Throws(IOException::class)
    suspend fun post(url: String, json: String): IaPorteroReply
}

/** El código HTTP y el cuerpo de la respuesta: binario (las torres) o JSON (el motivo de un rechazo). */
class IaPorteroReply(val code: Int, val body: ByteArray) {
    constructor(code: Int, text: String) : this(code, text.toByteArray(Charsets.UTF_8))

    val text: String get() = body.toString(Charsets.UTF_8)
}
