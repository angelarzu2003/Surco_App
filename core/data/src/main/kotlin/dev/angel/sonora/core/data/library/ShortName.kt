package dev.angel.sonora.core.data.library

/**
 * Un nombre de largo razonable. Una etiqueta dañada (o puesta a propósito) puede traer un millón de letras: esa fila no cabe
 * en lo que Android lee de una vez y la biblioteca entera dejaba de abrir. Los títulos de verdad caben de sobra.
 */
internal fun String.shortName(max: Int = MAX_NAME): String =
    if (length <= max) this else take(max).trimEnd { it.isHighSurrogate() || it.isWhitespace() }

private const val MAX_NAME = 1_000
