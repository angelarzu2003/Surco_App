package dev.angel.sonora.buildlogic

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/**
 * Mete en la app las notas con las que se publica su versión (`docs/publicaciones/notas-X.md`), para verlas en Ajustes sin
 * red. Una sola copia: la misma que lee el Release. Sin notas (una versión de prueba) no mete nada.
 */
abstract class BundledNotes : DefaultTask() {
    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val notes: RegularFileProperty

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @TaskAction
    fun bundle() {
        val target = assets.file(FILE).get().asFile
        val source = notes.orNull?.asFile
        if (source == null) target.delete() else source.copyTo(target, overwrite = true)
    }

    companion object {
        /** El mismo nombre que lee la app (ver `InstalledNotes`). */
        const val FILE = "novedades.md"
    }
}
