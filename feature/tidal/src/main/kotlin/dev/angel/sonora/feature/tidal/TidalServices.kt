package dev.angel.sonora.feature.tidal

import kotlinx.coroutines.flow.StateFlow

/** La cuenta de TIDAL de quien usa la app. La contraseña se escribe en la página de TIDAL: Surco no la ve. */
interface TidalAccount {
    /** Falso si esta compilación no trae el Client ID (`tidalClientId` en secrets.properties). */
    val available: Boolean

    suspend fun isLoggedIn(): Boolean

    /** La página de TIDAL que se abre en el navegador. */
    fun loginUrl(): String

    /** Termina con lo que el navegador devolvió; false si TIDAL no lo aceptó. */
    suspend fun finishLogin(query: String): Boolean

    suspend fun logout()
}

/** El catálogo, por la API pública de TIDAL. */
interface TidalCatalog {
    suspend fun search(query: String): Result<List<TidalTrack>>
}

/** El reproductor oficial de TIDAL. */
interface TidalPlayer {
    val playback: StateFlow<TidalPlayback>

    fun play(track: TidalTrack, next: TidalTrack?)

    fun setNext(track: TidalTrack?)

    fun toggle()

    fun seek(positionMs: Long)

    fun positionMs(): Long

    fun stop()
}
