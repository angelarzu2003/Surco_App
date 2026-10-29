package dev.angel.sonora.feature.settings

/** Servicios cuya clave viene incluida en la app (`secrets.properties`). */
data class IncludedKeys(val acoustId: Boolean = false, val lastFm: Boolean = false)
