package dev.angel.sonora.core.ui.component

import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import coil3.request.ImageResult
import coil3.size.Dimension
import dev.angel.sonora.core.domain.model.ArtworkUrls
import dev.angel.sonora.core.domain.streaming.OfflineCovers

/**
 * De dónde sale cada portada en línea y de qué tamaño: la guardada con la descarga ([OfflineCovers]) si alcanza, o la de
 * internet del tamaño en que se va a ver (ver [ArtworkUrls.sized]): menos datos y salen antes. En grande se prefiere la
 * de internet; si no se puede bajar, la que haya guardada.
 */
class ArtworkSizeInterceptor(private val covers: OfflineCovers) : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val url = chain.request.data as? String ?: return chain.proceed()
        val sides = listOf(chain.size.width, chain.size.height).filterIsInstance<Dimension.Pixels>()
        val px = if (sides.size == 2) sides.maxOf { it.px } else Int.MAX_VALUE
        val saved = covers.file(url)
        val options = listOfNotNull(
            saved.takeIf { px <= SAVED_IS_ENOUGH_PX },
            ArtworkUrls.sized(url, px),
            url,
            saved.takeIf { px > SAVED_IS_ENOUGH_PX },
        )
        options.dropLast(1).forEach { data ->
            val result = chain.proceedWith(data)
            if (result !is ErrorResult) return result
        }
        return chain.proceedWith(options.last())
    }

    private suspend fun Interceptor.Chain.proceedWith(data: Any): ImageResult =
        withRequest(request.newBuilder().data(data).build()).proceed()

    private companion object {
        /** Las guardadas miden unos 500 px: hasta aquí no se nota la diferencia. */
        const val SAVED_IS_ENOUGH_PX = 600
    }
}
