# ADR 0021: 1.6.0, los videos completos

## Contexto
Después de 1.5.0 el usuario pidió las siete mejoras de video pendientes: subtítulos, doble toque, seguir donde lo
dejaste, solo audio con la pantalla apagada, descargas, capítulos y más resultados. Durante el trabajo pidió además la
descripción en el idioma original, un botón visible de ventana flotante, y que esa ventana siga aunque se cierre
Sonora.

## Decisión
- **Reproductor de toda la app** (`VideoPlayerHolder`, singleton): lo comparten la pantalla y `VideoPlaybackService`
  (MediaSessionService con su propia notificación, id 2002 y canal `video_playback`, para no pisar la de la música).
  `VideoSources` arma los intentos (imagen + sonido + subtítulos → 360p → HLS) con título, canal y miniatura para la
  notificación.
- **Subtítulos**: NewPipe los lista en TTML; YouTube da el mismo subtítulo en WebVTT cambiando `fmt=vtt` en la
  dirección (`asWebVtt`). Van como pistas de texto (`SubtitleConfiguration`) y se eligen en el botón CC. Primero los
  del canal, después los automáticos ("Inglés (automáticos)").
- **Doble toque** (`DoubleTapSeeker` en el `PlayerView`): a la izquierda atrasa 10 s y a la derecha adelanta. Cada
  toque extra mientras se ve el aviso suma otros 10 s. Un toque sigue mostrando u ocultando los controles. Android
  llama a `onDoubleTap` antes que a `onDown` en el segundo toque; se ignora ese `onDown` para no contar doble.
- **Seguir viendo** (`video_history`, BD 10; `RoomVideoHistory`): guarda la posición cada 5 s y al salir. Al
  reabrir el video sigue ahí, con un aviso y el botón "Desde el inicio". Casi al final cuenta como visto (0). Se
  guardan 500 y se muestran 100, con su barrita de progreso, en la búsqueda vacía. Los en vivo no guardan posición.
- **Solo audio** (opción en la hoja de calidad, guardada): el servicio se inicia mientras la pantalla se ve (Android
  no deja iniciarlo después). Al apagar la pantalla o abrir otra app se desactiva la pista de video y sigue el
  sonido. Si la opción está apagada, se pausa.
- **Descargas** (`VideoDownloadWorker`, servicio en primer plano de WorkManager): imagen y sonido por trozos de 4 MB,
  unidos sin recodificar con `MediaMuxer`. H.264 + AAC va en MP4 (hasta 1080p) y VP9 + Opus en WebM (1440p/4K). AV1 se
  excluye. Se guardan en Películas/Sonora (MediaStore). Al terminar, la notificación abre el video. El permiso de
  notificaciones se pide al descargar (Android 13+).
- **Capítulos**: los de YouTube (`streamSegments`), en la lista bajo la descripción; tocar uno salta ahí.
- **Más resultados**: `VideoSource.more` con la continuación de NewPipe (opaca en `VideoPage.next`). Se piden al
  acercarse al final, sin repetir videos.
- **Idioma original**: YouTube traduce título y descripción al idioma del teléfono. El idioma original es el de la
  pista de audio original. Si difiere, se pide el texto con esa localización (`forceLocalization`) mientras el video
  ya suena.
- **Ventana flotante**:
  - Botón en el reproductor y en los botones de abajo.
  - Desde Android 12, `setAutoEnterEnabled` mientras suena: entra sola al salir.
  - Cerrarla con la ✕ detiene el video.
  - `VideoActivity` vuelve a tener tarea propia (`singleTask`, `taskAffinity`, sin aparecer en recientes): Android
    cierra la ventana junto con la tarea de la que salió, y así cerrar Sonora ya no la cierra.
  - Atrás vuelve a Sonora a mano (`leaveToSonora`, como tocar su ícono).
  - Abrir Videos con la ventana flotante activa la devuelve a pantalla completa, en lugar de abrir una segunda pantalla
    que compartiría el reproductor.
- **En vivo (HLS)**: una sola calidad (`setForceHighestSupportedBitrate`). El decodificador del emulador (y algunos
  de teléfonos) mostraba la imagen rota al cambiar de resolución en plena reproducción.
- **Descripción**: además de etiquetas y `&amp;`, se decodifican `&apos;` y las entidades numéricas.

## Consecuencias
- Probado en la variante `benchmark` (R8):
  - historial y seguir viendo;
  - doble toque;
  - capítulos;
  - subtítulos en inglés;
  - descarga a 144p (MP4 válido: H.264 + AAC, 213 s);
  - audio con la pantalla apagada;
  - ventana flotante con el botón, al salir y cerrando Sonora desde recientes;
  - más resultados;
  - un video en vivo.
- El idioma original de la descripción solo se detecta en videos con pistas de audio marcadas (los doblados). En los
  demás se muestra lo que entregue YouTube.
