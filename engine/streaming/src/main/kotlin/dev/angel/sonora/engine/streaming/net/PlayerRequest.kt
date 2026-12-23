package dev.angel.sonora.engine.streaming.net

import dev.angel.sonora.core.domain.model.ProviderId
import dev.angel.sonora.core.domain.model.StreamCandidate
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Pide el audio como lo pide el reproductor: con los encabezados del plan y, si lo dio NewPipe (cliente visionOS de
 * YouTube), con POST y el cuerpo "x\0". Con un GET normal esas direcciones responden 403 aunque sirvan.
 */
internal fun StreamCandidate.playerRequest(range: String): Request = Request.Builder().url(url).apply {
    headers.forEach { (name, value) -> header(name, value) }
    header("Range", range)
    if (provider == ProviderId.NEWPIPE) post(YOUTUBE_POST_BODY.toRequestBody())
}.build()

private val YOUTUBE_POST_BODY = byteArrayOf(0x78, 0)
