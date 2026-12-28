# ADR 0014: Búsqueda por relevancia, pestañas que vuelven al inicio, carátulas y modo técnico

## Contexto
Probando la 1.0 aparecieron cinco problemas:
- Al buscar "lady gaga", los covers de Audius salían antes que las canciones de Lady Gaga en YouTube.
- Al tocar una pestaña se restauraba la subpantalla donde te habías quedado (Ajustes, Opciones de calidad). Por
  eso Inicio "volvía a Ajustes" y la burbuja de la barra desaparecía.
- Algunas canciones mostraban una foto personal como carátula.
- "Opciones de calidad" mostraba solo Opus 160 y AAC 128, cada uno dos veces.
- Ajustes mezclaba lo de todos los días con lo técnico.

## Decisión
- **Relevancia** (`SearchRelevance`, dominio): puntaje por artista exacto, artista que contiene la frase, título
  exacto, todas las palabras en el artista y título que contiene la frase. Los covers, remixes, karaoke, etc. bajan
  cuando el artista no es el buscado. En línea se ordena cada fuente y las fuentes por su mejor resultado. En local
  se ordenan canciones y artistas. Los empates conservan el orden del catálogo.
- **Pestañas**: `navigate(tab) { popUpTo(inicio); launchSingleTop }`, sin `saveState`/`restoreState`. Cada pestaña
  abre siempre su pantalla principal. La burbuja se queda en la pestaña dueña mientras hay una subpantalla encima.
- **Carátulas**: si un archivo no trae carátula, MediaStore (`albumart`) usa cualquier `.jpg` de la carpeta. Eso
  explica la foto personal. "Buscar carátulas" (Ajustes → Biblioteca) revisa con `MediaMetadataRetriever` qué
  canciones no la traen y busca su portada en Deezer (sin clave, 50 consultas cada 5 s) o, si no, en iTunes Search
  (sin clave, unas 20 por minuto).
  - Solo se acepta con título y artista iguales (`TrackMatcher`). Sin artista no se busca.
  - El resultado se guarda en `artwork_overrides` (v6, migración automática). `null` significa la carátula de Sonora.
  - `LocalTrackSync` lo aplica en cada escaneo.
  - Las canciones de un álbum comparten la consulta.
  - Un fallo de red o de cuota no se guarda: esas canciones se reintentan la próxima vez.
- **Calidades**: todas las variantes de cada fuente, una por códec y bitrate nominal, y una vez por fuente aunque
  haya dos videos de la misma canción. Al descargar se toma el formato del mismo tipo con el bitrate más cercano al
  elegido. Antes, un 48 contra un 50 hacía caer en el mejor.
- **Modo técnico** (`AppSettings.technicalMode`, apagado por defecto). Oculta NewPipe, yt-dlp y Piped, las claves de
  Last.fm y AcoustID, el offload, el USB bit-perfect, el cifrado de descargas, la caché y el Diagnóstico.
- **Animaciones**:
  - Transiciones del NavHost según la dirección de la pestaña; las subpantallas entran desde la derecha.
  - `GlassChipGroup`: la cápsula de vidrio se desliza y se estira con un resorte entre chips.
  - El contenido de Biblioteca entra desde el lado de la pestaña elegida.

## Correcciones posteriores (mismo día)
- **Barra de progreso**: el punto (10 dp) quedaba ~3 dp arriba de la pista (4 dp), porque Material acomoda punto y pista
  por separado. Ahora ambos van en cajas de 20 dp centradas (`MinimalSlider`).
- **Burbuja en subpantallas**: arreglada con la pestaña dueña (arriba). Dentro de un género de Explorar sigue en
  Explorar.
- **Tirones al entrar a subpantallas**. Medido con `gfxinfo` y Perfetto en la variante `benchmark` (como el release).
  - En cada cuadro de la transición, el hilo de dibujo gasta ~20 ms en las capas del vidrio líquido.
  - La primera vez que se abre un género, armar la lista toma ~110 ms: es código que no estaba en el Baseline Profile
    y corre interpretado.
  - Cambios hechos:
    - El desvanecido de cada destino (`screen` en core/ui) y de las pestañas de Biblioteca usa
      `CompositingStrategy.ModulateAlpha`, sin capa fuera de pantalla. En el emulador no hubo diferencia medible, pero
      en el teléfono son dos capas de pantalla completa menos por cuadro.
    - El recorrido del Baseline Profile ahora abre un género, las pestañas de Biblioteca, Búsqueda y Ajustes (más
      tolerante a nodos que cambian a media transición). El perfil pasó de 14 800 a 15 323 reglas: Ajustes, Búsqueda,
      Biblioteca, `GlassChipGroup` y la navegación nueva quedan precompilados.
  - La versión anterior usaba el desvanecido por defecto de Navigation (700 ms); ahora es un deslizamiento de 320 ms.
  - Medición final, primera entrada a un género con la app en frío, emulador recién arrancado:
    - Con el perfil: mediana de 24–30 ms y el 1 % más lento de 81–150 ms.
    - Sin precompilar: mediana de 26–31 ms y el 1 % más lento de 113–150 ms.
    - Los 109 ms de mediana medidos antes se debían en gran parte al emulador, saturado tras 8 h y con compilaciones
      en paralelo.
    - Se confirma en un teléfono real.

