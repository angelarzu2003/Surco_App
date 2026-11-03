package dev.angel.sonora.core.database.cipher

import dev.angel.sonora.core.security.PassphraseVault
import java.io.File

/** Una base que ya no se puede abrir se aparta con su diario (solo la última), para no borrar por una mala conclusión. */
internal object UnreadableDatabase {
    private val COMPANIONS = listOf("", "-wal", "-shm", "-journal")

    fun setAside(database: File) {
        if (!database.exists()) return
        COMPANIONS.forEach { File("${database.path}$it${PassphraseVault.LOST_SUFFIX}").delete() }
        COMPANIONS.forEach { suffix ->
            val file = File("${database.path}$suffix")
            if (file.exists()) file.renameTo(File("${file.path}${PassphraseVault.LOST_SUFFIX}"))
        }
    }
}
