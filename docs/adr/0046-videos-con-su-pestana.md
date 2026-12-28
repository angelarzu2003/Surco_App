# ADR 0046: Videos con su pestaña, el video en chiquito y la búsqueda que perdona errores

Estado: en prueba en Surco Exp (27 de diciembre de 2026). Pedida por el dueño: "una mini versión de YT […] más accesible y
que se base en las recomendaciones de los videos que uno haya buscado", con Videos en el lugar de "Sin conexión" y la
búsqueda perdonando errores al escribir. Eligió, entre tres propuestas en imagen, la primera ("Como YouTube, pero simple")
más el video en chiquito de la segunda. Reemplaza de ADR 0019 que los videos fueran una función oculta y con su propia
búsqueda dentro de `VideoActivity`.

## Decisión

1. **Barra: Inicio · Biblioteca · Videos · Explorar.** Lo que tenía "Sin conexión" va completo a Biblioteca → Descargas
   (`OfflineRoute`, que la app le pasa a `feature:library`: los módulos de pantallas no se conocen entre sí). El botón de
   videos de Inicio se quita. Ajustes → "Mostrar Videos" (`showVideos`, encendido) quita la pestaña; el ajuste viejo
   `hiddenVideos` se conserva en el archivo pero ya no se lee.
2. **Un solo video abierto para toda la app** (`VideoSession`, `@Singleton`). `VideoActivity` lo enseña en grande y
   `MiniVideo` en chiquito sobre las pantallas de Surco. Pasar de uno a otro solo cambia la superficie del mismo
   reproductor, así que no se corta. Atrás o ⌄ lo dejan en chiquito; la ✕ lo cierra.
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
