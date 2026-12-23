package dev.angel.sonora.core.domain.repository

/**
 * Cómo se usa la app, en una línea por sesión ("12 min en pantalla, 9 canciones, 2 fallos, 1 tirón…"). Con el registro
 * solo se ve lo último; esto deja comparar días y notar lo que va empeorando poco a poco. Sin nada de qué se escucha.
 */
interface AppNotes {
    fun session(line: String)

    /** De la más vieja a la más reciente. */
    suspend fun sessions(): List<String>
}

/**
 * La app se revisa a sí misma: la base de datos, que las descargas tengan su archivo, el espacio, los permisos… Lo que
 * encuentra mal se anota como un fallo más, aunque en la pantalla todavía no se note.
 */
interface SelfCheck {
    /** Una vez al día como mucho. */
    suspend fun runIfDue()

    /** Lo que se encontró la última vez, en líneas para leer; vacío si nunca se ha revisado. */
    suspend fun last(): List<String>
}
