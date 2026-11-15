package dev.angel.sonora.update

/**
 * "Más tarde" en el cuadro de versión nueva: esa versión no se vuelve a ofrecer mientras la app siga abierta (al volver
 * de otra app, por ejemplo). Al cerrarla y abrirla otra vez, el cuadro sale de nuevo; y mientras tanto Inicio muestra
 * el botón "Actualizar". Una versión más nueva que la pospuesta sí se avisa de inmediato.
 *
 * Antes duraba 12 horas guardado en el teléfono: quien la quitaba ya no la veía al reabrir la app y no sabía que
 * seguía en Ajustes.
 */
object PostponedUpdate {
    @Volatile private var version: String? = null

    fun postpone(version: String) {
        this.version = version
    }

    /** Volver a mostrar el cuadro (el botón "Actualizar" de Inicio). */
    fun clear() {
        version = null
    }

    fun isPostponed(version: String): Boolean = this.version == version
}
