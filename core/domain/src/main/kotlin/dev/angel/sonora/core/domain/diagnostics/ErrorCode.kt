package dev.angel.sonora.core.domain.diagnostics

/** De qué parte de la app es un [ErrorCode]. */
enum class ErrorArea(val title: String) {
    APP("La app en general"),
    REP("Reproducción"),
    LET("Letras"),
    BUS("Búsqueda y páginas en línea"),
    FUE("De dónde sale el audio"),
    DES("Descargas"),
    BIB("Tu música"),
    LIS("Listas"),
    REC("Recomendaciones"),
    IAM("Recomendaciones con IA"),
    TRA("Transmitir a la tele o bocina"),
    VID("Video"),
    DAT("Tus datos y copias"),
    ACT("Actualizaciones"),
    TEL("El teléfono"),
}

/**
 * Qué falló, con un código que no cambia entre versiones (glosario en `docs/codigos-de-error.md`; una prueba comprueba
 * que estén todos). [what] dice qué pasó por dentro y [seen] qué nota la persona, que muchas veces es nada: la app
 * siguió por otro lado. El porqué va aparte, en [ErrorReason]: juntos se escriben "LET-01·R02".
 *
 * Los códigos no se reutilizan: si uno deja de existir, su número se queda libre.
 */
enum class ErrorCode(val code: String, val what: String, val seen: String, val serious: Boolean = false) {
    // La app en general
    APP_CRASH("APP-01", "La app se cerró por un error", "Surco se cierra de golpe y al abrirla ofrece avisar", serious = true),
    APP_FROZEN("APP-02", "Android la cerró por congelarse", "No responde y Android la cierra", serious = true),
    APP_NATIVE_CRASH("APP-03", "Se cayó el motor nativo (audio o base de datos)", "Surco se cierra de golpe", serious = true),
    APP_KILLED_BY_MEMORY("APP-04", "Android la cerró porque faltaba memoria", "Al volver, la app empieza de nuevo"),
    APP_CUT_WHILE_PLAYING(
        "APP-05",
        "El teléfono la cerró con la música sonando",
        "La música se corta con la pantalla apagada",
        serious = true,
    ),
    APP_SCREEN_STALL("APP-06", "La pantalla se quedó quieta más de 0.7 segundos", "Un tirón al tocar o deslizar"),
    APP_BACKGROUND_TASK(
        "APP-07",
        "Falló una tarea de fondo que nadie esperaba que fallara",
        "Nada: antes esto cerraba la app",
        serious = true,
    ),

    // Reproducción
    PLAY_SONG("REP-01", "No se pudo reproducir una canción", "Se salta la canción o sale el aviso de error", serious = true),
    PLAY_PREPARE_NEXT("REP-02", "No quedó lista por adelantado la siguiente", "La siguiente tarda un poco en empezar"),
    PLAY_RADIO("REP-03", "No se pudo armar la radio o el mix", "Suena solo la canción elegida, sin parecidas después"),
    PLAY_EFFECTS("REP-04", "El teléfono no dejó usar un efecto de sonido", "El ecualizador o los graves no cambian nada"),
    PLAY_BIT_PERFECT("REP-05", "La salida USB no aceptó el audio sin cambios", "Suena, pero no en modo exacto"),
    PLAY_BLUETOOTH_CODEC("REP-06", "Los audífonos bajaron de códec o no se pudo leer cuál usan", "Suena con menos calidad por Bluetooth"),
    PLAY_VISUALIZER("REP-07", "No se pudo leer el sonido para las ondas", "El fondo del reproductor no se mueve con la música"),
    PLAY_SLOW_START("REP-08", "Una canción tardó 5 segundos o más en cargar", "Espera larga antes de sonar o a media canción"),
    PLAY_OTHER_UPLOAD(
        "REP-09",
        "No se encontró la canción en otra subida ni en otra fuente",
        "Se salta una canción que dejó de funcionar",
    ),

    // Letras
    LYRICS_SEARCH("LET-01", "Una fuente de letras no respondió", "Sale \"sin letra\" o tarda"),
    LYRICS_TRANSLATE("LET-02", "No se pudo traducir la letra", "Aviso de que no se pudo traducir"),
    LYRICS_ROMANIZE("LET-03", "No se pudo pasar la letra a nuestro alfabeto", "Se queda en japonés, coreano…"),
    LYRICS_EMBEDDED("LET-04", "No se pudo leer la letra que trae el archivo", "Una canción del teléfono sale sin su letra"),

