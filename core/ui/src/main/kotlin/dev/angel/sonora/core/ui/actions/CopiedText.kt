package dev.angel.sonora.core.ui.actions

import android.content.ClipboardManager

/**
 * El texto copiado; null si no hay o no es texto. Solo lo que la copia trae escrito: `coerceToText` le pide el contenido a la
 * app que lo copió y la pantalla se quedaba esperándola. En algunos teléfonos leerlo falla (la copia es de una app que ya no
 * da permiso) y eso cerraba Surco.
 */
fun ClipboardManager.copiedText(): String? = try {
    primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()
} catch (
    @Suppress("TooGenericExceptionCaught", "SwallowedException") _: RuntimeException,
) {
    null
}
