# ADR 0032: reproductor y lista de reproducción como YouTube Music

Estado: aceptada (versión 1.9.0, sin publicar).

## Contexto

El dueño pidió un reproductor como el de YouTube Music, según su video `demostracion.mp4`:
- portada grande con bordes redondeados;
- título y artista en chico;
- botón "Letra";
- línea de avance sin círculo;
- aleatorio, anterior, pausa, siguiente y repetir;
- abajo, una rayita que al subirla encoge la portada hacia arriba a la izquierda y muestra toda la lista, con
  "Guardar" y "Descargar" para lo que viene de internet.

## Decisión

- **Detalles:**
  - el título va en `titleMedium` y el artista, pegado debajo, en `bodyMedium`;
  - "Letra" es un botón con texto (antes era solo un ícono);
  - el orden de los controles ya era el pedido y no cambió.
- **`SeekLine`:** una línea de 3 dp que se llena hacia la derecha.
  - No tiene círculo.
  - Se toca o se arrastra en una franja invisible de 24 dp, y mientras se arrastra se engrosa a 5 dp.
  - Lleva semántica de progreso, así que TalkBack puede moverla.
- **Rayita (`QueueGrip`):**
  - en vertical, abajo del reproductor, con "A continuación";
  - arrastrarla hacia arriba (48 dp) o tocarla abre la lista; en la lista, hacia abajo la cierra;
  - Atrás también cierra la lista antes que el reproductor.
- **Lista abierta (`ExpandedQueue`):**
  - `SharedTransitionLayout` + `AnimatedContent`, con la portada como elemento compartido: se encoge con animación
    hasta 48 dp arriba a la izquierda, junto al título y al botón de pausa;
  - debajo, un panel con:
    - **Guardar**, que pone la cola en una lista sin descargar (las canciones en línea siguen marcadas con su fuente);
    - **Descargar lo que falta**, que solo aparece si hay canciones de internet sin descargar;
    - los filtros **Todo / Música conocida / Música por descubrir**;
    - la cola, con asa para reordenar.
  - La cola es `QueueList`, separada de `QueueSheet`, que en horizontal se sigue usando como hoja.
- **Música conocida:**
  - es lo que está en el teléfono, lo descargado, lo que tiene Me gusta o ya sonó alguna vez
    (`LibraryRepository.playedAmong`);
  - el resto es "por descubrir";
  - con un filtro activo no se reordena arrastrando: el menú mueve la canción dentro de la cola completa.
- **Mixes:** siguen igual. La cola se llena con canciones relacionadas (`RelatedTracksSource`).

## Consecuencias

- Al abrir la lista, deslizar hacia abajo ya no cierra el reproductor, porque lo usa la lista. Se cierra con la flecha
  o con Atrás.
- No se muestra "Reproduciendo de <origen>" como en YouTube Music: la cola no guarda de dónde vino. Queda para otra
  versión.
- Pruebas: `QueueViewModelTest`. `FullPlayerTest` (controles, portada y deslizar) sigue pasando.
