package dev.angel.sonora.engine.playback.route

import dev.angel.sonora.core.domain.model.CodecChoice
import dev.angel.sonora.core.domain.model.CodecSetup

/**
 * Cuándo pedir el mejor códec. Cada cambio corta el sonido un momento, así que se pide una vez por conexión: si Android no
 * hace caso no se insiste, y si después lo cambia el usuario (Opciones de desarrollador) se respeta.
 */
internal class CodecAsks {
    /** [ASKED]: se pidió y no se ha visto el cambio; [SETTLED]: ya usan el mejor (o el que quiso el usuario). */
    private enum class State { ASKED, SETTLED }

    private val states = mutableMapOf<String, State>()

    /** Android dijo cómo van los audífonos [id]; devuelve lo que hay que pedirles ahora, o null. */
    fun next(id: String, choice: CodecChoice): CodecSetup? = when (choice) {
        CodecChoice.Wait -> null

        CodecChoice.Keep -> {
            states[id] = State.SETTLED
            null
        }

        is CodecChoice.Ask -> choice.setup.takeIf { id !in states }?.also { states[id] = State.ASKED }
    }

    /**
     * Quedan conectados solo [ids]. Los demás empiezan de nuevo al volver, menos los que no hicieron caso: pedírselo en
     * cada conexión sería cortarles el sonido para nada.
     */
    fun onlyConnected(ids: Set<String>) {
        states.keys.filterNot { it in ids }.forEach { if (states[it] == State.SETTLED) states.remove(it) }
    }

    /** El usuario lo pide (el botón o un cambio en Ajustes): se vuelve a intentar con todos. */
    fun startOver() = states.clear()
}