    // Búsqueda y páginas en línea
    SEARCH_SOURCE("BUS-01", "Una fuente no contestó a la búsqueda", "Faltan resultados"),
    SEARCH_SUGGESTIONS("BUS-02", "No llegaron las sugerencias al escribir", "No salen sugerencias"),
    SEARCH_ALBUM("BUS-03", "No se pudo abrir o guardar un álbum en línea", "El álbum sale con error"),
    SEARCH_ARTIST("BUS-04", "No se pudo cargar una parte de la página del artista", "Faltan canciones o álbumes del artista"),
    SEARCH_QUALITY_OPTIONS("BUS-05", "No se pudieron buscar las calidades de una canción", "Salen menos opciones de calidad"),
    SEARCH_RESULTS("BUS-06", "Falló una parte de la búsqueda en línea", "Solo salen canciones del teléfono"),

    // De dónde sale el audio
    SOURCE_YOUTUBE("FUE-01", "Un plan de YouTube no entregó el audio", "Tarda más: se prueba con otro plan"),
    SOURCE_PUBLIC_SERVERS("FUE-02", "No llegó la lista de servidores públicos", "Nada, mientras los otros planes sirvan"),
    SOURCE_POLICY("FUE-03", "No se pudo leer la lista firmada de fuentes permitidas", "Nada: se usa la última que sirvió"),
    SOURCE_RELATED("FUE-04", "YouTube no dio canciones parecidas", "Radios más cortas o repetidas"),

    // Descargas
    DOWNLOAD_FAILED("DES-01", "Hay descargas que fallaron", "Salen en rojo en Sin conexión"),
    DOWNLOAD_MOVE("DES-02", "No se pudo pasar una descarga a la carpeta Surco", "La canción suena, pero no se ve en el teléfono"),
    DOWNLOAD_UPKEEP("DES-03", "Falló el repaso de las descargas", "Algo elegido para \"Sin conexión\" no se baja solo"),
    DOWNLOAD_COVER("DES-04", "No se guardó la portada de una descarga", "Sin internet, la canción sale sin portada"),
    DOWNLOAD_FILE_MISSING(
        "DES-05",
        "Una descarga terminada ya no tiene su archivo",
        "Dice \"descargada\", pero necesita internet",
        serious = true,
    ),
    DOWNLOAD_RESERVE("DES-06", "No se pudo apartar espacio para bajar", "La descarga puede quedarse a medias"),

    // Tu música
    LIBRARY_SCAN("BIB-01", "No se pudo leer la música del teléfono", "La Biblioteca sale vacía o incompleta", serious = true),
    LIBRARY_FOLDER("BIB-02", "No se pudo leer una carpeta elegida", "Faltan las canciones de esa carpeta"),
    LIBRARY_TAGS("BIB-03", "No se pudieron leer los datos de un archivo", "Una canción sale con el nombre del archivo"),
    LIBRARY_ARTWORK("BIB-04", "No se pudo buscar o guardar una portada", "Una canción sale sin portada"),
    LIBRARY_GENRES("BIB-05", "Los géneros guardados no se pudieron leer", "Se vuelven a buscar solos"),
    LIBRARY_RECOGNITION("BIB-06", "No se pudo reconocer una canción por su sonido", "\"Corregir datos\" no encuentra nada"),
    LIBRARY_DELETE("BIB-07", "No se pudo borrar un archivo del teléfono", "La canción sigue ahí"),
    LIBRARY_IDENTITY("BIB-08", "No se pudo guardar el nombre real de tus archivos", "Las recomendaciones conocen menos tu música"),
    LIBRARY_ANALYSIS("BIB-09", "No se pudo analizar el sonido de una canción", "Esa canción cuenta menos en las mezclas"),
    LIBRARY_SAVE_ONLINE("BIB-10", "No se pudo anotar una canción en línea", "Aviso de que no se pudo abrir la canción"),
    LIBRARY_BETTER_VERSION("BIB-11", "Falló \"Mejorar calidad\" con una canción", "Esa canción se queda con el archivo que tenía"),

    // Listas
    PLAYLIST_REFRESH("LIS-01", "No se pudo poner al día una lista enlazada", "No aparecen las canciones nuevas"),
    PLAYLIST_IMPORT("LIS-02", "No se pudo importar una lista o un respaldo de otra app", "Aviso de que el archivo no sirve"),
    PLAYLIST_EXPORT("LIS-03", "No se pudo exportar una lista", "Aviso de error al guardar"),
    PLAYLIST_COVER("LIS-04", "No se pudo guardar la portada de una lista", "La lista se queda con la portada anterior"),
    PLAYLIST_LINK("LIS-05", "No se pudo leer el enlace de una lista", "Aviso de que el enlace no sirve"),
    PLAYLIST_SUGGESTIONS("LIS-06", "No llegaron sugerencias para la lista", "No salen canciones sugeridas"),
    PLAYLIST_SHARED_SONG("LIS-07", "No se pudo abrir una canción compartida", "Aviso de que no se encontró"),