## Agregado en 1.1.1
- **Carátulas descargadas**:
  - Se guarda la imagen y no solo su URL: `ArtworkStore` (`files/artwork/<sha1 de la URL>.jpg`), con un `file://`
    ligado a la canción. Sin red se sigue viendo.
  - Deezer `cover_big` / iTunes a 500 px, unos 50 KB cada una; las canciones de un álbum comparten el archivo.
  - Si la etiqueta no trae artista, se separa "Artista - Título" del nombre del archivo (`searchNames`) y se limpian
    adornos como "(Official Video)".
  - Las ligadas solo por URL en 1.1.0 se descargan en la siguiente búsqueda, y las imágenes que ya no usa ninguna
    canción se borran.
  - ⋮ → "Buscar carátula" hace lo mismo para una sola canción, aunque ya tenga una.
- **Eliminar del teléfono**:
  - Android 11+: `MediaStore.createDeleteRequest`, con la confirmación del sistema.
  - Android 10: confirmación propia y `RecoverableSecurityException`.
  - Android 8–9: `WRITE_EXTERNAL_STORAGE` con `maxSdkVersion` 28.
  - Después se quitan de la cola y se reescanea.
- **Reordenar con pulsación larga**:
  - Las listas ya lo hacían.
  - Se agregó a la cola (antes solo con el asa) y a "Me gusta": columna `feedback.position` (v7, migración
    automática). Las recién marcadas van arriba y después el orden que eligió el usuario.

## Corregido en 1.1.2 ("solo escaneó 58 de 500")
- **Trabajo en segundo plano.** La búsqueda corría en un proceso atado a la app, y Vivo y otras marcas lo cortan al
  salir o apagar la pantalla. Ahora es un trabajo de WorkManager (`ArtworkWorker`) que corre como servicio en primer
  plano `dataSync`, con notificación de progreso. Si el sistema lo detiene, se reintenta y sigue donde iba, porque lo
  revisado queda guardado.
- **Errores por canción.** Antes, cualquier error que no fuera de red (una respuesta JSON rara) detenía todo. Ahora
  esa canción queda pendiente y se sigue con las demás.
- **Pausa por fallas seguidas.** Con 10 fallas seguidas (sin red) se pausa (`Paused`) y WorkManager la reanuda con
  esperas crecientes. Al terminar se informa cuántas quedaron pendientes.
- **Carátula compartida por error.** Los archivos sin etiquetas compartían carátula: Android les pone el nombre de la
  carpeta como álbum, así que todo "Lote/" o "Download/" recibía la de la primera canción. Ahora solo se comparte
  con artista real y un álbum que no sea el nombre de la carpeta. Las canciones distintas sin artista que quedaron con
  la misma imagen se vuelven a buscar solas.
- **En el emulador.** Con 25 archivos "Artista - Canción" en una carpeta y la app en segundo plano: 23 encontradas,
  cada una con su propia portada, y 2 con la de Sonora.

## Límites
YouTube no ofrece más de ~160 kbps (Opus) ni audio sin pérdida. El FLAC solo aparece donde la fuente lo tiene (Jamendo
con licencia de descarga, o tus archivos).

## Verificación
- 13 pruebas nuevas:
  - Relevancia: el caso de Lady Gaga, acentos, palabras completas y empates.
  - Contrato de Deezer e iTunes: coincidencia, tamaño 600 px, sin artista y cuota excedida.
  - Búsqueda de carátulas con la base real: guardar, sobrevivir al reescaneo, reintentar, álbum compartido y sin red.
  - Ajustes: modo técnico y búsqueda de carátulas.
- En el emulador:
  - Las canciones de Lady Gaga salen primero.
  - "Poker Face" ofrece 5 calidades (3,9 / 1,9 / 1,5 / 3,7 / 1,4 MB).
  - Ajustes → Biblioteca → Inicio llega a Inicio.
  - La burbuja sigue visible al ir de Descargas a Inicio.
  - Las carátulas dieron "1 encontrada, 4 con la de Sonora", y "Eres" de Café Tacvba recibió su portada.

