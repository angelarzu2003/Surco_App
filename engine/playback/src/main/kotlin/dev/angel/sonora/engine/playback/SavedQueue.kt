package dev.angel.sonora.engine.playback

import android.content.Context

/**
 * Las canciones de la cola guardada ([LastSession]), para que la limpieza de canciones en línea no las borre: la cola
 * vuelve al abrir la app y la que suena tiene que seguir en la base para anotar la escucha al terminar.
 */
object SavedQueue {
    fun trackIds(context: Context): Set<Long> = context
        .getSharedPreferences(LastSession.PREFS, Context.MODE_PRIVATE)
        .getString(LastSession.KEY_IDS, null)
        ?.split(LastSession.SEPARATOR)
        ?.mapNotNullTo(HashSet()) { MediaIds.trackId(it)?.value }
        .orEmpty()
}