    // Recomendaciones
    RECO_HOME("REC-01", "No se pudo renovar Inicio", "Inicio muestra lo mismo de antes"),
    RECO_QUEUE("REC-02", "No se pudo seguir la cola sola", "La música se detiene al acabar la cola", serious = true),
    RECO_SIMILAR_ARTISTS("REC-03", "No llegaron artistas parecidos", "Menos música nueva"),
    RECO_GENRES("REC-04", "No se pudo averiguar el género de un artista", "Mezclas menos afinadas"),
    RECO_MOOD("REC-05", "No se pudo armar una mezcla por idioma o ánimo", "El botón no arma la mezcla"),
    RECO_EXPLORE("REC-06", "No cargó una sección de Explorar", "Sale \"No se pudo cargar\" con Reintentar"),
    RECO_ONBOARDING("REC-07", "No se guardaron los gustos del principio", "Inicio empieza sin tus artistas"),

    // Recomendaciones con IA
    IA_KEY("IAM-01", "No se pudo abrir la llave del modelo", "Se recomienda sin IA hasta volver a bajarla"),
    IA_FILES("IAM-02", "Un archivo del modelo está dañado", "Se recomienda sin IA"),
    IA_DOWNLOAD("IAM-03", "No se pudo bajar el modelo", "La descarga del modelo falla"),
    IA_CATALOG("IAM-04", "No se pudo consultar si hay modelos nuevos", "Nada: se usa el que ya está"),

    // Transmitir a la tele o bocina
    CAST_CONNECT("TRA-01", "El aparato no aceptó la conexión", "Aviso de que no respondió"),
    CAST_LOST("TRA-02", "El aparato dejó de contestar", "Se desconecta solo"),
    CAST_SEND("TRA-03", "El aparato no aceptó una canción", "Se la salta o se queda callado"),
    CAST_DISCOVER("TRA-04", "No se pudieron buscar aparatos", "La lista sale vacía"),
    CAST_VIDEO("TRA-05", "Falló el video en el aparato", "El video se detiene"),
    CAST_FILES("TRA-06", "No se pudo preparar la canción o su portada", "Suena sin portada o tarda en empezar"),
    CAST_BROWSER("TRA-07", "No se pudo abrir la página para el navegador", "La dirección no abre"),

    // Video
    VIDEO_SKIP_PARTS("VID-01", "No llegaron las partes que se saltan", "No se saltan los anuncios del video"),
    VIDEO_LOAD("VID-02", "No cargó un video", "Aviso de error en el video"),
    VIDEO_NEXT("VID-03", "No se encontró el siguiente video", "Se queda en el mismo al terminar"),
    VIDEO_PROGRESS("VID-04", "No se guardó por dónde ibas", "El video empieza desde el principio"),
    VIDEO_FILES("VID-05", "No se pudo leer o borrar un video descargado", "Falta un video en la lista"),

    // Tus datos y copias
    DATA_SAVE("DAT-01", "No se guardó la copia en la carpeta Surco", "Nada, pero la copia queda vieja", serious = true),
    DATA_READ("DAT-02", "No se pudo leer la copia de la carpeta Surco", "No se recuperan los datos solos", serious = true),
    DATA_AUTO_BACKUP("DAT-03", "Falló la copia automática", "Nada, pero la copia queda vieja", serious = true),
    DATA_RESTORE("DAT-04", "No se pudo recuperar un respaldo", "Aviso de que no se pudo", serious = true),
    DATA_WATCH("DAT-05", "Se dejó de seguir la carpeta de datos", "La copia se actualiza menos seguido"),
    DATA_HISTORY("DAT-06", "No se anotó una escucha", "Falta una reproducción en tu historial"),
    DATA_DATABASE("DAT-07", "La base de datos tiene un daño", "Puede faltar música, listas o Me gusta", serious = true),
    DATA_KEY_LOST("DAT-08", "El teléfono perdió la clave de tus datos", "La app empieza vacía y ofrece recuperar", serious = true),
    DATA_LOST("DAT-09", "La base de datos se dañó y no abre", "La app empieza vacía y ofrece recuperar", serious = true),

    // Actualizaciones
    UPDATE_CHECK("ACT-01", "No se pudo preguntar si hay versión nueva", "No sale el aviso de actualizar"),
    UPDATE_INSTALL("ACT-02", "No se pudo bajar o instalar la versión nueva", "Aviso de que falló la actualización"),

    // El teléfono
    PHONE_LOW_SPACE("TEL-01", "Queda muy poco espacio", "Fallan descargas y copias"),
    PHONE_BATTERY_LIMIT("TEL-02", "Android puede cortar Surco en segundo plano", "La música se puede parar con la pantalla apagada"),
    PHONE_NO_PICKER("TEL-03", "El teléfono no tiene con qué elegir archivos", "Aviso de que no hay selector de archivos"),
    ;

    val area: ErrorArea get() = ErrorArea.valueOf(code.substringBefore('-'))

    companion object {
        fun of(code: String): ErrorCode? = entries.firstOrNull { it.code == code }
    }
}
