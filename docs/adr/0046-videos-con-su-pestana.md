# ADR 0046: Videos con su pestaña, el video en chiquito y la búsqueda que perdona errores

Estado: en prueba en Surco Exp (27 de diciembre de 2026). Pedida por el dueño: "una mini versión de YT […] más accesible y
que se base en las recomendaciones de los videos que uno haya buscado", con Videos en el lugar de "Sin conexión" y la
búsqueda perdonando errores al escribir. Eligió, entre tres propuestas en imagen, la primera ("Como YouTube, pero simple")
más el video en chiquito de la segunda. Reemplaza de ADR 0019 que los videos fueran una función oculta y con su propia
búsqueda dentro de `VideoActivity`.

## Decisión

1. **Barra: Inicio · Biblioteca · Videos · Explorar.** Lo que tenía "Sin conexión" va completo a Biblioteca → Descargas
   (`OfflineRoute`, que la app le pasa a `feature:library`: los módulos de pantallas no se conocen entre sí). El botón de
   videos de Inicio se quita. La pestaña siempre está: tuvo un interruptor en Ajustes unas horas y el dueño pidió quitarlo
   ("que esté por defecto siempre prendido") y dejar solo "Saltar patrocinios". `hiddenVideos` y `showVideos` se conservan en
   el archivo de ajustes, pero ya no se leen.
2. **Un solo video abierto para toda la app** (`VideoSession`, `@Singleton`). `VideoActivity` lo enseña en grande y
   `MiniVideo` en chiquito sobre las pantallas de Surco. Pasar de uno a otro solo cambia la superficie del mismo
   reproductor, así que no se corta. Atrás o ⌄ lo dejan en chiquito; la ✕ lo cierra.
   - **Al salir de Surco flota solo** (`FloatingWindow`), esté en grande o en chiquito, si se está viendo o cargando; en
     pausa o con "Solo audio", no. Desde Android 12 la ventana entra sola (`setAutoEnterEnabled`) y, donde el teléfono no
     la pasa, la abre `onUserLeaveHint`. Atrás en Inicio también es salir (`FloatOnBack`). Lo único que no flota es deslizar
     por la barra de gestos para cambiar directo de app: Android no lo permite ahí y el video se queda en pausa.
   - Con el chiquito es `MainActivity` la que pasa a la ventana flotante, para que sea la misma imagen y no parpadee: el
     video la llena y lo demás se queda medido como estaba, sin dibujarse (`asideWhile`). Por eso cambia de tamaño y gira
     sin rehacerse (`configChanges`), y las barras del teléfono siguen al tema en uso y no al del arranque
     (`ThemedSystemBars`).
   - Para que el paso se vea limpio: el video en grande es siempre la misma vista (con una por tamaño parpadeaba en negro) y
     la ventana sale de un cuadro no más chico que ella (`shrinkFrom`); si no, Android enseña el ícono de la app.
   - Pasar del chiquito al grande no es salir de Surco: `VideoActivity` se abre con `FLAG_ACTIVITY_NO_USER_ACTION`.
   - Con la pantalla apagada se pausa, salvo "Seguir sonando con la pantalla apagada" o "Solo audio".
3. **Recomendaciones sin preguntar de más.** Cada búsqueda guarda lo que contestó YouTube y cada video abierto guarda sus
   relacionados, que ya venían con él (`video_topics`, `video_topic_videos`, base v18). "Para ti" (`VideoFeed.mix`) toma un
   video de cada tema por vuelta, primero los recientes y los repetidos, sin los ya vistos. Deslizar hacia abajo pide otros
   de **una** búsqueda como mucho cada minuto: YouTube bloquea un rato a quien pregunta mucho.
4. **Todo queda en el teléfono**, en la base cifrada: hasta 30 búsquedas y 30 videos abiertos. No va en los respaldos ni en
   los reportes y se borra en Videos → Historial.
5. **La búsqueda de música perdona errores** (`SpellFix`). Se compara lo escrito con las sugerencias de YouTube Music, que
   ya se piden al escribir y vienen bien escritas: si se parece, se busca otra vez corregido y se avisa ("Resultados de
   «shakira»", con "Buscar «shakria»" para dejarlo tal cual). Sin internet se compara con las palabras de la biblioteca. En
   Videos lo corrige YouTube.

## Consecuencias

- Nadie empieza con recomendaciones: la primera vez se ve una explicación y, desde la primera búsqueda, se llena.
- Las recomendaciones envejecen con lo guardado; se renuevan al buscar, al abrir videos y al deslizar.
- `VideoActivity` ya no tiene búsqueda ni lista: siempre abre un video (enlaces compartidos incluidos).
