# ADR 0045: la calidad a la vista, los audífonos a su máximo y «Mejorar calidad»

Estado: hecho en la 3.0.2 (25 de diciembre de 2026). Lo de los códecs falta probarlo en un teléfono con audífonos LDAC.

## Contexto

La calidad de lo que suena solo se veía en una hoja escondida, y decía cómo era el archivo, no lo que llega a los oídos.
Con audífonos Bluetooth lo decide el códec, que Android elige solo y casi nunca en su máximo. Además, mucha música del
teléfono está en MP3 de 128 kbps, y «Opciones de calidad» solo busca una mejor canción por canción.

## Decisión

### La calidad a la vista

1. Debajo de la línea de reproducción va una etiqueta con el nivel (Hi-Res, Sin pérdida, Alta, Estándar, Baja). Al tocarla
   sale el camino: canción → teléfono → salida.
2. `AudioPath` (`core/domain`) arma ese camino con lo que de verdad se sabe: el formato del archivo, lo que recibe Android
   y el códec en uso. Lo que no se sabe no se pinta, y se señala cuál de los tres pasos es el que limita.
   Los kbps son siempre el promedio (lo que pesa entre lo que dura): algunos servidores anuncian el máximo, y el mismo
   archivo salía con 147 en la lista y con 129 ya descargado.

### Los audífonos a su máximo

3. Android deja leer y pedir el códec A2DP con `getCodecStatus` y `setCodecConfigPreference`, que no son API pública. Se
   llaman por reflexión y hacen falta `BLUETOOTH_CONNECT` y estar vinculado con esos audífonos (`CompanionDeviceManager`,
   una sola vez, con el diálogo de Android). Si algún teléfono no los trae, la app se comporta como siempre.
4. La preferencia dura hasta que se desconectan, así que se pide una vez en cada conexión (`CodecAsks`): solo LDAC o aptX
   HD, a la frecuencia más alta que admitan los dos. Cada cambio corta el sonido un segundo: si Android no hace caso no se
   insiste, y si el usuario lo cambia por su cuenta se respeta.
5. En Ajustes → Tus audífonos se elige: máxima (LDAC a 990 kbps), sin cortes (LDAC que se adapta a la señal) o lo que
   decida Android.

### «Mejorar calidad»

6. Recorre toda la música del teléfono, empezando por la que peor suena, y guarda lo que encuentra de cada canción (tabla
   `quality_checks`, base 16; la 17 agrega `autoDelete`). Se puede cortar en cualquier momento y sigue donde iba. Las que ya
   están en Alta van por su lado, a la vez que las demás: por ellas no se pregunta en YouTube.
7. Respeta «Descargar solo con Wi-Fi» y va despacio a propósito: a quien no inicia sesión YouTube le admite unas 1000
   peticiones de reproductor por hora y, si se pasan, bloquea la conexión un rato y deja de sonar la música en línea. Empieza
   una canción cada 6 s (1 s las que ya están en Alta): unas 600 por hora. Con 3 canciones seguidas a medias, descansa 10
   minutos en vez de insistir. Al principio eran unas 260 canciones y 520 peticiones de reproductor por hora, porque cada una
   pedía también el de «YouTube directo», que solo tiene AAC; ahora se le pregunta solo si los demás no dieron nada. Las
   búsquedas por nombre sí suben a la par de las canciones.
   - **Desde Android 14 es una transferencia pedida por el usuario** (`JobQualityReviewWork`, `QualityReviewJob`); antes, un
     trabajo de WorkManager en primer plano (`dataSync`). Ese seguía con el teléfono dormido (aunque Android anotara que lo
     detuvo, `device_idle`), pero si se interrumpía ya no volvía: un descanso o un corte de red lo terminaban, y un trabajo
     normal no puede empezar mientras el teléfono duerme. En el emulador (Android 16, 25/12), dormido, bastaron 5 segundos sin
     red para que se quedara parado. Una transferencia sí puede volver a empezar dormido y no gasta el cupo de trabajos de
     Android 16. Android solo la acepta con la app a la vista; si no, corre como trabajo normal.
   - **Su número de trabajo queda fuera de los de WorkManager** (`WORK_MANAGER_JOB_IDS`): Android guarda un solo trabajo por
     número, y cada descarga gasta uno nuevo.
   - **Si se va la red, espera un minuto** antes de dejarlo para después, y la canción que se estaba buscando no gasta uno de
     sus 3 intentos.
   - **Solo se queda en pausa si se pausa** (`ReviewRequest`, 26/12). Varias marcas cierran la app a la fuerza al quitarla de
     Recientes, y con eso Android borra su trabajo: al volver decía «En pausa» y había que tocar «Seguir» cada vez. Lo que se
     pidió se guarda aparte del trabajo y, con la app otra vez a la vista, sigue sola (`QualityImprover.resume`). Android no
     deja que una app cerrada a la fuerza haga nada hasta que se abra. Si las páginas dejaron de contestar con la app a la
     vista, abrirla de nuevo no les insiste antes de los 10 minutos; si fue con la app fuera de la vista puede que el teléfono
     la dejara sin red, y sigue de inmediato.
   - **Las canciones que llegan mientras busca también entran.** Se trabajaba con la lista del principio: al terminarla
     quedaban pendientes las nuevas y la pantalla decía «En pausa». Las que llegan después de terminar se buscan al abrir la
     pantalla.
8. `findBetter` es una búsqueda aparte de «Opciones de calidad»: solo ofrece versiones de la misma grabación y de un nivel
   superior. **La búsqueda en FLAC (ADR 0036) queda fuera**: es una página de terceros protegida contra robots, y cientos de
   preguntas seguidas harían que dejara de contestar para todo. Sigue disponible canción por canción.
   Una respuesta puede quedar **a medias** (`BetterVersions.complete`): si el plan bueno falló, lo que dé el de respaldo se
   ofrece, pero se vuelve a preguntar más tarde, hasta 3 veces. Con una en Alta ya no se insiste.