## Corregido en 1.1.3 ("Buscar carátulas marca 0 canciones")
- **Causa del 0.** Solo se contaban las canciones nunca revisadas y sin carátula dentro del archivo (después de una
  búsqueda ya no quedaba ninguna), y el total aparecía hasta revisar todos los archivos. Además, con
  `ExistingWorkPolicy.KEEP`, un trabajo esperando un reintento dejaba la búsqueda en "0 de 0" por horas.
- **Ahora recorre todas.** El total es el mismo de "Volver a escanear" (las descargadas de internet ya traen su portada
  y cuentan como reconocidas). Va una por una en el orden de la biblioteca y muestra "Canción N de total: nombre".
  Tocarla reemplaza al trabajo anterior (`REPLACE`) con la hora de la petición (`since`): se reintentan las que no se
  reconocieron antes, y un trabajo que se reanuda no repite las ya revisadas.
- **Reconocer nombres sucios** (`SongNameParser`): quita sitios de descarga ("y2mate.com - "), el id del video,
  calidad ("(MP3_160K)_1"), "_", guiones y puntos pegados ("Deat-of.bachelor-"), y adornos ("Lyrics Letra Español
  English Sub", "(Official Video)", "album version"). Arma varias búsquedas: el nombre latino entre paréntesis
  ("ZUTOMAYO - DARKEN"), el título entre comillas japonesas con su artista, "… by MYTH & ROID", sin el invitado ("ft
  charles x"), y una sin quitar palabras sueltas.
- **El id del video** de los archivos de y2mate se usa para preguntar a YouTube (oEmbed, público y sin clave) el título
  y el canal: "steal_away_ZkxYknDjd64" es "Steal Away" de JD McPherson, no de otro artista.
- **Catálogos**: Deezer → YouTube Music (Plan A o C; su miniatura de canción es la portada del álbum) → iTunes (las
  dos primeras búsquedas; un nombre en japonés o coreano va a la tienda de ese país, que tiene "いのちの食べ方" y no solo
  "Inochi No Tabekata").
- **Confirmación** (`SongMatcher`): el título del resultado debe estar completo en el nombre, perdonando 1–2 letras
  ("Deat" → "Death") y sin reutilizar las palabras del artista ("Eve" de Eve no es "いのちの食べ方 - Eve"). Con el
  artista en el nombre basta una duración parecida (±15 s, hasta 60 s si el video es más largo); sin él, la duración
  casi idéntica (±3 s) y que ningún otro artista tenga esa canción con duración parecida, salvo que el resultado sea
  3 veces más escuchado en Deezer que cualquier otra versión (el original contra sus covers). Remix, en vivo, karaoke,
  cover, versión en español… solo valen si el nombre del archivo también lo dice.
- **Nombre original**: a los archivos sin etiquetas se les pone el título, artista y álbum del catálogo
  (`artwork_overrides` v8 con `found`, `title`, `artist`, `album`, `version`; sobrevive a los reescaneos). Los que traen
  etiquetas conservan su nombre. Lo revisado por la versión anterior de la búsqueda se revisa de nuevo.
- **Sin coincidencia**: si el archivo trae imagen se guarda aparte y se liga solo a esa canción (Android la compartiría
  con toda la carpeta); si no, la de Sonora. Las bien etiquetadas con imagen propia no se buscan.
- **Medición** con los 31 archivos de prueba del usuario (`LiveSongRecognitionTest`, herramienta con
  `-Psonora.liveSongs`): 30 reconocidas, todas correctas; "YO ESTOY JAPI" no está en ningún catálogo. Más
  "Deat-of.bachelor-" → "Death of a Bachelor" (Panic! At the Disco) y "Nota de voz" sin coincidencia. En el emulador:
  "Canción N de 44" (igual que la biblioteca), nombres y carátulas correctos en la lista y en el reproductor.

## Agregado en 1.1.4: cambiar de canción deslizando la portada
- En el reproductor grande, la portada sigue al dedo: **hacia la derecha, la siguiente; hacia la izquierda, la
  anterior** (lo pidió así el usuario). Pasados 72 dp cambia: la portada sale por el lado del gesto y la nueva entra
  por el contrario; si no llega, o no hay siguiente, vuelve con un rebote.
- Deslizar a la izquierda siempre va a la canción anterior (`PlayerViewModel.swipeToPrevious`), aunque la actual lleve
  más de 3 s; el botón ⏮ conserva su comportamiento (volver al inicio). En la primera de la cola va a la última con
  "Repetir todas", o al inicio de la actual.
- Con la letra abierta no hay gesto (la letra ocupa el lugar de la portada). Prueba: `FullPlayerTest` (derecha →
  siguiente, izquierda → anterior, toque corto → nada); en el emulador, Aftermath → Amanecer → Aftermath.

## Corregido en 3.0.2: una foto personal como portada (26/12/2026)
- **Causa.** A toda la música que da Android se le ponía la portada de su álbum (`albumart/<álbum>`). Para darla, Android
  toma el primer archivo del álbum y, si no trae imagen, **cualquier** `.jpg` o `.png` de su carpeta
  (`ThumbnailUtils.createAudioThumbnail`). Además, a los archivos sin etiquetas les pone de álbum el nombre de la carpeta:
  todos los de una carpeta salían con la misma foto, o con la portada de uno de ellos. "Buscar carátulas" lo arreglaba,
  pero solo si alguien la usaba.
- **Ahora** esa dirección cuenta como sin revisar (`TrackQueries.UNCHECKED_COVERS`). Al terminar de leer la música, y sin
  hacerla esperar, `PhoneCoverCheck` abre cada archivo una vez y guarda la portada de esa canción
  (`media/<id>/albumart`) o ninguna:
  1. La imagen que trae el archivo. Las de un álbum que traen la misma comparten la dirección, para que un collage no la
     repita.
  2. Sin imagen, la de su álbum (solo con etiquetas de verdad) o la de la carpeta, si es casi cuadrada (hasta 1.2 a 1;
     una foto mide 4:3 o más) y además se llama como portada (`cover`, `folder`, `front`…) o ahí solo hay ese álbum.
  3. Si no, la nota musical.
- Con el permiso de música no se pueden ver las fotos: solo se pregunta si existe un archivo con esos nombres, y la forma
  se mide en la miniatura que da Android.
- `LocalTrackSync` conserva lo revisado mientras no cambien el archivo ni el de la canción que presta la portada. Lo que no
  se pudo abrir queda sin revisar para la próxima vez. "Volver a escanear" busca otra vez la de las que no tienen.
- Mientras no se revisa, una canción sin etiquetas se enseña con la nota (`Mappers.kt`): así la foto no sale ni en el primer
  arranque después de actualizar.
- Corregir un nombre a mano ya no deja fija la portada de Android.
- La base de datos no cambia (sigue en la 17).
- Descartado: decidirlo al dibujar la imagen. La notificación, el auto y la TV leen la dirección guardada por su cuenta,
  y ahí seguiría saliendo la foto.
- **Comprobado** en el emulador (Android 16), actualizando desde la versión anterior: la foto salía en la Biblioteca y en las
  mezclas de Inicio, y ya no sale en ninguna, ni en la notificación. Se conservan las portadas que trae el archivo, `cover.jpg`
  y `Folder.JPG`. Con 1,009 canciones tarda unos 6 segundos la primera vez. Falta verlo en un teléfono de verdad.

## Corregido en 3.0.2: canciones que se quedaban con la nota (26/12/2026)
- **«Buscar carátulas de todas» quitaba portadas buenas.** Si no encontraba la canción, guardaba «sin portada» y se perdía la
  de su carpeta (`cover.jpg`). Ahora una fila de `artwork_overrides` sin portada quiere decir que nadie eligió una, y se usa
  la del archivo o la de su carpeta. «Volver a escanear» recupera las que se habían quitado.
- **Nombres con ruido** (`NameNoise`). Los archivos bajados de páginas traen «432Hz» o la dirección («[JUW.ru] …»). Primero se
  busca el nombre tal cual y, si no aparece, sin eso. A los que traen una dirección también se les pone el nombre original.
- **Remixes** (`SongMatcher`). Un remix suele durar distinto en cada tienda: si coinciden el título y quien lo hizo, la
  duración puede variar hasta 3 minutos («Where Them Girls At (Nicky Romero Remix)»: 6:35 el archivo, 5:28 el catálogo).
- **Los tres catálogos a la vez.** Se preguntan juntos y la búsqueda solo se da por fallida si ninguno contestó.
- **Un video no es una portada.** Cuando YouTube Music no tiene la canción contesta con videos, y su imagen es un cuadro de
  225 px que después se rechazaba por chico: «432Hzあっちゅうま ACCHUMA - 7co» se quedaba sin portada por un video resubido,
  aunque Deezer sí la tiene. Ahora el video solo vale si ningún catálogo la tiene (`SongCandidate.fromVideo`), y si lo
  reconocido no trae una portada que sirva se prueba también por el sonido.
- **Un número no es un título.** «Audio 000» se convertía en «000», de otro artista, porque existe una canción que se llama así. Un
  título solo de números vale únicamente si el archivo trae también al artista («Taylor Swift - 22»).
- **«Elegir carátula…» con un video no hacía nada.** Se pide el mismo cuadro en 720 px (`hq720.jpg`) y, si no se puede
  bajar, los resultados siguen en pantalla con el aviso (antes la hoja se cerraba sin decir nada).
