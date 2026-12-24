package dev.angel.sonora.update

import android.content.Context
import dev.angel.sonora.BuildConfig

/** Las notas de la versión instalada, metidas en la app al compilar (ver `BundledNotes` en build-logic). */
internal object InstalledNotes {
    /** Sin la marca de la app experimental. */
    val version: String = BuildConfig.VERSION_NAME.substringBefore('-')

    fun read(context: Context): VersionChanges = VersionChanges.of(context.assets.open(FILE).bufferedReader().use { it.readText() })

    private const val FILE = "novedades.md"
}
