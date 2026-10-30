# ADR 0019: 1.4.0, videos de YouTube (función oculta)

## Contexto
El usuario pidió una función oculta, que se active desde un menú, para ver videos de YouTube por enlace o por nombre,
con pantalla completa y opciones de calidad. Es para uso personal: Sonora es un reproductor de música y esto no debe
estorbar a quien no lo active.

## Decisión
- **Activación**: Ajustes → Avanzado → "Videos de YouTube" (`hiddenVideos`). El interruptor solo se ve con el modo
  técnico encendido, o si ya está activado (para poder apagarlo). Activado, Inicio muestra un botón de videos
  (`LocalVideosEnabled`) y un enlace de video compartido a Sonora se abre en el reproductor de videos (un enlace de
  lista sigue yendo a "Importar").
- **Módulo `feature:video` con su propia Activity** (`VideoActivity`, tarea aparte): gira sin recrearse, oculta las
  barras del sistema en pantalla completa y pasa a ventana flotante (PiP) al salir con un video sonando. Así no se
  mezcla con la barra inferior ni el mini reproductor de música.
- **Datos** (`VideoSource` → `NewPipeVideoSource`, el motor del Plan A): búsqueda de videos (no canciones), y por
  video sus calidades de solo imagen (144p a 4K, H.264/VP9/AV1), el mejor audio, el 360p con sonido y la lista HLS.
  `VideoLinks.videoId` reconoce watch, youtu.be, shorts, live, embed, music.youtube y un id suelto.
- **Reproducción**: ExoPlayer propio en el ViewModel; imagen + sonido con `MergingMediaSource`. Si falla, prueba
  360p con sonido y luego HLS (los videos en vivo solo traen HLS). Pide el foco de audio: la música se pausa sola.
- **Calidad**: una opción por resolución, solo las que el teléfono decodifica (`MediaCodecList`), prefiriendo H.264
  (hardware en todos). "Automática": hasta 1080p con Wi-Fi y 480p con datos. La que elige el usuario se mantiene para
  los siguientes videos. La hoja muestra códec y MB por minuto (con el bitrate promedio, no el pico).
- **Por trozos** (`ChunkedDataSource`): YouTube frena las descargas abiertas ("bytes=0-") a ~2.4 Mbit/s, casi la
  velocidad de un video 1080p: tardaba 15–26 s en arrancar y se cortaba. Pedidos de 4 MB llegan a ~15 Mbit/s (a
  partir de ~16 MB vuelve a frenar). El reproductor ve un archivo; el tamaño total sale de `Content-Range`.
  Además arranca con 1 s de búfer. En el emulador: de 15–26 s a ~7 s (en un teléfono real, menos).
- **Pantalla completa**: girar el teléfono, o el botón del reproductor (gira a horizontal; en videos verticales solo
  ocupa toda la pantalla). Atrás sale de pantalla completa; al salir con el botón se fija vertical hasta que el
  teléfono vuelva a estar vertical (`OrientationEventListener`) y luego sigue el giro automático.

## Consecuencias
- Dependencias nuevas: `media3-ui` (PlayerView con velocidad y subtítulos) y `media3-exoplayer-hls`.
- Depende de NewPipe igual que el Plan A: si YouTube cambia algo, se arregla subiendo NewPipe.
- Probado en la variante `benchmark` (R8): búsqueda, enlace, 1080p, cambio de calidad, giro, atrás y ventana flotante.