9. Nada cambia hasta que el usuario elige. Llegan todas palomeadas y en la calidad más alta que se encontró.
10. **La versión nueva reemplaza a la de antes** (pedido del dueño, 25/12: «quiero que con lo de mejorar calidad, se elimine
    las canciones anteriores»). Al principio el archivo de antes se quedaba y había que borrarlo a mano, y mientras tanto cada
    canción salía dos veces en la biblioteca. Cuando una descarga termina:
    - Sus listas, su Me gusta, su historial y su letra pasan a la nueva (`QualityDao.replace`), y también su lugar en la cola
      (`PlayQueue`, `LiveQueue`). La canción que está puesta no se toca: espera a que se pase a otra, y 30 s más por el fundido.
      Con el reproductor apagado se cambia la cola guardada, sin encenderlo. La portada es la de la versión nueva.
    - `ReplacedFiles` borra el archivo de antes. No se puede deshacer, así que primero lee el archivo nuevo: tiene que estar en
      el teléfono, abrirse, durar lo mismo (±8 s) y ser de mejor nivel. Si algo no cuadra, el de antes se queda, no se ofrece
      borrarlo (puede ser el único bueno) y se vuelve a mirar al abrir la app.
    - Si la nueva es la misma canción en otro formato, su archivo cambia mientras suena. Al adelantarla, el reproductor leía la
      mitad del nuevo, la daba por dañada y pasaba a la siguiente; ahora la abre desde el principio y sigue en el mismo segundo
      (`SameFileResolver`).
    - Los archivos del teléfono se borran sin preguntar solo con «Acceso a todos los archivos» o si están en una carpeta
      elegida (`ContentPhoneFiles`). Sin eso, Android exige que lo acepte el usuario: salen juntos en una tarjeta con un botón,
      y Android pregunta una sola vez. Antes de borrar se compara el tamaño, porque Android puede volver a numerar sus canciones.
    - Lo que se cambió cuando la app prometía no borrarlo (`autoDelete` = 0) sigue en esa tarjeta: no se borra solo.
11. Las descargas que se recuperan de la carpeta de Surco no siempre saben su formato: antes de contar o buscar, se lee de su
    propio archivo (`MissingFormats`).

### Menos Ajustes

12. Se quitan «Letras» (el orden de las fuentes: siempre se usan todas) y la pantalla de licencias. Las licencias GPL,
    Apache, MPL, MIT y BSD obligan a entregar sus avisos: van en `app/src/main/assets/licencias-de-terceros.txt` y el aviso
    de privacidad las menciona. Al agregar una biblioteca hay que sumarla ahí.

### Hi-Res (26/12)

13. «Solo Hi-Res» no encontraba las descargas: su formato está en su archivo (tabla `downloads`) y el filtro miraba el de la
    canción, que en una de internet está vacío. Las canciones ya salen con el de su archivo (`TrackRow.file`). Un ALAC, que
    Android dice que es «audio/mp4» igual que un AAC, se reconoce por sus bits y su peso (`LocalTrackSync.refineMimeType`).
14. En línea hay Hi-Res en dos lugares: Internet Archive (conciertos y música de licencia libre, unos 64 000 discos con
    «24bit Flac») y la búsqueda en FLAC. El primero no decía sus bits, así que salía como «Sin pérdida» o se quitaba por
    repetido. En la segunda solo se abren dos resultados: ahora, si más abajo hay uno del mismo título que por lo que pesa no
    cabe en un CD, se abre ese en vez del segundo. Son las mismas dos páginas de siempre.
15. Con el perfil Alta se sigue prefiriendo la calidad de CD; si solo hay Hi-Res, se usa con Wi-Fi y no con datos.
16. «Opciones de calidad» recibe la dirección de la canción que se tocó (`ARG_URI`) y sus propios formatos salen sin buscarla.
    Antes solo recibía el nombre y la volvía a buscar: una de un concierto de Internet Archive no se hallaba ni a sí misma y
    decía «No se encontró otra versión». Con el Opus de YouTube o con Hi-Res ya no hace falta buscar en esa misma fuente.
17. El buscador de Internet Archive mira la ficha del disco, no los nombres de sus canciones. Medido el 26/12 con discos de
    sellos libres: por «artista título» salieron 3 de 19 en 24 bits y 5 de 15 en calidad CD; por su artista, 11 y 9. Por eso
    `SourceProvider.songsBy` lee hasta 8 discos sin pérdida de ese artista, a la vez que se busca por nombre, y cada artista
    se pregunta una sola vez. Solo en la colección de sellos (`netlabels`), que Internet Archive revisa: como «Mejorar
    calidad» borra el archivo de antes, no puede fiarse de lo que sube cualquiera. Si la canción la subió otro canal, se usa
    el artista que dice el título.

## Consecuencias

- Con música comercial, lo normal es llegar a Alta (Opus de 160 kbps); sin pérdida, solo si alguna fuente libre la tiene.
  Hi-Res de música comercial, casi nunca: YouTube no lo tiene y las tiendas lo cobran.
- Las listas no se rompen: quien tenía la canción vieja ve la nueva en el mismo lugar.
- La reflexión de los códecs puede dejar de funcionar en un Android futuro. Falla en silencio y queda anotada en el
  registro de diagnóstico, sin el nombre ni la dirección de los audífonos.

## Relacionado

ADR 0008 (audio Hi-Res y calidad), 0024 (descargas a prueba de fallas), 0036 (FLAC primero), 0038 (registro de diagnóstico).
