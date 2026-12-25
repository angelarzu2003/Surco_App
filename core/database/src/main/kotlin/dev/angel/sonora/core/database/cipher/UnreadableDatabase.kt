package dev.angel.sonora.core.database.cipher

import dev.angel.sonora.core.security.PassphraseVault
import java.io.File

/**
 * Una base que ya no se puede abrir se aparta con su diario (solo la última), para no borrar por una mala conclusión. Lo que
 * se aparta se anota en [LostLibrary] para ofrecer la copia de la carpeta Surco.
 */
internal object UnreadableDatabase {
    private val COMPANIONS = listOf("", "-wal", "-shm", "-journal")

    fun setAside(database: File, lost: LostLibrary) {
        if (!database.exists()) return
        // Antes de mover nada: si la app se cierra a la mitad, la marca ya está.
        lost.note()
        COMPANIONS.forEach { File("${database.path}$it${PassphraseVault.LOST_SUFFIX}").delete() }
        COMPANIONS.forEach { suffix ->
            val file = File("${database.path}$suffix")
            if (file.exists()) file.renameTo(File("${file.path}${PassphraseVault.LOST_SUFFIX}"))
        }
    }
}
