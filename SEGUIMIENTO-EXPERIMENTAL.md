# Seguimiento de Surco Exp (rama `experimental/ui`)

Estado al 25 de diciembre de 2026. Sirve para seguir el trabajo en otra PC o en la nube sin repetir nada.

## Lo esencial

- **La app ahora se llama Surco** (desde la 2.0). El paquete sigue siendo `dev.angel.sonora(.experimental)` a propósito:
  cambiarlo haría otra app distinta y se perderían las actualizaciones y los datos.
- **Solo se trabaja en la experimental**: paquete `dev.angel.sonora.experimental`, nombre "Surco Exp", versión
  `3.0.2-exp` (versionCode 332). La estable (`dev.angel.sonora`, rama `surco-2.0`) solo cambia cuando el dueño lo pide.
- **Ramas (desde el 21/11):** solo `experimental/ui` (pruebas) y `surco-2.0` (estable, rama principal del repo). `main`,
  `sonora-exp`, `arranque-rapido` y `mejoras-1-8` se borraron (la guía de esta última quedó en la etiqueta
  `respaldo/mejoras-1-8`). Todo se prueba en `experimental/ui` y luego pasa a `surco-2.0`. Desde el 29/12 está también
  `estable/3.0.2`, con el código exacto de la estable publicada (la revisión de GitHub no corre en ella).
- **Última estable publicada: 3.0.2** (29/12, `v3.0.2-instalar` en sonora-releases). Modelos publicados:
  `ia-ligero-v3` e `ia-completo-v3` (cifrados), más `ia-ligero-v2` e `ia-completo-v2`.
  Antes: 3.0.1 y 3.0.0 (25/12), 2.0.110 y 2.0.96. Las capturas del README son de la 2.0.89. El usuario prueba la
  experimental y avisa cuándo pasarla a la estable.
- **Secretos**: `keystore.properties`, `secrets.properties`, el `.jks` y las llaves nunca van a git ni a chats ni a
  enlaces. Se copian a mano a la raíz del proyecto desde `CLAVE-SONORA` (la huella de la firma es `20546b8c…31d8`).

## Para seguir en otra sesión (traspaso del 15/12/2026)

**Lo de ahora** está en la sección "3.0.2" de este archivo y en el ADR 0045; los pendientes de abajo son del 15/12.

**Dónde quedó todo:**
- **App publicada:** Surco **3.0.2** (versionCode 332) en sonora-releases (`v3.0.2` + `v3.0.2-instalar`), compilada desde
  `1f85e2ac` de la rama `estable/3.0.2`. `surco-2.0` se quedó atrás y no se toca sin permiso del dueño. Las notas de cada
  versión y los scripts de publicación están en `docs/publicaciones/` (en la PC del dueño también en `app/release/`, que git ignora).
- **Modelos de IA publicados:** `ia-ligero-v3` y `ia-completo-v3` (cifrados, formato 2) y las v2 sin cifrar. Las v1 se
  borraron. `ia-artistas` (lista de artistas hechos con IA).
- **Servicios en Cloudflare** (código en `tools/cloudflare/`, ver su `LEEME.md`):
  - portero `surco-portero` (llave por teléfono, ADR 0042);
  - espejo de modelos `surco-modelos` en R2 (ADR 0043). Ya tiene `ia-ligero-v3` e `ia-completo-v3`.
- **Probado en el Vivo del dueño (13–14/12):** cifrado de punta a punta (ligera y completa v3: llave del portero, torres
  descifradas, `prueba.json` 10/10), estaciones por idioma, aviso de actualización 2.0.94 → 2.0.95 desde la app, espejo
  (ligera en ~25 s) y descarga en pedazos.

**Pendiente:**
1. **Probar la 2.0.96 en la estable del Vivo:** actualizar desde el aviso de la app y bajar la IA completa v3
   (Ajustes → Algoritmo de recomendación → "Actualizar modelo"). Debe tardar uno o dos minutos desde el espejo. La
   estable tiene la completa v2; su descarga con la 2.0.95 (desde GitHub, una sola conexión) no terminó.
2. **Límite de 20 publicaciones:** los teléfonos con la 2.0.94 solo leen las primeras 20 de sonora-releases, y GitHub
   las ordena al azar (todas apuntan al mismo commit). Hoy hay exactamente 20. **Antes de publicar la 2.0.97, borrar un
   par viejo** (p. ej. `v2.0.85` y sus dos `v2.0.85-instalar`; uno de ellos está vacío), con permiso del dueño. Desde
   la 2.0.95 la app lee todas las páginas, así que cuando ya nadie tenga la 2.0.94 esto deja de importar.
3. **Cada modelo nuevo va también a R2:** después de `tools/publicar_ia.py`, correr
   `node subir.mjs <tag> <carpeta ia>` (en `F:\IA\modelos` o `tools/cloudflare/modelos`) y borrar la versión anterior
   del espejo.
4. **Portero:** usa ~22 ms de CPU por pedido (el plan gratis dice 10 ms). Si Cloudflare empieza a dar el error 1102,
   pasar al plan de 5 USD/mes (decisión del dueño).
5. Opcional: que `tools/publicar_ia.py` reutilice los archivos que no cambiaron (hoy vuelve a subir todo).

**Reglas del dueño (siguen vigentes):**
- Todo el texto para el dueño en español. Avisar al terminar algo largo.
- Probar en la experimental; a la estable solo cuando el dueño lo pide. Iterar en el teléfono con la misma versión y
  sacar APK con número nuevo solo al final.
- Publicar (app o modelos) y borrar publicaciones solo con su permiso explícito. Mostrarle las notas antes de publicar.
- Carpeta compartida con otras sesiones: agregar archivos a git uno por uno (nunca `git add -A` ni `git clean`).
- Nunca subir `keystore.properties`, `secrets.properties`, el `.jks`, la llave maestra (`F:\IA\llaves`) ni la clave
  de subida del espejo (`F:\IA\modelos\.subida`).
- En el teléfono: respaldar los datos antes de probar (`/sdcard/Surco/datos`, `/sdcard/Surco Exp/datos`) y nunca
  `adb uninstall` sin necesidad. El Vivo es `10AG5X1QR8002LE`; se puede tocar "Continuar la instalación" del instalador.

## Compilar

```
git switch experimental/ui
# copiar keystore.properties y secrets.properties a la raíz
gradlew :app:assembleExperimental
```

El APK queda en `app/build/outputs/apk/experimental/app-experimental.apk`. Hay que revisar que la firma tenga la huella
`20546b8c…` (`apksigner verify --print-certs`).

Revisión completa: `gradlew ktlintCheck detekt testDebugUnitTest lintDebug`.

## Qué se hizo, versión por versión (encima de la 1.9.2, `eff06db`)

| Versión | Cambio | Archivos principales |
|---|---|---|
| 1.9.3 | Las canciones en línea de Inicio no sonaban: los planes se lanzaban en paralelo y ganaban el B o el C, cuyas direcciones YouTube rechaza (403). Ahora se prueba un plan a la vez, y un plan cuyo audio falló no se le vuelve a pedir a esa canción durante 30 min. | `engine/streaming/.../chain/StreamChain.kt` |
| 1.9.4 | Deslizar la portada a la izquierda pasa a la siguiente y a la derecha a la anterior (antes iba al revés y repetía la canción). | `feature/player/.../FullPlayer.kt` |
| 1.9.5 | Se recuperó el camino rápido de audio de la 1.9.2 (cliente visionOS de NewPipe) y se precargan las primeras canciones de cada sección de Inicio. Las canciones empiezan a sonar en ~1 s en vez de 2 a 6 s. | `NewPipeProvider.kt`, `StreamingMediaSource.kt`, `feature/home/.../HomeViewModel.kt` |
| 1.9.6 | El widget de la experimental se llama "Sonora Exp" para distinguirlo del de la estable. | `app/src/experimental/res/values*/experimental.xml` |
| 1.9.7 | La cola ("A continuación") sube desde abajo siguiendo al dedo: se ve toda la animación, se puede detener o regresar a medio camino, y al soltar se abre o se cierra según la velocidad y la posición. Se cierra arrastrando hacia abajo, tocando arriba de ella o con "atrás". | `feature/player/.../QueuePanel.kt` (nuevo), `QueueList.kt` (antes `QueueSheet.kt`), `FullPlayer.kt` |
| 1.9.8 | **Arreglos urgentes** (ver abajo). | ver abajo |
| Calidad | ktlint, Detekt, la prueba del recomendador y Lint (ver abajo). | ver abajo |
| 1.9.9 | Se trajo todo lo de `respaldo-experimental-local` (ver abajo) y el logo nuevo "01 Surco". | ver abajo |
| 2.0.0 | **Surco**: nombre nuevo, selección legible, solo música en recomendaciones, Ajustes simplificado, explorador de carpetas, aviso de privacidad y seguridad (ver abajo). | ver abajo |
| 2.0.1 | Etiqueta de calidad por códec (el Opus de YouTube ya no sale "Baja") y filtro de comerciales en recomendaciones. | ver abajo |
| 2.0.26 | Lo que no es música ya no forma tus gustos; títulos sin repetir en Ajustes; aviso al quitar el historial; la carpeta con su nombre real; sin modo técnico ni proveedores a la vista ("Estado del servicio"); fluidez según la pantalla (ver abajo). | `TasteModel.kt`, `SongIdentity.kt`, `DataFolderViewModel.kt`, `YourDataScreen.kt`, `SettingsScreen.kt` |
| 2.0.25 | Seguridad y rendimiento según `MEJORAS-SEGURIDAD-Y-RENDIMIENTO.md` (S1–S3, S5, S7–S9, R1–R5; ver abajo). | `engine/playback/.../cast/`, `TasteModel.kt`, `SonoraDataFolder.kt`, `CrashReports.kt`, base v14, `ci.yml` |
| 2.0.2 | Búsqueda desde arriba, descargar solo la canción que suena, borrar varias descargas, pestaña **Sin conexión**, carpetas más claras, Acceso rápido sin listas vacías y con mixes, Selecciones rápidas que cambian poco a poco, el widget ya no despierta al reproductor y **Reportar un problema**. | ver abajo |

### 1.9.8: arreglos urgentes

1. **La app se cerraba al actualizar desde la 1.9.1 de la otra PC.** Esa versión dejó la base en la versión 11, con un
   esquema que esta línea no conoce.
   - La base pasa a la versión **12**, que es igual a la 10 (mismo `identityHash`). La 11 se salta.
   - `ForeignSchemaMigration` (11 → actual) reconstruye cada tabla con su forma actual y copia las columnas que tengan en
     común. Las tablas que solo existían en la otra rama se dejan como están.
   - Archivos: `core/database/.../ForeignSchemaMigration.kt`, `SonoraDatabase.kt` (`VERSION = 12`),
     `di/DatabaseModule.kt`, `schemas/.../12.json`, y la prueba en `MigrationTest.kt`.
2. **Permiso de notificaciones.** Se pide la primera vez que suena algo (Android 13+). Sin él, algunos fabricantes como
   Vivo esconden los controles al salir de la app.
   - Archivos: `app/.../ui/NotificationPermission.kt`, `SonoraAppUi.kt` y `AndroidManifest.xml`.
3. **Audio comprobado en los planes B y C.** Antes de entregar la dirección se pide el primer byte. Si YouTube la
   rechaza, el plan cuenta como fallido y la cadena pasa al siguiente.
   - El plan A (NewPipe) **no** se comprueba: sus direcciones visionOS se piden con POST, y un GET normal recibe 403
     aunque se reproduzcan bien.
   - Archivos: `chain/StreamProbe.kt` (nuevo), `StreamChain.kt`, `di/StreamingModule.kt` y `StreamChainTest.kt`.

Se probó en el emulador (API 33), instalada encima de la 1.9.7:
- abre sin cerrarse;
- pide el permiso al sonar y, al aceptarlo, salen los controles en la notificación.

### Calidad del código

- **ktlint (0 avisos).** Formato en `TrackMenuSheet.kt`, `CollectionScreen.kt`, `PlaylistDetailScreen.kt`,
  `DefaultOnlineCatalog.kt` y `RefreshRate.kt`.
- **Detekt (0 avisos en el código).**
  - `PlaybackService.onCreate` se partió: la creación del reproductor está en `buildPlayer()`.
  - La condición del aleatorio pasó a `repeatsAnOrder()`.
  - Las constantes de `PlayerSheetState.kt` tienen nombre. Ese archivo se llamaba `PlayerSheet.kt`.
  - `@Suppress("TooManyFunctions")` justificado en `TrackActionsViewModel` y `TrackActions`, como en `PlayerViewModel`.
- **DefaultRecommenderTest.** Espera a que Inicio se rehaga en segundo plano tras "Dinos qué te gusta"; así funciona
  desde la 1.9.0.
- **Lint (0 errores).**
  - `PlaylistFiles.kt`: importar listas `.m3u` cerraba la app en Android 8 a 12, porque `URLDecoder.decode` con
    `Charset` solo existe desde Android 13. Un `%` suelto en el nombre del archivo ya no rompe la importación.
  - Fuera una comprobación de versión que siempre era cierta (`GitHubUpdateNotice.kt`).
  - Se agregó `@ChecksSdkIntAtLeast` en `FileLibraryBackup.kt`.

### 1.9.9: lo de la rama de respaldo y el logo

Se trajo `respaldo-experimental-local` encima de la 1.9.8. En lo que las dos ya resolvían, se quedó lo de la 1.9.8: su
`StreamProbe` para los planes B y C, y su permiso de notificaciones al sonar.

- **Carpeta Sonora** (`core/data/.../backup/SonoraDataFolder.kt`).
  - Los datos sobreviven a desinstalar, con el cuadro "Usar datos de usuario guardados" en `app/.../ui/RestoreOffer.kt`.
  - Las descargas pueden ir en `Sonora/Descargas`.
  - Se guardan también los gustos.
- **Búsqueda.**
  - Álbumes y artistas de YouTube Music (`engine/youtube/.../YouTubeMusicBrowser.kt`).
  - Pantallas de álbum y artista en línea (`feature/search/.../OnlineAlbumScreen.kt`, `OnlineArtistScreen.kt`).
  - Listas que contienen la canción.
  - Sin audios cortos (`SongFilter`).
- **Inicio.** "Selecciones rápidas" en columnas (`QuickPicks`) y "Acceso rápido" 3×3 con fijados
  (`QuickAccessViewModel.kt`, `RoomQuickAccessRepository`).
- **Reproductor.**
  - Línea sin círculo, título chico, "Letra" con texto y la rayita (`PlayerQueuePanel.kt`).
  - Dentro de la cola de la 1.9.7 (`QueueList.kt`): "Reproduciendo de…", Guardar, Descargar lo que falta y los filtros.
- **Recomendaciones** sin entrevistas ni programas de TV (`Recommendable`). En Acceso rápido, sin canales de un solo video.
- **Base de datos 13.** Los fijados de Acceso rápido entran como `AutoMigration(12, 13)`. La 11 se sigue saltando, y
  `ForeignSchemaMigration` (11 → 13) los conserva.
  - Probado en el emulador:
    - la 1.9.1 sobre la 1.9.8 abre;
    - la 1.9.8 sobre la 1.9.9 abre.
- **Logo "01 Surco"** de `Logos de la app de música.pdf`.
  - Vector en `drawable/ic_launcher_foreground.xml` y versión de un solo color en `ic_launcher_monochrome.xml` (íconos con
    tema).
  - Fondo `#141414`, también en la experimental, que antes era morada.
  - La estable conserva el logo anterior hasta que se actualice.

### 2.0.0: Surco

- **Nombre**: al instalar y en Ajustes de Android dice "Surco: Reproductor Música" (`app_label_full`, en el
  `<application>`); en el lanzador y dentro de la app solo "Surco" (`app_name`, en `MainActivity`). La experimental:
  "Surco Exp". Todos los textos, el widget, el ajuste rápido, Android Auto, el reporte de errores, los agentes de
  usuario (LRCLIB, ListenBrainz, ExoPlayer) y `rootProject.name` dicen Surco.
- **Título de Inicio**: "Surco" con el logo dibujado al lado (`core/ui/.../component/SurcoMark.kt`, mismas medidas que
  el ícono; los surcos toman el color del texto y el punto es #FF5A1F).
- **Carpetas en el teléfono**: `Surco/` (o `Surco Exp/`), `Descargas/Surco` para el respaldo (`surco-respaldo.json`) y
  `Películas/Surco` para videos. La carpeta vieja `Sonora/` se renombra sola la primera vez, **salvo que tenga
  canciones en `Descargas/`**: la base guarda la ruta completa de cada descarga, así que en ese caso se sigue usando
  la vieja (`SonoraDataFolder.chooseRoot`). `sonora-datos.json` pasa a `surco-datos.json`. Probado en el emulador.
- **"1 seleccionado" partido letra por letra** (Biblioteca → Canciones): ahora el número va en una pastilla de color y
  la palabra al lado, en una línea; "Agregar a la cola" y "Eliminar del teléfono" pasaron al menú ⋮. Todos los
  títulos de barra usan `TopBarTitle` (una línea, se achica hasta 15 sp y si no cabe termina en "…"). Probado en
  español con letra al 130 %: Inicio, Biblioteca, Explorar, Descargas, Ajustes, reproductor y cola.
- **Solo música en recomendaciones**: `Recommendable` reconoce pódcasts, episodios, audiolibros, ASMR, noticias,
  conferencias, gameplay, etc. (sin palabras que también son canciones, como "Good News" o "How to Save a Life") y se
  aplica al final de todo lo que sale: Selecciones rápidas, mixes, radio, estados de ánimo y lo provisional. Los
  "relacionados" de YouTube ya no traen en vivo ni Shorts.
- **Ajustes**: la sección "Fuentes en línea" se volvió "Descargas" (Solo descargadas, Descargar solo con Wi-Fi,
  Límite de descargas). Catálogos, cadena de YouTube, claves, cifrado, caché y diagnóstico solo con el **modo
  técnico**, que se enciende tocando 5 veces "Versión" (como las opciones de desarrollador) y se esconde al apagarlo.
- **Aviso de privacidad** al final de Ajustes (`PrivacyScreen.kt`, textos en `privacy.xml`): estructura de avisos
  reales (LFPDPPP y RGPD) con lo que Surco hace de verdad. Si cambia el uso de datos, actualizarlo y su fecha.
- **Elegir carpetas** (`FoldersSettingsScreen.kt`): explorador dentro de la app, sin el selector del sistema. Árbol
  de carpetas con música, casilla por carpeta (incluye o quita todo lo de dentro), conteos, migas de pan, buscador y
  atajos. Sin permiso explica y lo pide con el diálogo de Android; el selector del sistema queda para SD o USB.
  Biblioteca → Carpetas → "Administrar" abre esta pantalla. Probado: quitar "Podcasts" saca su canción de la biblioteca.
- **Seguridad**: la notificación de actualización lleva una clave de un solo uso (`UpdateIntentToken`); antes otra app
  podía abrir MainActivity con la acción de actualizar y disparar la descarga e instalación. Nombres de videos sin
  caracteres de control ni puntos al inicio. Revisado sin hallazgos: manifiesto (exportados, FileProvider, receptores),
  red solo HTTPS, sin WebView, SQL sin datos de fuera, nombres de descargas, verificación de firma de actualizaciones,
  secretos fuera de git, respaldo de Android apagado.

### 2.0.1: calidad y comerciales

- **"Opus · Baja" era solo la etiqueta.** En el emulador 5 canciones salieron "Opus · 128–141 kbps · Baja": es el itag 251,
  lo mejor de YouTube sin Premium. `QualityClassifier` (`AudioQuality.kt`) ahora usa umbrales por códec:
  - Opus: Alta desde 100 kbps (el 251), Estándar 64–99 (el 250), Baja abajo (el 249).
  - AAC y Vorbis: Alta desde 192, Estándar desde 128.
  - MP3: sin cambio (256 y 160).
  - El audio que se elige es el mismo; dentro de un nivel sigue ganando el de más bitrate.
- **Comerciales fuera** (salió "cindys Florida LLC"). `Recommendable` (`SongIdentity.kt`) descarta título o canal con
  forma de empresa (LLC, Inc, Corp, S.A. de C.V., S. de R.L., GmbH) o palabras de anuncio (comercial, anuncio,
  publicidad, infomercial, "now hiring", bienes raíces, abogados…). Los sellos ("… Records LLC", "… Music
  Entertainment Inc") sí pasan. `NewPipeRelatedTracks` deja fuera lo de menos de 1,000 vistas. Pruebas en
  `OnlineCandidatesTest`.

### 2.0.2

- **Búsqueda a la mitad.** Los resultados llegan por partes y LazyColumn mantenía a la vista el elemento de arriba, así
  que lo que llegaba antes lo empujaba. Ahora se queda arriba hasta que se desplaza a mano (`SearchScreen.kt`).
- **Descargar una canción, no la lista.** El ícono de descarga de la cola bajaba toda la cola (todos los resultados
  de una búsqueda): se quitó. En el reproductor, junto a 👍👎, hay un botón para la canción en línea que suena:
  Descargar → Descargando… → Descargada (`FullPlayer.kt`, `DownloadButton`). En ⋮ de cada canción sigue estando.
- **Borrar varias descargas.** En "Descargadas": mantener presionada una, tocar las demás, "Seleccionar todo" y
  Borrar con confirmación (`DownloadsScreen.kt`, `DownloadsViewModel.remove`). El contador de selección pasó a
  `core/ui/.../component/SelectedCount.kt` (lo usan Biblioteca y Descargadas).
- **Pestaña "Sin conexión"** (antes "Descargas"; `OfflineScreen.kt`, `OfflineViewModel.kt`):
  - arriba, cuántas canciones están listas sin internet, cuántas se están bajando y el espacio;
  - "Descargadas" abre la lista de siempre (ruta `downloads/list`);
  - "Mantener descargado": tus 50 más escuchadas, tus Me gusta y cada lista. Lo hace `OfflineKeeper`
    (`engine/streaming/.../download/`), que arranca con la app y pone en cola lo que falte (respeta "solo Wi-Fi"; no
    reintenta las fallidas ni borra nada al apagar). Ajustes nuevos: `keepTopPlayed`, `keepLiked`, `keepPlaylists`.
  - Probado en el emulador: al encender "Tus 50 más escuchadas" quedaron 50 en cola.
- **Carpetas más claras** (`FoldersSettingsScreen.kt`):
  - en Ajustes una sola entrada, "Carpetas de música" (antes había dos que parecían lo mismo);
  - arriba "840 canciones de 12 carpetas en tu biblioteca · 3 carpetas fuera";
  - cada carpeta dice "En tu biblioteca", "Fuera de tu biblioteca" o "Solo algunas subcarpetas", las de fuera se ven
    apagadas y la casilla quedó a la derecha junto a la flecha;
  - si hay carpetas que no parecen música (WhatsApp, grabaciones) se nombran con un botón "Quitarlas".
- **Acceso rápido sin listas vacías** (`QuickAccess.kt`): nunca entra una lista sin canciones. Si lo tuyo no llena la
  primera página, los huecos se llenan con mixes de lo que más escuchas (`QuickMixes`): "Tus favoritas del mes", "Tus
  mañanas / tardes / noches" (según la hora), "Mix de <artista>" y "Redescubre". Un mix se reproduce al tocarlo y sigue
  solo con música parecida; se puede fijar.
- **Selecciones rápidas poco a poco** (`GradualMix.kt`): Inicio se rehace cada 10 escuchas (antes 5) y en cada vez se
  queda al menos el 70 % de lo anterior que no hayas escuchado; entra como mucho un 30 % nuevo, repartido. Elegir
  gustos en "Dinos qué te gusta" u olvidar tus datos sí lo rehace de cero. Pruebas en `GradualMixTest`.
- **Widget y la Sonora vieja.** Al crearse, el controlador del reproductor se conecta y arranca el servicio; el widget
  lo creaba al arrancar la app (por cualquier motivo, p. ej. una descarga) y aparecía una tarjeta de música sin estar
  usándola. Con la Sonora estable instalada, su tarjeta salía debajo de la de Surco (en el emulador se vio la sesión
  de la Sonora vieja activa sin abrirla). Ahora el widget pide el reproductor solo al tocar un botón y sigue lo que
  suena desde que se abre la app (`PlayerWidget.kt`, `MainActivity`). La Sonora vieja (1.9.2) sigue con el problema
  hasta que Surco la reemplace; mientras se prueba, conviene desinstalarla o no tener sus dos widgets.
- **Reportar un problema** (módulo nuevo `feature:report`; Ajustes → al final, discreto):
  1. Qué pasó: seis botones (no suena, se cerró, se ve mal, recomendación, descargas, otra cosa).
  2. Dónde: ya viene elegida la última pantalla por la que se pasó (`ReportTrail` guarda en memoria las últimas 15 y si
     el reproductor estaba abierto) y si fue con la canción que suena.
  3. Captura opcional: se elige del teléfono y se toca para marcar el problema (círculos rojos).
  4. Contarlo (opcional), "Incluir datos técnicos" y Enviar.
  - Se abre la app de correo dirigida a **thomasbaker93846@gmail.com** (`ReportSender.ADDRESS`). Asunto "Surco
    versión · problema · pantalla · SR-XXXXXX", texto legible, la captura marcada y `diagnostico-SR-….json` (pantallas
    recorridas, canción y plan que la dio, estado del reproductor, estado de los planes A–D, ajustes de calidad; nunca
    claves ni direcciones). Sin app de correo se ofrece compartir con la dirección en el texto.
  - Probado en el emulador: los cuatro pasos y la pantalla de gracias con el código.

### 2.0.3 (publicada como estable)

- **Artistas oficiales en la búsqueda** (`engine/youtube/.../OfficialArtists.kt`): un resultado por artista; gana el
  verificado o el de más suscriptores; se esconden los "- Topic", VEVO y canales de fans; primero el que se llama como
  lo buscado. Pruebas en `OfficialArtistsTest`.
- **Permiso de música perdido al actualizar**: al pasar de la 1.8.6 a la 2.0.x, Android quita "Música y audio" aunque
  el usuario lo hubiera dado (comprobado 3 veces en el emulador, "PermissionPolicy: Revoking runtime permission").
  Los datos no se pierden, pero las canciones del teléfono no sonaban. Ahora `MusicAccessViewModel.kt` (app/ui) lo
  detecta (faltan permisos y hay canciones `content://media` en la biblioteca, `TrackDao.phoneTrackCount`) y pide
  volver a darlo; también tras un error de reproducción. El error por permiso ya se muestra como "Sin permiso".
- Arreglo de Lint en `ReportScreen.kt` (venía de la 2.0.2).
- Prueba de instalación hecha con el APK oficial 1.8.6 de Releases → 2.0.3: datos intactos, sin cierres, aviso de
  permiso, música local y en línea sonando.

### 2.0.4 (experimental, pre-release)

- **Aviso de actualización al volver a la app**: antes se consultaba GitHub una sola vez por proceso; ahora también al
  volver del segundo plano (`MainViewModel.onForeground`), como mucho cada 20 min (`GitHubUpdateNotice.RECHECK_MS`).
  "Más tarde" se guarda 12 h (`PostponedUpdate`); una versión más nueva o una obligatoria sale de inmediato.
- **Retomar donde te quedaste** (`engine/playback/.../LastSession.kt`): cola, canción, segundo, aleatorio, repetir y
  nombre de la lista se guardan en cada cambio, cada 15 s sonando y al cerrar el servicio; al abrir vuelven en pausa
  (▶ sigue desde ahí; nada se carga antes). Probado: cerrar a la fuerza en el segundo 20 y reabrir.
- **Encabezado de Inicio sin corte rectangular**: la lista pasa por debajo y se desvanece (`fadeUnderTopBar`).
- **"Música por descubrir" en la cola** (`DefaultGenreDiscovery`, `QueueViewModel.discover`): ya no filtra la cola;
  trae música en línea del mismo género (etiquetas; YouTube Music para el género, tendencias de Jamendo) y de artistas
  parecidos (ListenBrainz, solo canciones de ese artista). Carga más al bajar; tocar = suena ya sin perder la lista.
- **Carátulas en HD**: Deezer `cover_xl` (1000 px), iTunes 1200 px, YouTube Music 1200 px; se descarta lo < 600 px.

### Propuesto, sin hacer

- Panel de la cola que no repita la lista: la actual arriba, "Sigue" debajo y "Ya escuchadas (N)" plegadas.

### 2.0.5 (experimental, pre-release): recomendaciones al estilo YouTube Music

- **Cola**: "Música conocida" = éxitos del género (los primeros resultados de tus artistas, de los parecidos y del
  género); "Por descubrir" = mismo estilo pero más al azar: lo que YouTube relaciona con tus canciones (sirve para
  anime/J-Pop/K-Pop, que no tienen género de Explorar) y canciones menos conocidas de artistas parecidos. Las
  etiquetas de nicho (anime, J-Pop, vocaloid, OST…) ya no se buscan como "pop hits".
- **Acceso rápido**: listas, Me gusta y mixes con al menos 8 canciones; álbumes solo si escuchaste 3 o más de sus
  canciones (lo fijado a mano siempre sale). Los mixes se rellenan hasta 30 alternando tus favoritas con nuevas.
- **Selecciones rápidas** como en YouTube Music: la que tocas suena ya y detrás llega su radio
  (`TrackActions.playAsRadio`).
- **Mixes para ti** (`PersonalMixes`): Mi Supermix (todos revueltos), Mi mix 1…N por grupo de gusto con mitad tus
  favoritas y mitad nuevas, Replay (lo que más repites, si hay 5 con 2+ escuchas).
- **Descubrimientos** como el Discover Mix: artistas que no escuchas y la misma selección toda la semana.
- **Saltos**: una canción saltada 2 veces al principio y nunca escuchada completa cuenta como "No me gusta"
  (`Signals.skippedOften`).
- Pendiente de esta línea: "Estrenos" (New Release Mix) no se hizo: los catálogos no dan fecha de lanzamiento fiable.

### 2.0.6 (experimental): cola más cercana, Música popular y Selecciones rápidas sin cambios bruscos

- **"Por descubrir" más cercano** (`DefaultGenreDiscovery.closest`): seguían saliendo cosas lejanas. Venían de las
  búsquedas genéricas del género ("pop new", "pop favorites"), de las tendencias de Jamendo y del final de "a
  continuación" de YouTube, donde ya cambia de estilo. Ahora:
  - se quitaron las búsquedas genéricas y las tendencias;
  - cada página parte de 3 canciones de la cola (antes 2) y cada sugerencia suma puntos: +2 por cada canción de la
    cola que la sugiere, +1 si está entre las 6 primeras de "a continuación", +2 si es de un artista de la cola o
    parecido (ListenBrainz), +2 si es una canción menos conocida de un artista parecido;
  - entra solo lo que llega a 3 puntos, de la más a la menos cercana, máximo 3 por artista en cada página.
- **"Música conocida" ahora es "Música popular"** y trae lo más visto: la búsqueda de "canciones" de YouTube Music no
  dice reproducciones, la de videos musicales sí. `NewPipePopularTracks` (`engine/youtube`, interfaz
  `PopularTracksSource`) busca ahí y ordena por vistas (`RemoteTrack.views`, no se guarda en la base). Búsquedas: el
  género (o el estilo de nicho de las etiquetas: "anime", "k-pop"…, `nicheStyle`) intercalado con tus artistas y los
  parecidos. Se queda con lo que pasa del millón; si en una página casi nada llega (estilo pequeño), con lo que pasa
  de 100 mil (`mostViewed`).
- **Selecciones rápidas cambian 1 o 2 canciones** (`GradualMix`): antes entraba hasta un 30 % nuevo y todo lo que
  habías escuchado salía de golpe. Ahora en cada actualización cambian como mucho 2, cada nueva en el lugar de la que
  sale (el resto no se mueve). Salen primero las que ya escuchaste y luego las que el gusto dejó atrás, de abajo hacia
  arriba; lo que diste "No me gusta" o ya no es música sale siempre. Elegir gustos u olvidar tus datos lo rehace de cero.
- Pruebas en `GenreDiscoveryTest` y `GradualMixTest`.
- **Carátulas de la música local tardaban muchísimo** (venía de la 2.0.4, "solo HD"): una portada de menos de 600 px
  lanzaba un error que `DefaultArtworkFixer` tomaba como falla de red. La canción no quedaba resuelta (se volvía a
  buscar en cada recorrido), diez seguidas pausaban la búsqueda y Android la reintentaba cada vez más tarde; en
  "Buscar carátula" de una canción salía "sin conexión". Además no se probaba otra portada, y las miniaturas de
  `i.ytimg.com` (480×360) casi siempre se rechazaban. Ahora (`OnlineArtworkSearch.bestArtwork`):
  - se prefiere HD sin exigirlo: si la del catálogo que la reconoció es chica, se busca la misma canción (mismo título
    y artista) en Deezer, iTunes y YouTube Music y se queda la primera HD; si ninguna, la más grande;
  - solo se descarta una miniatura de menos de 300 px, y en ese caso la canción queda como "no encontrada" (su imagen
    o la de Sonora), no como falla de red;
  - se piden a 1000 px en vez de 1200 (iTunes y YouTube Music; Deezer `cover_xl` ya es 1000): ~30 % menos peso.
  - Prueba en `DefaultArtworkFixerTest` (12 canciones solo con miniaturas: termina sin pausar y no se vuelven a buscar).

### 2.0.7 (experimental): "Tus mixes" de géneros distintos

- Antes cada "Mi mix" era un grupo de gusto (por cómo suenan las canciones o por artista favorito); si casi todo lo que
  se escucha suena parecido, todos los mixes salían del mismo género. Ahora (`MixBuilder.genreMixGroups`,
  `TasteModel.genreGroups`):
  - el género de cada artista es el que más se repite en las etiquetas de sus canciones (pesado por escuchas);
  - Mi mix 1 = el género que más escuchas con tus artistas de ese género, Mi mix 2 = el siguiente género, etc.;
  - si sobran lugares (máximo 4), segunda vuelta con los siguientes artistas de los géneros con más artistas, así
    quedan intercalados (rock, pop, rock, pop);
  - cada mix toma canciones de esos artistas, de sus parecidos y lo etiquetado con ese género; Mi Supermix los revuelve.
  - Con un solo género etiquetado (o nada etiquetado) se arma como antes, por grupos de gusto.
- `remotePool` busca también al favorito de cada género para que ningún mix se quede sin canciones.
- Prueba en `DefaultRecommenderTest` (rock y lo-fi: un mix de cada uno, sin mezclarse).
- **Publicada como estable** el 6 de noviembre de 2026: `Sonora-2.0.7.apk` (`dev.angel.sonora`, versionCode 207) en
  `sonora-releases` (`v2.0.7` sin APK, el archivo en `v2.0.7-instalar`), con `tools/publicar_release.py`.

### 2.0.8 (experimental): género para la música sin etiqueta

- Mucha música del teléfono (sobre todo la bajada de YouTube) no trae la etiqueta de género, así que no entraba en
  "Tus mixes" por género ni en "Música popular". Ahora cada artista sin género lo obtiene así:
  1. **Al reconocer canciones** ("Buscar carátulas"): iTunes da `primaryGenreName` junto con la portada
     (`SongMatch.genre`); `DefaultArtworkFixer` lo guarda para el artista del archivo y el del catálogo. Sin consultas
     extra (Deezer y YouTube Music no dan género).
  2. **Una consulta por artista** (`OnlineArtistGenres`): Last.fm `artist.getTopTags` (las 3 etiquetas más usadas
     que son géneros; fuera "seen live", "female vocalists", nacionalidades, décadas) y, si no hay clave o no lo
     conoce, iTunes `entity=musicArtist`. El recomendador pregunta por hasta 15 de tus artistas sin género en cada
     actualización de Inicio, en segundo plano; un artista que nadie conoce se vuelve a preguntar al mes.
- Se guarda en `artist-genres.json` de la app (`FileArtistGenreStore`): no toca los archivos ni la base, sobrevive a
  "Volver a escanear". `ArtistGenreFill` da a cada canción sin género el de su artista (en "A, B feat. C", el del
  primero que se conozca) al cargar el gusto y la cola; de "reggaeton, latin, trap latino" se queda "reggaeton".
- `Genres` reconoce los nombres en español de iTunes y Last.fm ("Música Mexicana", "Urbano latino", corridos, norteño…).
- Pruebas: `ArtistGenreFillTest`, `OnlineArtistGenresTest`, `DefaultArtworkFixerTest` (iTunes da el género) y
  `DefaultRecommenderTest` (lo-fi sin etiqueta sale en su propio mix).

### 2.0.9 (experimental): recomendador más ligero

- **Índice de vectores reusado** (`SharedVectorSpace`): antes cada actualización de Inicio (cada 10 canciones) rehacía
  en Rust el índice de toda la música analizada. Ahora se reusa mientras lo analizado sea lo mismo. Inicio, la radio y
  los mixes de ánimo pueden usarlo a la vez: cada uno recibe un préstamo y el índice viejo se libera cuando hay uno
  nuevo y nadie lo usa (`SharedVectorSpaceTest`).
- **Lo analizado en memoria** (`RoomTrackFeaturesStore`): `all()` ya no lee todos los vectores de la base en cada
  actualización; `put` actualiza la copia. La biblioteca (canciones) no se guarda aparte: la cambian muchas partes y
  leerla es una sola consulta barata.
- **Grupos por género** se calculan una vez por carga (antes 3).
- Medido en el emulador (465 canciones analizadas, variantes con registro de tiempos): leer lo analizado 31 → 0.1 ms,
  índice 8.4 → 0.3 ms, grupos 29 → 19 ms (~49 ms menos por actualización), pero la carga total (~300 ms) no cambia
  de forma medible: lo lento es leer biblioteca e historial (~160 ms) y armar el modelo y los mixes. Arranque, memoria
  y fluidez sin diferencia (más ruido entre rondas que entre versiones). El emulador activa Modo Eco por poca memoria
  y entonces no analiza la música: para medir hay que elegir "Todos los efectos" en Ajustes → Rendimiento.
- **No se hizo**: buscar carátulas en Deezer y YouTube Music a la vez. Solo acelera si se pregunta a YouTube aunque
  Deezer ya la haya encontrado (el doble de consultas a YouTube, riesgo de bloqueo) y iTunes tiene límite de ~20 por
  minuto.

### 2.0.10 (experimental): menos caché, todo igual

- En el emulador la caché de música en línea (`cache/media`) ocupaba 306 MB con límite de 1 GB. La caché sí sirve
  (clave fija por canción: repetir no gasta datos y sin red suena lo que quedó completo), así que no se quitó:
  - **Sin copias dobles** (`StreamingMediaSource.dropDownloaded`): lo descargado se lee de su archivo (Plan 0); su
    copia en la caché se borra al crearse la caché y cada vez que termina una descarga.
  - **Tope por defecto 512 MB** (antes 1 GB; ~120 canciones recientes) y opción de 256 MB. Quien ya tenía un tamaño
    guardado en Ajustes lo conserva (Ajustes → Fuentes en línea → Caché de streaming para cambiarlo).
  - **Muestras de análisis a medias** (`StreamSampler`): si falla la descarga de los 45 s para analizar, el archivo
    se borra (antes quedaba en `cache/analysis`).

### 2.0.13 (experimental): la radio ya no trae noticias

- Probado en el teléfono real (Vivo, Android 17 / OriginOS 7, por USB). La radio, "Para ti" y "Selecciones rápidas"
  traían noticias y videos hablados ("IS CASH DISAPPEARING IN MEXICO?", "The Danny Sapko Situation…"). La causa: los
  "relacionados" de YouTube que usaba `NewPipeRelatedTracks`. Para "Unholy Dreams" solo 1 de 15 era música.
- **Ahora usa la radio de YouTube Music** (`PlaylistInfo` de "RDAMVM" + id, que NewPipe 0.26.5 ya lee): 15 de 15 eran
  canciones del mismo estilo. Los relacionados quedan de respaldo, sin videos de más de 12 min.
- **Los mixes se rehacen de cero una vez** (`RecommendationSettings.mixSources`, `MIX_SOURCES = 1`): lo guardado se armó
  con la fuente vieja y, como cambian de a 1 o 2 canciones, las noticias habrían tardado mucho en salir. Mientras no se
  rehacen, no se muestra lo último servido.
- **Modo coche**: el título va centrado como el artista y con interlineado propio (las dos líneas casi se tocaban).
- Comprobado en el Vivo: radio desde "Happy Ending" (The Strokes) con 26 de 26 canciones (The Strokes, The Killers, The
  Voidz); "Selecciones rápidas" ya rehecha con música.
- También en el Vivo: los controles de la notificación (pausar, reproducir, siguiente), 5 min con la pantalla apagada sin
  que el sistema cerrara Surco, y la cola (93 % de cuadros a tiempo a 90 Hz).

### 2.0.12 (experimental): transmitir a la Xbox, más cómodo

- **Volumen con los botones del teléfono**: se lee y cambia por RenderingControl; `CastPlayer` declara volumen remoto
  (`DeviceInfo.PLAYBACK_TYPE_REMOTE`, 0-100, pasos de 4) y Media3 se lo pasa al sistema. Se relee cada 5 s por si se
  cambia con el control de la Xbox.
- **Las escuchas cuentan**: `PlayEventRecorder.follow` pasa a escuchar el reproductor de la Xbox sin cortar la escucha
  en curso; al terminar allá y pasar sola a la siguiente se marca como completa (`DlnaCastController.Hooks`).
- **Notificación y pantalla de bloqueo**: "Artista · en Xbox de la sala" (`cast_on_device`).
- **Reconexión**: sin respuesta se muestra cargando y se espera ~20 s antes de volver al teléfono; cada comando que
  falla se reintenta una vez. **Recuerda la última Xbox** (SharedPreferences `cast`): se le pregunta directo al buscar,
  aparece aunque la red bloquee la búsqueda y sale primero en la lista.
- **Cambio de canción rápido**: al empezar a sonar una, la siguiente se resuelve y se publica, y su primer MB se baja
  a la caché en paralelo. Lo preparado se suelta solo cuando ya se usó, y si la radio reacomoda la cola sin cambiar la
  canción actual no se vuelve a mandar.
- Margen para "terminó" de 8 s (con 4 s, una red lenta podía dejarla en pausa en vez de pasar a la siguiente).
- Probado en el emulador contra la Xbox simulada: volumen 30 → 34 → 38 → 34 con los botones; corte de red de 8 s
  (cargando y siguió sola) y de 25 s (volvió al teléfono en pausa); con la búsqueda bloqueada apareció por la dirección
  guardada; cambio de canción en 2 s y la siguiente (9 min) completa en 5,7 s. `PlayEventRecorderTest`: 20 s en el
  teléfono + 100 s en la Xbox = una escucha completa de 120 s.

### 2.0.11 (experimental): transmitir a la Xbox (DLNA)

- Botón **Transmitir** en el reproductor (junto al modo coche). Busca reproductores DLNA/UPnP en la Wi-Fi (SSDP) y se
  conecta a uno: la Xbox con "Permitir Play To", Smart TVs, bocinas de red. Código en `engine/playback/.../cast/`.
- **El teléfono sirve el audio** (`CastServer`): un servidor HTTP en la Wi-Fi con ruta secreta por sesión, que lee con
  el mismo lector del reproductor (caché, descargas cifradas, cabeceras y POST de YouTube) y admite saltos (Range).
  YouTube no se toca: las URLs se piden desde el teléfono como siempre.
- **Formato que entiende la Xbox**: `StreamResolver.resolveFor` elige entre lo que da el plan un formato AAC/MP3/FLAC/WAV
  (en YouTube, el M4A en vez del Opus); si no hay, lo de siempre.
- **`CastPlayer`** (`ForwardingSimpleBasePlayer`) toma el lugar del reproductor en la sesión mientras se transmite: la
  cola sigue siendo la del teléfono (que se detiene para no bajar audio de más); play/pausa/adelantar van al aparato;
  sondea cada segundo y al terminar una canción pasa a la siguiente (repetir y aleatorio incluidos). Al dejar de
  transmitir, sigue en el teléfono donde iba, en pausa.
- Control UPnP por socket propio (`LanHttp`): la app solo permite HTTPS hacia internet y no se abrió esa regla.
- Permisos nuevos (normales, sin diálogo): `ACCESS_WIFI_STATE` y `CHANGE_WIFI_MULTICAST_STATE`. Mientras se transmite
  se mantiene la Wi-Fi y la CPU despiertas.
- **Búsqueda con TTL 4** (UPnP pide 2 o más): con TTL 1 la búsqueda no pasaba ni un router (repetidor, red en malla).
- Probado de punta a punta en el emulador contra un reproductor DLNA simulado en la PC (`scratchpad/dlna-sim/xbox_sim.py`:
  responde a SSDP, acepta los comandos, baja el audio del teléfono y lo decodifica entero con ffmpeg). Para que la
  búsqueda saliera del emulador se redirigió con iptables (solo en el emulador) a la PC:
  - Encontró la "Xbox", se conectó y mandó YouTube en M4A (AAC 128k): llegó completo, 177 s decodificados sin error,
    a 2× la velocidad de reproducción.
  - Pausa, reanudar y adelantar desde el teléfono; el adelantar pidió el audio con Range (206 correcto).
  - Al terminar una canción pasó sola a la siguiente; "Siguiente" a mano; una descarga (MP3 320k) llegó en 2,3 s.
  - Música local (WAV): retomó desde donde iba en el teléfono y avanzó sola por varias canciones.
  - Al dejar de transmitir, el teléfono quedó en pausa en el punto de la Xbox y reproduce al darle Play.
- **Falta probarlo con la Xbox real** (sobre todo que tenga "Permitir Play To" y acepte M4A).
- Pendiente si se usa mucho: volumen de la Xbox con los botones del teléfono; mientras se transmite no se cuentan las
  escuchas para el recomendador.

### 2.0.15 (experimental): los fallos de las copias ya no se pierden

- **Registro de fallos** (`ProblemLog` en `core/domain`, `FileProblemLog` en `core/data`): lo que la app resuelve sola sin
  avisar (copia automática que no se guardó, datos de la carpeta Surco que no se pudieron leer o escribir, respaldo que
  no se pudo restaurar) queda anotado en `files/diagnostico/problemas.txt`: los 30 más recientes, una línea cada uno, con
  la clase del error y el mensaje recortado; nunca canciones ni listas. Hacía falta porque R8 quita los logs en producción.
- Va en el archivo técnico de "Reportar un problema" (`problemas`), y solo si la persona lo manda.
- **Tus datos**: si "Hacer una copia ahora" falla, se dice junto al botón (antes no pasaba nada).
- TalkBack: el ícono de carpeta de la ruta en Biblioteca → Carpetas ya tiene descripción.
- Pruebas nuevas: `TrackActionsViewModelTest` (11), `VideoSearchViewModelTest` (8) y `FileProblemLogTest` (4).
  `VideoViewModel` sigue sin pruebas: usa el ExoPlayer real y habría que ponerlo detrás de una interfaz.
- Compilada y firmada en la laptop (pruebas, ktlint, Detekt y Lint). **Falta probarla en el teléfono.**

### 2.0.14 (experimental): NewPipe Extractor v0.27.0

- Sube de v0.26.5 a v0.27.0 (lectura de "n-sig" actualizada, clientes rotos quitados). Se quitaron los encabezados de
  los clientes Android e iOS, que ya no existen en el extractor; `Description.HTML` pasó a `Description.Type.HTML`.
- Huellas: solo 6 entradas nuevas (NewPipe y protobuf 4.36.2), ninguna cambiada.
- Probado con R8 en el emulador: visionOS da audio y video (206), radio, Música popular, Por descubrir, adelantar,
  búsqueda, álbum, descarga sin red, importar lista (182 de 182) y video. Transmitir: solo las pruebas automáticas.
- **Falta probar en el Vivo.** Ya está en `experimental/ui`; si falla, se vuelve a la v0.26.5 revirtiendo ese commit.

#### Probar la 2.0.14 desde la laptop

1. Bajar el código: `git fetch origin`, `git switch experimental/ui`, `git pull --ff-only`.
2. Copiar a mano a la raíz del proyecto `keystore.properties` y `secrets.properties` (de `CLAVE-SONORA`; nunca a git).
   En `keystore.properties` solo se ajusta `storeFile` a la ruta del `.jks` en la laptop.
3. Compilar: `gradlew :app:assembleExperimental`. El APK queda en `app/build/outputs/apk/experimental/app-experimental.apk`.
4. En el Vivo: Opciones de desarrollador → Depuración USB, conectar y aceptar. `adb devices` debe decir `device`.
5. Instalar sin borrar datos: `adb install -r app/build/outputs/apk/experimental/app-experimental.apk`.
   No desinstalar antes. Si dice `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, se compiló sin la llave: revisar el paso 2.
6. Probar: canción en línea sin 403; 5 min con pantalla apagada y una canción completa; radio; Música popular y Por
   descubrir; descargar una y oírla sin red; un video con 1080p; revisar cierres con `adb logcat -d -b crash`.

### 2.0.21: lista para estable (rama `arranque-rapido`)

Medido en el Vivo con la 2.0.20 y Wi-Fi: las 4 de "Selecciones rápidas" en **106–144 ms** con dirección y audio
precargados (antes 700–1100 ms). El usuario pidió pasarla a estable sin lo técnico de las pruebas.

- **Herramientas de prueba solo en la experimental:** `bool/show_test_tools` (`core/ui`, falso) que
  `app/src/experimental/res` enciende. Con él se muestran "Cuánto tardan en sonar" en Diagnóstico y `arranques` en el
  archivo técnico del reporte. Comprobado en el APK estable: `show_test_tools` falso.
- **Cierres a soporte:** el aviso tras un cierre ya no comparte a cualquier app: "Avisar a soporte" abre "Reportar un
  problema" marcado como cierre y en el paso de contarlo; el correo lleva lo escrito, el cierre como
  `cierre-SR-….txt` y el registro de fallos (`problemas`). `CrashLog` (`core/domain`), `AppCrashLog` (`app`). Al mandarlo
  se borra; si se sale sin mandar, se ofrece otra vez. `CrashReports.shareIntent` se quitó.
- Pruebas: `ReportViewModelTest` (4, Robolectric). 618 pruebas, los 7 fallos de siempre en Windows.
- Estable compilada en la laptop (`compilar_estable.ps1`): `Sonora-2.0.21.apk`, `dev.angel.sonora` 221, "Surco:
  Reproductor Música", firma y motor con la huella de producción, mismos 20 permisos que la 2.0.14. **Publicada el
  14 de noviembre** con `tools/publicar_release.py` sobre ese mismo APK (`publicar.sh` compila en el clon y la laptop no
  tiene NDK).
- Propuesto para la siguiente: barra inferior Inicio | Biblioteca | Sin conexión | Explorar (lo propio junto a Inicio).

### 2.0.22 (experimental): el aviso de versión nueva no se pierde (rama `arranque-rapido`)

El usuario encontró que, al quitar el cuadro de actualización, no volvía aunque cerrara y abriera la app (la
2.0.14 lo escondía 12 horas guardado en el teléfono y solo quedaba en Ajustes).

- **"Más tarde" dura mientras la app está abierta:** `PostponedUpdate` pasa a memoria del proceso. Al cerrarla y
  abrirla, el cuadro sale otra vez. El cuadro tiene ahora el botón "Más tarde" (no en una obligatoria).
- **Botón "Actualizar a la versión X" en Inicio** (ícono de actualización, color principal) mientras haya versión
  nueva: `LocalPendingUpdate` (`core/ui`) lo da `MainActivity`; tocarlo vuelve a abrir el cuadro.
- **Varias versiones juntas:** se lee `releases?per_page=20` (una consulta, como antes) en vez de `releases/latest`.
  `GitHubUpdateNotice.pending` elige la más nueva que le toca al teléfono por rollout, instala solo esa y junta las
  notas de todas las saltadas (de la más nueva a la más vieja, cada una con su "Surco X"). Obligatoria si alguna lo era.
- Pruebas: `PendingUpdateTest` (8) reemplaza a `PostponedUpdateTest`.
- Solo sirve desde la versión que lo trae: quien tiene la 2.0.14 o la 2.0.21 sigue con las 12 horas.
- **Publicada como estable 2.0.22** el 14 de noviembre (mismo código, `compilar_estable.ps1` + `publicar_release.py`),
  con las notas de la 2.0.21 más la línea del aviso: quien la había quitado la ve porque es un número nuevo.
  `experimental/ui` y `surco-2.0` adelantadas a `arranque-rapido`.

### 2.0.25 (experimental): seguridad y rendimiento (guía `MEJORAS-SEGURIDAD-Y-RENDIMIENTO.md`)

Un commit por mejora, en el orden de la guía. Todo con pruebas automáticas; lo que pide teléfono real está abajo.

| Mejora | Qué cambió | Archivos | Pruebas |
|---|---|---|---|
| S1 | Respuestas mal formadas de un aparato DLNA (dirección inválida, `Content-Length` negativo o enorme, 200 cabeceras, respuesta por trozos de más de 1 MB) terminan en `IOException`; antes cerraban la app. | `cast/LanHttp.kt`, `Dlna.kt` | `DlnaTest` (+5) |
| S2 | El servidor de la canción escucha solo en la IP del Wi-Fi del aparato (IPv4), un hilo acepta y como mucho 8 atienden (la que sobra se cierra); ruta secreta en tiempo constante. | `cast/CastServer.kt`, `DlnaCastController.kt` | `DlnaTest` (+2) |
| S3 | Solo aparatos con IP privada que coincida con quien respondió (la última usada: IP privada), máximo 32; servicios del mismo host; descripción con tope de 256 KB; XML leído en tiempo lineal. ADR 0033. | `cast/Dlna.kt`, `LanHttp.kt`, `DlnaCastController.kt` | `DlnaTest` (+4) |
| S4 | Opción A (elegida por el dueño): interruptor "Guardar también el historial" en Ajustes → Tus datos → Carpeta Surco (encendido por defecto) y aviso de que otras apps con acceso a archivos pueden leer la carpeta, también en el cuadro del permiso. Apagado: el archivo va sin escuchas, se guarda al momento y se borran las copias de `anteriores/`; una escucha nueva no reescribe el archivo. ADR 0034. | `backup/SonoraDataFolder.kt`, `Settings.kt`, ajustes cifrados, `DataFolderViewModel.kt`, textos es/en | `SonoraDataFolderTest` (+4) |
| S5 | El CI corre también en `experimental/ui` y `surco-2.0`; cada acción fijada por commit (SHA sacado con `git ls-remote`); Dependabot semanal. | `.github/workflows/ci.yml`, `.github/dependabot.yml` | — |
| S6 | Solo pueden conectarse al servicio de música la propia app, las apps de sistema, quien tiene permiso de control de medios, el control de la plataforma, Android Auto y el asistente; el resto se rechaza (y queda en el registro como "Control rechazado"). Regla copiada de `VideoControllers` (los módulos no dependen uno del otro). En el Vivo del dueño la app de Google no viene de fábrica: se agregó `com.google.android.googlequicksearchbox` a los de confianza para que "pon … en Surco" siga sirviendo (solo conectar, no explorar). | `PlaybackControllers.kt`, `PlaybackService.kt` | `PlaybackControllersTest` (4) |
| S7 | `tools/publicar.sh` usa `SURCO_PUBLISH_TOKEN` (token limitado a `sonora-releases`) si existe; si no, el de git con un aviso. | `tools/publicar.sh`, `README.md` | `bash -n` |
| S8 | Fuera los `.pyc` del repositorio; `__pycache__/` y `*.pyc` en `.gitignore`. | `.gitignore` | `git ls-files` sin `pyc` |
| S9 | Los reportes de cierre dejan de cada URL solo esquema y host, y ocultan `content://` y rutas de `/storage` y `/sdcard`; las líneas `at …` intactas. | `crash/CrashReports.kt` | `CrashReportsTest` (+1) |
| R1 | El recomendador comparte la biblioteca entre cargas (`shareIn`, se suelta a los 60 s, `replayExpirationMillis = 0`). Lo analizado ya estaba en memoria desde la 2.0.9 (`RoomTrackFeaturesStore`), así que esa parte de la guía no hizo falta. | `TasteModel.kt` | `DefaultRecommenderTest` (+1) |
| R2 | El guardado automático de la carpeta Surco solo escribe con escuchas nuevas o cambios; "Guardar ahora" siempre escribe. | `backup/SonoraDataFolder.kt` | `SonoraDataFolderTest` (+4) |
| R3 | La preparación de YouTube pasa de `SonoraApp` a `MainViewModel.onForeground`: ya no corre cuando Android despierta la app por el widget o la revisión de versiones. | `SonoraApp.kt`, `MainViewModel.kt` | `StreamWarmupTest` |
| R4 | Índice `(trackId, startedAt)` en `play_events` en lugar del de `trackId` solo; base **v14** con `AutoMigration(13, 14)`. | `Entities.kt`, `SonoraDatabase.kt`, `schemas/.../14.json` | `MigrationTest` (+1), `HistoryIndexTest` |
| R5 | La cola solo se reconstruye con `TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED` (no al conocer la duración). | `QueueChanges.kt`, `MediaControllerPlaybackController.kt` | `QueueChangesTest` (2, ExoPlayer real) |

**Números (método igual antes y después):**
- R2: sin cambios, reescrituras de la carpeta por hora: 4 → 0 (se deduce del código: el bucle de 15 min ya no escribe).
- R4: 2 000 canciones y 20 000 escuchas en Robolectric, mediana de 7: "Escuchado recientemente" 10.5 → 5.6 ms
  (`SCAN … USING COVERING INDEX`); "Más escuchadas" 10.2 → 10.4 ms (sin cambio: filtra por `fraction`, que no está en el
  índice). No es un teléfono: falta medir con el historial real del dueño.
- R1: falta medir `radio()` en el Vivo (3 veces antes y después). Las pruebas cuentan lecturas: 2 cargas seguidas leen la
  biblioteca 1 vez.

**Lección:** al medir R4 se compiló con `VERSION = 13` y el índice nuevo, y Room reescribió `13.json`. Se restauró con
`git checkout` antes de generar la migración. Nunca compilar con un cambio de entidades sin subir antes la versión.

**Falta (necesita teléfono o decisión):**
- Verificación manual de S2/S3 con la Xbox o TV: buscar, conectar a la última usada, transmitir canción local,
  descargada y en línea, adelantar, cambiar de canción y 5 min con la pantalla apagada.
- R3: cronometrar la primera canción en línea tras abrir la app, en la 2.0.24 y la 2.0.25.
- R5: la cola refleja al instante agregar, quitar, mover, aleatorio y el mix infinito.
- S5: subir y ver una corrida en verde en Actions (puede fallar la primera vez: nunca corrió sobre este código).
  Primera corrida (CI #37): gitleaks marcó `KEY_TEMPLATE = "AES256_GCM_HKDF_1MB"` de `DownloadCipher.kt` (commit
  77191d8), que es el nombre de una plantilla de Tink y no una clave. Se ignora solo ese hallazgo en `.gitleaksignore`.
  "Compilar, analizar y probar" también falló; falta ver su error.
- S4: en el teléfono, apagar el interruptor y ver que `Surco/datos/anteriores/` queda vacío y que el archivo ya no
  trae `history` con escuchas.
- **S6**, comprobado en el Vivo (18/11, sin ningún "Control rechazado" en el registro): botones de medios (los de
  audífonos: reproducir, pausar, siguiente, anterior, botón de cable), notificación de Surco Exp, tarjeta de música de
  Vivo (Origin Player) y el mosaico de reproducir/pausar. La música sigue con la pantalla bloqueada. **Falta a mano**:
  controles de la pantalla de bloqueo, audífonos Bluetooth reales, "Ok Google" y reloj/pulsera si el dueño usa uno.
  Sin probar: widget (no está puesto), Android Auto (sin auto ni DHU).
- **R6** (audio por trozos): **descartado** por el criterio de la guía (mejora < 30 %). Experimento del 18/11 en el
  Vivo, Wi-Fi de casa: `ChunkedDataSource` (copia del de videos, trozos de 4 MB) debajo de `CacheDataSource`, APK de
  prueba instalado encima de la experimental y luego la normal de vuelta; el código no se subió. Canciones de YouTube de
  4 min o más sin caché, distintas en cada corrida; "salto" = tocar el 70 % de la barra hasta que vuelve a avanzar
  (medido con `dumpsys media_session`, resolución ~0.3 s):
  - normal: 3 101 / 3 202 / 3 297 / 3 478 / 3 808 / 9 985 ms → mediana **3 388 ms**; búfer a los 10 s: 42 / 43 / 5 /
    50 / 55 / 45 s.
  - por trozos: 3 089 / 3 161 / 3 183 / 3 187 / 3 225 / 3 289 ms → mediana **3 185 ms (−6 %)**; búfer 51 / 53 / 54 /
    43 / 50 / 51 s; arranque (tocar → suena) 280 / 315 / 271 ms, igual que sin trozos (mediana 275).
  - Lo único a favor: la normal tuvo un caso frenado por YouTube (Bohemian Rhapsody, 10 s y 5 s de búfer) y por
    trozos ninguno en 6. Si eso se vuelve frecuente, vale repetir con más corridas; con estos números no se integra.

**Comprobado en el teléfono (Vivo V2547A, Android 17, 18/11):**
- R4: la 2.0.25 abre sobre los datos reales (base v14) sin cierres; arranque en frío 1.2 s.
- S4: apagado, el archivo pasa de 58 784 a 7 260 bytes con `"history":[]` y `anteriores/` queda vacía; encendido
  vuelve a guardar el historial. Los datos del dueño se respaldaron antes y quedaron como estaban.
- R3 (tocar una canción de YouTube recién abierta la app → suena), 3 veces cada una: 2.0.24 264 / 287 / 265 ms,
  2.0.25 707 / 262 / 275 ms. Sin diferencia fuera del ruido.
- R5: mover (arrastrando), quitar (deslizando), "Reproducir siguiente" y aleatorio se reflejan al instante y la tecla
  "siguiente" pone lo que la cola muestra. Ojo para quien pruebe con adb: `input draganddrop` no suelta la fila (la
  pantalla la mueve pero el reproductor no, también en la 2.0.24); `input swipe` lento sí.
- S2/S3: Transmitir no encontró aparatos ni en la 2.0.24 ni en la 2.0.25 (la Xbox/TV no estaba encendida): sigue
  pendiente.

### 2.0.23 (experimental): Biblioteca junto a Inicio (rama `arranque-rapido`)

- Barra inferior **Inicio · Biblioteca · Sin conexión · Explorar** (antes Inicio · Explorar · Biblioteca · Sin
  conexión): lo propio junto a Inicio, lo que se descubre al final. Solo cambia el orden de `TopLevel`; la burbuja y el
  deslizamiento entre pestañas lo siguen solos.
- Siguiente paso posible (opción B): tres pestañas, con "Sin conexión" como filtro "Descargadas" dentro de Biblioteca.

### 2.0.26 (experimental): lo que se ve, antes de pasar a estable

Cuatro mejoras elegidas por el dueño de las que salieron al probar la 2.0.25 en su Vivo (ideas 1, 5, 6 y 7):

| # | Qué se vio | Qué cambió | Pruebas |
|---|---|---|---|
| 1 | "Mi mix 4 · LLC, Growth" en Tus grupos de gusto. Revisado su historial: "LLC" es un artista ("Not Yesterday (feat. Luna)") y "Growth" quien subió una canción de anime de su lista; el que sí era basura es el anuncio "Cindys Florida LLC Formations" (Audius, sonó 1 vez desde una recomendación). | Lo que no es música (`Recommendable.soundsLikeMusic`: anuncios, pódcasts, entrevistas) ya no suma a artistas ni géneros, no forma grupos ni cuenta para la sesión; sin borrar historial (se recalcula al cargar). "Saltado varias veces" y "escuchado hace poco" siguen mirando todo. El filtro de anuncios ya no confunde a un artista llamado solo "LLC"/"Inc" ni a un "DJ_… LLC". | `DefaultRecommenderTest` (+1), `OnlineCandidatesTest` (+1) |
| 5 | En Ajustes, "Tus datos" era título de sección y opción a la vez; dentro, otro "Tus datos" y "Carpeta Surco" repetido. | Sección "Datos y privacidad"; en Tus datos, "Historial y respaldo"; la fila de la carpeta se llama "Guardado automático". | compila; ver en el teléfono |
| 6 | Apagar "Guardar también el historial" no mostraba nada (solo avisaba si fallaba). | Aviso "Historial quitado de la carpeta y copias anteriores borradas". | `DataFolderViewModelTest` (4) |
| 7 | La experimental decía "Surco/datos" y su carpeta es "Surco Exp". | `UserDataFolder.folderName` (sin tocar el disco) y los textos de la carpeta lo usan: título, guardado, descargas y "Datos guardados en…". El aviso de privacidad sigue hablando de "la carpeta Surco" en general. | `SonoraDataFolderTest` (+1), `DataFolderViewModelTest` |

**Segunda ronda de la 2.0.26 (pedida por el dueño al probar la estable; misma versión, probado en vivo sin subir el
número):**

| Qué pidió | Qué cambió | Pruebas |
|---|---|---|
| "Fluidez de la pantalla" sin datos de su teléfono ("Hasta 144 Hz en este teléfono") | Solo las frecuencias que reporta la pantalla de cada teléfono (≥ 30 Hz, misma resolución); con una sola no se muestra. La más alta dice "La más fluida" y la más baja "Gasta menos batería". "La máxima" guardada de antes se marca como la más alta. Se aceptan valores guardados como 30 o 144. | `RefreshRatesTest` (2); en el Vivo: 60 / 90 / 120 / 144 |
| Quitar el modo técnico al 100 % | Sin las 5 tocadas en "Versión", sin "Avanzado", sin catálogos, cadena de YouTube, servidores, claves, caché ni la pantalla Diagnóstico (borrada). "Videos de YouTube" y "Saltar patrocinios" pasan a una sección "Videos" normal. "Ahorro de batería al escuchar" y "Cifrar descargas" quedan para todos; bit-perfect USB y la caché se quitaron (se quedan con su valor). El campo `technicalMode` sigue en los ajustes cifrados solo para leer los de antes. | `SettingsViewModelTest` |
| Proveedores: solo nombre y "En línea" / "Con problemas", y poder reportarlo | Pantalla "Estado del servicio" (Ajustes → Acerca de): un servicio por catálogo encendido, "En línea" (verde) mientras alguno de sus planes funcione, "Con problemas" (rojo) si todos tienen el circuito abierto o 3+ fallos sin aciertos en 24 h; botón a "Reportar un problema". | `ServiceHealthTest` (3); en el Vivo: Audius, YouTube e Internet Archive "En línea" |
| En la búsqueda, sin la fuente | Las filas de canciones dicen solo "Artista · duración" en toda la app; en la búsqueda, las de internet van juntas en "Canciones" / "Más canciones" y sin repetir las del teléfono; "No respondió: YouTube" pasa a "Algunos resultados de internet no cargaron". También sin fuente: "Tendencias" en Explorar, "En línea" en Opciones de calidad y "Fuente: En línea / Descargada / Este teléfono" en Detalles de calidad. `providerLabel` se borró. | `SameSongKeyTest` (2); en el Vivo: ninguna mención de una fuente |

**Estable 2.0.26 probada encima de la 2.0.24 en el Vivo (con sus datos reales, carpeta Surco respaldada antes):** misma
cuenta de Tus datos antes y después (633 escuchas, 23 Me gusta, 3 No me gusta, los mismos 3 grupos), sin cierres,
permiso de música conservado, suenan una de la biblioteca y una de YouTube, teclas de medios bien, la carpeta se
guarda al salir con el historial encendido por defecto. (Esa prueba fue con la 2.0.26 antes de la segunda ronda.)

**Publicada como estable 2.0.26** el 19 de noviembre con `tools/publicar.sh` (firma `20546b8c…`, motor con huella en 2
ABI; APK sha256 `3aceb928bc770d92…`), con las notas de `app/release/notas-2.0.26.md`. Control de calidad completo en
verde antes de publicar. Quien tenía claves propias (Last.fm, AcoustID, Jamendo, yt-dlp) las conserva pero ya no las
puede ver ni cambiar.

### 2.0.26 (experimental): librerías al día, primera tanda (21/11)

Misma versión (se prueba en vivo). Compose va aparte en una segunda tanda porque cambia cómo se ve.

| Librería | Antes | Ahora | Por qué |
|---|---|---|---|
| kotlinx.serialization | 1.12.0 | 1.13.0 | La 1.12.0 envolvía los errores de los serializadores; sus autores lo revirtieron en la 1.13.0. `JsonElement.toString` hasta 2× más rápido. |
| Paging | 3.5.2 | 3.5.3 | Arreglos al llegar al final de la lista y al soltar páginas (Biblioteca → Canciones). |
| SQLCipher | 4.19.1 | 4.20.0 | SQLite 3.54.1 y arreglo al fallar `cipher_migrate`. |
| Lifecycle | 2.11.0 | 2.11.1 | `currentStateFlow` devuelve siempre la misma instancia. |
| Guava | 33.7.2 | 33.8.0 | Mantenimiento. |
| AGP / KSP | 9.4.1 / 2.3.12 | 9.5.2 / 2.3.14 | Herramientas de compilación. |
| Robolectric / Roborazzi / UIAutomator | 4.17 / 1.76.0 / 2.4.0 | 4.18.1 / 1.79.0 / 2.4.1 | Solo pruebas. |

- Huellas nuevas en `gradle/verification-metadata.xml` (`--write-verification-metadata sha256`); solo entraron esas
  librerías y lo que traen AGP y Robolectric.
- El Lint de AGP 9.5 revisa los permisos por módulo: `engine/playback` y `engine/video` declaran ahora
  `ACCESS_NETWORK_STATE` (la app ya lo tenía; el APK queda con los mismos permisos).
- Control completo en verde: ktlint, Detekt, 670 pruebas (0 fallidas, 5 omitidas), Lint, `assembleExperimental` y
  `assembleBenchmark` con R8. Firma `20546b8c…`.
- **Falta probar en el Vivo** con sus datos (base cifrada con el SQLCipher nuevo): abrir, Biblioteca → Canciones hasta
  el final, una de YouTube, respaldo de la carpeta.

### 2.0.27 (experimental): "Tus audífonos" y la calidad que baja de golpe (24/11)

El dueño nota que a veces la calidad baja de golpe en sus audífonos y pidió un apartado con sus audífonos Bluetooth y
su calidad máxima.

**Pruebas en el emulador (estable 2.0.26, root, proxy `proxy_lento.py` que corta hosts; script `corte.sh`):**
- Hipótesis: tras un corte de red a mitad de canción el reproductor reabre, `resolve()` da otro plan (StreamRecovery
  salta el que falló) o el Plan D (otra grabación en Audius/Archive) y sigue en el mismo segundo con otra calidad.
- Control sin corte, corte de **todo** googlevideo 80 s a los 21 s y corte **solo del servidor en uso** 120 s a los
  23 s (como al pasar de Wi-Fi a datos: la URL ligada a la IP muere). En los tres: siempre `PLAYING`, ni una traba, y la
  caché de Media3 (`exoplayer_internal.db`, clave `uri|plan|tipo|kbps`) con **un solo archivo por canción** (NewPipe,
  Opus 127–171 kbps). Ni un intento de reconexión durante el corte: con buena red el reproductor baja 3–4 MB (varios
  minutos) en los primeros segundos. **Descartado** como causa con buena red.
- Revisado en el código: la calidad elegida no baja sola (Opus 50 nunca le gana a AAC 128); el ahorro de batería
  (offload) viene apagado y se desactiva con EQ o normalización.
- Quedan dos sospechosos que el emulador no puede reproducir: **el Bluetooth** (códecs adaptativos que bajan con mala
  señal; modo llamada/SCO cuando otra app usa el micrófono) y **el limitador** de `AudioEffectsController` (−1 dB,
  10:1) cuando la normalización sube hasta +6 dB una canción bajita o el EQ sube bandas: en un coro fuerte "aplasta".

**Lo nuevo:**
- **Ajustes → Calidad de audio → Tus audífonos** (`HeadphonesScreen`): los conectados con el códec en uso, lo máximo
  que pueden con el teléfono ("LDAC · 24 bits / 96 kHz · hasta 990 kbps"), los otros que soportan, aviso si usan menos
  de lo que pueden, y los que ya se conectaron. El detalle de calidad del reproductor muestra el códec en uso.
- Cómo se sabe: `getCodecStatus` es solo del sistema; se escucha el aviso `CODEC_CONFIG_CHANGED` (llega al conectar y
  al cambiar de códec; permiso "Dispositivos cercanos", Android 13+) y se guarda por audífonos (`HeadphonesStore`, una
  huella de la dirección, 10 como mucho). Además se intenta `getCodecStatus` por reflexión (algunos teléfonos lo
  responden; si no, queda lo guardado o el próximo aviso).
- **Una bajada de códec con la música sonando se anota en el registro de fallos** (`audifonos`: "LDAC → SBC"), que va
  en el archivo técnico del reporte: así se sabrá si la bajada de calidad es del Bluetooth.
- Pruebas: `HeadphonesTest` (6), `HeadphonesStoreTest` (4).
- **Falta en el Vivo con sus audífonos:** que aparezcan nombre y códec (conectar con Surco abierta), el permiso, y si la
  reflexión responde en Android 17.

**Importar de YouTube Music o Spotify (pedido el 24/11):** Ajustes → Tus datos → "Importar de YouTube Music o Spotify".
- Lee el .zip de **Google Takeout** (YouTube y YouTube Music; carpetas en el idioma de la cuenta) o el de **"Descargar
  tus datos" de Spotify**, o un CSV/JSON suelto (`ServiceExportParser`, solo CSV/JSON, 20 MB por archivo y 200 MB en total).
- Takeout: cada lista es un CSV con el ID de video (formato nuevo `Video ID, …` y el viejo con un bloque de título); la
  biblioteca de YouTube Music da título, artista y álbum (y se importa como "Tu biblioteca de YouTube Music"); el
  historial en JSON da títulos por ID. Lo que quede sin título se pide al oEmbed público de YouTube.
  "Música que me gusta" pasa a Me gusta.
- Spotify: `Playlist*.json` y `YourLibrary.json` (las guardadas → Me gusta); cada canción se busca en YouTube Music con el
  mismo emparejado de las listas por enlace (`SongFinder`, en `LinkPlaylistReader`).
- `DefaultServiceExportImporter`: 4 a la vez, hasta 5 000 canciones, cada una una sola vez aunque esté en varias listas;
  corre en el alcance de la app (se puede salir). Pruebas: `ServiceExportParserTest` (7).
- **Falta probar con un Takeout real** del dueño (los nombres de columnas pueden variar) y uno de Spotify.

### 2.0.28 (experimental): un Takeout de 25 GB (25/11)

El Takeout del dueño pesa 25 GB (videos subidos o todo Google). La 2.0.27 cortaba en las primeras 3 000 entradas o
200 MB de CSV/JSON y podía no llegar nunca a la carpeta de YouTube. Ahora `ServiceExportParser.isRelevant` solo guarda
los CSV/JSON de la carpeta de YouTube (o los de Spotify, o de un .zip propio) y salta lo demás; los topes cuentan solo
lo guardado. Sigue leyendo el .zip de principio a fin (unos minutos con varios GB). Prueba: 4 000 JSON de Fotos antes de
YouTube. Recomendado al dueño: un Takeout solo de "YouTube y YouTube Music", sin "videos" y con el historial en JSON.

**Con el Takeout real del dueño (3.7 MB, español, 25/11):** listas "Nombre videos.csv" (con espacio), carpeta con
espacio duro, `playlists.csv` (índice) y "Watch later videos.csv"; la biblioteca de YouTube Music trae solo
`ID de video, Song Title` (sin artista); el historial vino en HTML (60 MB, se salta). Cambios: la columna del ID se
reconoce por palabras ("Agregar los vi**de**os nuevos…" ya no pasa por ID), se quita " videos"/"-videos" del nombre,
"Ver más tarde" no se importa, y sin artista se completa con el oEmbed manteniendo el título. Prueba con la misma forma.

**Barra para bajar rápido** (`FastScrollbar`, core/ui): aparece al desplazar listas de 30 o más, se arrastra para
saltar a cualquier punto y se esconde sola (escondida no recibe toques). En Biblioteca (Canciones, Listas, Álbumes y
Artistas, en lista o cuadros), dentro de una lista y en Me gusta / álbum / artista. En Canciones por título muestra la
letra en una burbuja.

### 2.0.47 (experimental): el artista se puede tocar en todas las canciones (29/11)

Pedido del dueño: "que se agregue en todas las canciones, que cuando salga el artista te redirija a lo del artista,
menos de la barra pequeña del reproductor; solo picándole al nombre". `ArtistLink` (core/ui) en `TrackRow` y
`RemoteTrackRow` (Inicio, Selecciones rápidas, búsqueda, Biblioteca, listas, álbumes, página del artista), la cola y
el reproductor grande: tocar el nombre abre su página (pestañas Álbumes y Canciones); tocar el resto de la fila
reproduce como siempre. Con varios artistas se elige cuál. `TrackActions.openArtist` lo conecta a la navegación (y
cierra el reproductor). La barra pequeña y las tarjetas de los carruseles no cambian.

### 2.0.46 (experimental): cierres por la Xbox, registro de diagnóstico, videos a la TV, artista tocable (29/11)

Pedidos del dueño (29/11): la Xbox ya suena con la 2.0.45 pero "mejora la interfaz que se muestra"; "la app se está
cerrando mucho" en otro teléfono, solo con la Exp y desde la 2.0.45; una opción que "esté recopilando la información
de la experiencia del app" para mandarla a soporte o descargarla; transmitir videos "desde nuestro propio reproductor
en 1080p al menos"; tocar el artista debajo de la canción para ver sus álbumes y todas sus canciones; y lo pendiente.

- **Cierres (2.0.45):** al dejar de transmitir, `CastServer.stop()` interrumpe a los hilos que esperaban en
  `WavTranscode` (`lock.wait`); el `InterruptedException` no se atrapaba y cerraba la app. Ahora es
  `InterruptedIOException` (fin normal). `WavTranscode.run`, `CastServer.serve` y `warmUp` atrapan cualquier error de
  su hilo (un decodificador raro ya no cierra la app). Sin el registro del otro teléfono: es la causa más probable.
- **Registro de diagnóstico** (`Diagnostics`, `FileDiagnostics`, ADR pendiente): pantallas (`AppDiagnostics` en la
  navegación), reproducción (`PlaybackDiagnostics`: errores con código, esperas de más de 2 s, por qué cambió la
  canción, sin decir cuál), transmisión, problemas (`FileProblemLog` los reenvía), poca memoria, inicio y cierres.
  Al abrir se leen las salidas de Android (`ExitReasons`, Android 11+: motor nativo, ANR con su traza, fallo al
  iniciar) y se ofrecen para avisar a soporte. Dos archivos de 1 MB que rotan; todo pasa por `redact` (sin URLs, rutas
  ni `content://`). Encendido de fábrica en la Exp, apagado en la estable. Ajustes → Acerca de → Estado del servicio:
  interruptor, "Compartir registro" y "Guardar en Descargas" (MediaStore). "Reportar un problema" lo adjunta.
  Cada cierre también va a `Surco[ Exp]/Fallos/` (últimos 10, con el permiso de todos los archivos).
- **Pantalla de la Xbox:** el WAV lleva título, artista y álbum (`LIST INFO`: INAM, IART, IPRD) y la portada la sirve
  el teléfono por HTTP (`artwork`, `JPEG_TN`); `CastServer.KEEP` de 4 a 8 (canción, siguiente y sus portadas).
- **Videos a la TV/Xbox en 1080p** (`TsMuxer`, `TsVideoCastSource`, `CastServer.Entry.live`, `castVideo`):
  YouTube da 1080p con imagen H.264 y sonido AAC aparte; el teléfono los junta al vuelo en MPEG-TS sin recomprimir
  (DTS reconstruido de los PTS con 4 cuadros por delante, PCR en la imagen, SPS/PPS y tablas en cada cuadro clave,
  ADTS del csd-0). Lee con el mismo lector del reproductor de videos (cabeceras de YouTube, por trozos). Adelantar le
  vuelve a mandar el video desde ese momento (funciona aunque el aparato no sepa). Botón "Transmitir" en el video con
  aparatos y controles (pausa, ±10 s, detener). Más de 1080p no (VP9/AV1). **Falta probarlo en la Xbox.**
- **Artista tocable** en el reproductor (`ArtistLink`; con varios, se elige) → su página con pestañas "Álbumes" (de
  dos en dos) y "Canciones" (las más buscadas y las de cada álbum, sin repetir, se van sumando).
- **Canales como artistas:** si un canal sube música de otros ("Ryuu Music", "Daily Earfood", canales de letras), el
  artista sale de "Artista - Canción" del título (`uploaderArtist`; los "- Topic" no cambian). Acceso rápido ya no
  muestra sellos ("… Music", "… Records").
- **Explorar → género:** primero lo popular de YouTube ("rock hits"); Audius/Jamendo después.
- No se pudo: Bruno Mars en "Die With A Smile" (YouTube Music no lo da ni en el título ni en el canal).

### 2.0.45 (experimental): la Xbox recibe WAV y la traducción de letras por línea (29/11)

Reporte del dueño: la Xbox dice "No se puede abrir playtoreceiversource: Usa una configuración de codificación no
admitida. 0xC00D3E84". No hay documentación pública de ese código ni lista actual de formatos del Reproductor
multimedia de la Xbox (las referencias hablan de MP3, AAC/M4A, WMA y WAV; nada de Opus/WebM). Ya se pedía AAC para
transmitir (`playableOnDevice`), pero: (1) si no había AAC se mandaba Opus igual, y (2) el AAC de YouTube viene en MP4
fragmentado (DASH), que muchos receptores rechazan.
- `WavTranscode` (nuevo): baja la canción con el mismo lector del reproductor, la decodifica con MediaCodec y escribe
  WAV PCM 16 bits; el tamaño sale de la duración, así que el aparato puede empezar y adelantar (Range) mientras se
  convierte (si pide lo que aún no está, espera). Flotante → 16 bits si el decodificador da flotante.
- `CastServer.Entry.converted`: sirve esa conversión con Content-Length/Range.
- `DlnaCastController.needsWav`: Xbox y Windows ("Reproducir en") siempre WAV; cualquier otro aparato también si no hay
  formato que entienda (ya no se manda Opus). Caché `cast-wav` (4 como mucho), se borra al dejar de transmitir.
- Pruebas: `WavFormatTest` (cabecera, tamaño, flotante, qué aparatos). **Falta probarlo en la Xbox** (el dueño).

**La traducción de letras, de verdad:** con la 2.0.44 seguía "No se pudo traducir" en el teléfono. Causa: mandando la
letra entera con saltos de línea, Google quita el renglón vacío del final y los renglones ya no cuadran (la app no
muestra traducciones desfasadas). Ahora cada línea va como un texto aparte (varios `q` por pedido, de 50 en 50) y
vuelve una traducción por línea, en orden (`parseChromeLines`, `byLine`; el idioma es el más detectado). Pruebas en
`OnlineLyricsTranslatorTest`.

### 2.0.44 (experimental): la traducción de letras vuelve a funcionar (28/11)

Prueba general en el Vivo con la 2.0.43 (pedido del dueño: "prueba TODO"): reproducir (~0.2 s), siguiente/anterior/
pausa (botón y teclas), letra, cola, búsqueda ("save your tears ariana", "blinding lights", "despacito" con la original
primero), página de artista, estados de ánimo, Explorar, Sin conexión y Biblioteca sin cierres. Encontrado:
- **"No se pudo traducir"**: el traductor de siempre (`translate.googleapis.com … client=gtx`) responde con la página
  "Sorry…" de Google (bloqueado; igual desde la PC). `OnlineLyricsTranslator` usa ahora el del traductor de Chrome
  (`clients5.google.com/translate_a/t?client=dict-chrome-ex`, `[["texto","en"]]`, respeta renglones y vacíos) y deja
  el otro de respaldo; el HTML de "Sorry…" ya no se toma como traducción. Prueba: `parseChrome`.
- Pendiente (el dueño pidió subir así): canales que salen como artista ("Ryuu Music" en Acceso rápido, cuya página no
  carga; "Daily Earfood" en Selecciones), y Explorar → Rock trae canciones que no son rock (tendencias de Audius).

### 2.0.43 (experimental): karaokes debajo de la original (28/11)

Probada la 2.0.42 en el Vivo: "Starboy (feat. Daft Punk)" ya sale con "The Weeknd feat. Daft Punk", "Price Tag" con
"Jessie J feat. B.o.B" y "die with a smile" trae primero la de Lady Gaga (antes 11.ª). Pero "save your tears ariana"
seguía con 4 karaokes arriba: la original es "Save Your Tears (Remix)" y el "remix" la penalizaba igual que a ellos.
- `SearchRelevance.coverPenalty`: los títulos que se anuncian como karaoke ("Originally Perf(o)rmed By", "Made Popular
  By", "As Popularized By", "In The Style Of", "Karaoke/Instrumental Version", "Tribute To") bajan 25 puntos, salvo que
  se busque karaoke, instrumental o cover. Prueba en `SearchRelevanceTest`.
- Pendiente: "Die With A Smile" sale solo con "Lady Gaga" (YouTube Music no pone a Bruno Mars en el título ni en el
  canal).

### 2.0.42 (experimental): artistas por nombre completo, canciones con dos artistas y búsqueda sin covers arriba (28/11)

Probada la 2.0.41 en el Vivo: 8 vueltas sin noticias ni cierres, pero la 3.ª trajo banda ("Grupo Genial", "Banda La
Genial Zirahuen", "Grupo Genial Del Amor") y la 7.ª y 8.ª repetían las de la 0 y la 1.
- `Queries.artist`: se comparaba con "contiene" y con "GENIAL" (de "GENIAL, Robin Schulz") entraba cualquiera con
  "genial" en el nombre. Ahora por nombre completo de cada persona (`SongIdentity.artists`, sin espacios ni sufijo del
  canal): "BrunoMarsVEVO" sí es Bruno Mars; "Grupo Genial Del Amor" no es GENIAL. Prueba nueva.
- `SHOWN_ROUNDS` de 3 a 10.

**Canciones con dos artistas** (pedido del dueño: "pongo una canción de The Weeknd con alguien más y solo sale The
Weeknd"). Probado en el Vivo: "Starboy (feat. Daft Punk)" salía con artista "The Weeknd". YouTube pone en el artista solo
el canal; el invitado va en el título.
- `YouTubeCommon.creditedArtist`: suma los invitados del título ("(feat. X)", "[ft. X]", "(with X)", "(con X)", "… ft. X"
  al final) como "The Weeknd feat. Daft Punk". Con "feat." el resto de la app ya cuenta a cada uno por separado (Acceso
  rápido, recomendador, página del artista, la búsqueda de letra acepta "uno contiene al otro"); con coma se partirían
  nombres como "Tyler, The Creator". No cuenta "(with lyrics)", "(con letra)". Prueba: `YouTubeCommonTest`.

**Búsqueda con covers y karaokes antes que la original.** "die with a smile": la de Lady Gaga salía 11.ª, detrás de
covers de Audius ("San Turruido", "Eric Brownson") y videos de letra; "save your tears ariana": solo karaokes.
- La pantalla mostraba un catálogo detrás del otro. `SearchRelevance.merge` los junta por relevancia y, en empate,
  YouTube primero (ahí están las originales).
- Un canal de karaoke ("ZZang KARAOKE") baja como un cover, salvo que se busque karaoke. Pruebas en
  `SearchRelevanceTest`.

### 2.0.41 (experimental): sin noticias en Inicio (28/11)

Probada la 2.0.40 en el Vivo: 5 vueltas de deslizar sin repetir, sin "0:00" y sin cierres, pero la 5.ª trajo
"IS CASH DISAPPEARING IN MEXICO? …" (El Heraldo de México). Venía del respaldo de la radio: cuando YouTube Music no
tiene radio para una canción, `NewPipeRelatedTracks` usa "A continuación" de YouTube, donde se cuela de todo.
- `NewPipeRelatedTracks.looksLikeMusicVideo`: en ese respaldo solo pasa lo que se ve como canción por el título
  ("Artista - Canción", official, lyrics, audio, feat, remix, cover…) o por el canal (- Topic, VEVO, Records, Music).
- `Recommendable.NOT_MUSIC`: nombres de canales de noticias (heraldo, milenio, televisa, tv azteca, latinus, cnn, bbc
  news, el financiero, bloomberg, reuters). "news" sola no ("Huey Lewis and the News"). Prueba en
  `OnlineCandidatesTest`.

### 2.0.40 (experimental): búsqueda de errores (28/11)

Pedido del dueño: "busca errores o bugs". En el Vivo: sin cierres ni ANR en el registro de Android (estable y Exp); 6
actualizaciones seguidas de Inicio, reproducir, siguiente/anterior (botón y tecla multimedia), letra y búsqueda bien.
Una vez la tecla "siguiente" no cambió de canción y no se pudo repetir (posible: Android la mandó un momento a la
estable, abierta en segundo plano). Arreglado:
- **Hilos en las tandas de Inicio (2.0.38):** `recentlyShown` (ArrayDeque) se modificaba al deslizar mientras el armado
  en segundo plano la recorría (`ConcurrentModificationException` tragada: menos tandas listas). Ahora es una lista que
  se reemplaza entera (`@Volatile`); `upcoming.clear()` al olvidar datos o elegir gustos va con `upcomingLock`.
- **Deslizar esperaba a la actualización automática:** `showNextRound` tomaba `refreshLock`, que la actualización
  tiene mientras consulta internet (segundos). Ya no lo toma; si la actualización termina después, respeta la tanda
  que se está viendo (`swipes`, `settled`).
- **"0:00" en canciones sin duración conocida** (p. ej. "Andora - Dawn"): `songDuration` no pone nada en `TrackRow` ni
  en la cola. El reproductor sigue mostrando 0:00 como tiempo.
- Visto y no cambiado: un artista fijado a mano con nombre de canal ("artist:OllyMursVEVO") ya no coincide con el
  nombre que muestra Acceso rápido desde la 2.0.35 ("Olly Murs"); raro, se deja anotado.

### 2.0.39 (experimental): las semillas que rotan son música (28/11)

**Publicada como estable el 28/11** (`v2.0.39`; APK en `v2.0.39-instalar`, sha256 `e7511206…a669`, firma y motor con la huella `20546b8c…`). Probada antes en el Vivo: 6 vueltas de deslizar en Inicio sin repetir ni videos que no son música.

Medido en el Vivo con la 2.0.38: 4 vueltas de deslizar en Inicio, **0 canciones repetidas** entre una y otra (las 4 a
la vista cambiaron cada vez) y el cambio es casi inmediato (leer la pantalla por adb tarda 2.2 s y la vuelta completa
medía ~2.5 s). Pero la 4.ª vuelta trajo videos que no son música ("Mexican Army Black Hawk…", "NFL Halftime Show",
"Call of Duty has abandoned itself…"): una semilla sorteada era un video suelto del historial.
- `TasteModel.isMusicSeed`: una semilla que rota necesita Me gusta o un artista con 2 canciones escuchadas, y parecer
  música (`Recommendable.soundsLikeMusic`).

### 2.0.38 (experimental): Inicio con 3 actualizaciones listas por delante (28/11)

Pedido del dueño: "el actualizar del inicio sea más rápido y haya más canciones distintas" y "que se precarguen por
delante mínimo 3 actualizaciones ... para cuando le dé de nuevo actualizar ya esté precargada". Antes, deslizar
recalculaba el perfil y volvía a pedir a internet las radios de las mismas 6 favoritas (~2.6 s y casi las mismas
candidatas); solo se ponía primero lo no visto.
- `DefaultRecommender`: guarda las candidatas en línea (`lastPool`) y arma por delante `UPCOMING_ROUNDS` = 3 tandas de
  Selecciones rápidas sin canciones repetidas entre ellas ni con lo visto en las últimas 3 vueltas (`recentlyShown`).
  `refreshNow` muestra la primera al instante (`showNextRound`) y en segundo plano arma otra (`refillUpcoming`); si las
  candidatas no alcanzan, pide más a internet con otras semillas (`remotePool(rotateSeeds = true)`, hasta 2 veces) y
  las suma (`RemotePool.plus`). Sin tandas listas (recién abierta, sin red) hace la actualización completa de antes.
  Olvidar datos o elegir gustos nuevos las descarta.
- `TasteModel.seedTracks(count, random)`: la mitad son las favoritas de siempre y la otra mitad se sortea entre las 20
  siguientes.
- `HomeRecommendations.upcoming`: Inicio precarga la primera canción en línea de la próxima tanda y sus portadas
  (`PreloadArtwork`, core/ui, a la caché de Coil): al deslizar ya están.
- Prueba nueva en `DefaultRecommenderTest` (sale la tanda ya armada y sin repetir).

### 2.0.37 (experimental): Acceso rápido sin páginas vacías ni portadas en blanco (28/11)

Reporte del dueño con la estable 2.0.36 ("hay algunas listas que no se muestra nada", "a veces no salen carátulas").
Probado en el Vivo: de 9 artistas, Kungs, Two Feet y Swingrowers abrieron en blanco al primer toque (al volver a entrar
sí cargaron) y Axwell /\ Ingrosso solo tenía 1 canción.
- `OnlineArtistViewModel.ownSongs`: la búsqueda vacía o con error se reintenta (3 intentos, 1.5 s y 3 s); si aun así
  no hay canciones ni álbumes, la pantalla dice "No se pudo cargar" con "Reintentar" en vez de quedar en blanco.
- `isBy` también acepta el nombre con otros signos si trae todas sus palabras ("Axwell Λ Ingrosso").
- Portadas: el artista guarda hasta 4 portadas de sus canciones (`QuickAccessRanking.ARTIST_ARTWORK`) y `Artwork`
  acepta `fallbacks`: si la primera no carga se prueba la siguiente en vez de dejar el ícono. No es collage.
- Pruebas: `OnlineArtistViewModelTest` (3, nuevo).

### 2.0.36 (experimental): no recomendar música hecha con IA (28/11)

**Publicada como estable el 28/11** (`v2.0.36` en sonora-releases; APK en `v2.0.36-instalar`, sha256 `218e480b…52a2`,
firma y motor con la huella `20546b8c…`). Notas en `D:\App-Sonara\notas-2.0.36.md` (de la 2.0.27 a la 2.0.36; la Xbox
no se menciona hasta que el dueño la confirme). La publicó el dueño desde su PowerShell con la credencial de git
(`git credential fill` → `GH_TOKEN_PUBLISH`): a Claude se le bloquea leer esa credencial.

Pedido del dueño: "que NO RECOMIENDE MUSICA HECHA CON IA". `Recommendable.madeWithAi` (en `SongIdentity.kt`) descarta lo
que se anuncia como IA en el título o el canal: "AI Cover", "AI Version", "hecha/creada con IA", "inteligencia
artificial", "(AI)", "[AI]", "Suno", "Udio". Como va dentro de `soundsLikeMusic`, aplica a Selecciones rápidas, mixes,
radios, descubrimientos y al perfil de gusto. "AI" sola no basta (la cantante AI, Ai Otsuka, "feat. AI"). Lo que no lo
dice no se puede detectar: para eso está "No recomendar a <artista>".

### 2.0.35 (experimental): primera prueba por ADB de la 2.0.34 y sus arreglos (28/11)

Probado en el Vivo por USB (volumen en 0): Acceso rápido abre la página del artista sin reproducir (sus canciones y
alguna de otro, p. ej. Fall Out Boy en Panic! At The Disco); deslizar en Inicio tarda ~2.6 s y cambia las 4 Selecciones
y el orden del Acceso rápido; arrastrar despacio hacia arriba deja la canción justo debajo de Reproducir/Aleatorio,
también al soltarla (video cuadro por cuadro).

- **Tirón rápido hacia arriba:** la canción no subía de primera, volvía a su lugar (el dedo brinca sobre las demás filas
  y la biblioteca solo cambia el orden al pasar sobre otra fila). Ahora `StayBelowWhileDragging` avisa (`onLimit`) si
  quedó topada en el límite y, al soltarla con la portada a la vista, va de primera (listas y Me gusta).
- **Acceso rápido con solo 2 artistas:** cada forma de escribir al artista contaba aparte ("OllyMursVEVO", "Olly Murs",
  "Olly Murs feat. Flo Rida") y casi ninguno juntaba 2 canciones. `ArtistNames` (en `QuickAccess.kt`) los junta sin
  mayúsculas, acentos, espacios, sufijo del canal ni invitados; también cuenta una sola canción elegida y oída 3 veces.
  Lo quitado o bloqueado se compara igual.
- **Radio desde la búsqueda con canciones sin relación:** la de "The Less I Know The Better" traía, entre Gorillaz y
  Foster The People, electrónica de tu historial y música de meditación (Heart Chakra Association). Entraban por
  parecerse "por el sonido" (vector de audio) a la semilla ya analizada. Con la radio en línea, lo del historial ahora
  solo entra si comparte artista o género (`MixBuilder.similarToSeed`); sin red, el sonido sigue mandando.

### 2.0.34 (experimental): mejoras del recomendador elegidas por el dueño (27/11)

1. **Lo elegido pesa más que el autoplay** (`Signals.autoplayed`): una canción que vino de una recomendación y empezó
   en cuanto terminó la anterior (≤ 15 s, sin tocar nada) vale 30 % al escucharse entera; saltarla cuenta completo. Una
   recomendación que se toca en Inicio o en la búsqueda corta la anterior: cuenta completa.
2. **Selecciones rápidas desde la radio de YouTube Music de tus favoritas:** `seedTracks` 3 → 6 (2 con datos
   móviles). Si esas radios juntan 40 canciones o más, ya no se rellena con "populares del género" (Jamendo/Audius y
   búsquedas por género), que traían canciones desconocidas sin relación.
3. **"No recomendar a <artista>"** en el menú ⋮ de cualquier canción (`Recommender.blockArtist`, `BlockedArtists`):
   sale de Inicio, mixes, radio y de lo que sigue solo (filtro en `musicOnly`, por cualquiera de los artistas de la
   canción). Se guarda con lo quitado de Acceso rápido (`hidden:artist:`, `RoomBlockedArtists`): quitar un artista
   del Acceso rápido también lo bloquea, y al revés.
4. **Mezcla conocido/nuevo** (`MixBuilder.knownAndNew`): de lo nuevo en Selecciones rápidas, 2/3 de artistas que ya
   escuchas y 1/3 parecidos o nuevos (se completa con unos si faltan los otros); con la exploración queda ~60/30/10.
5. **No repetir lo de hace 3 días** (`MixBuilder.heardLately`): no vuelve a Selecciones rápidas salvo "Me gusta".

Pruebas nuevas: `RecommenderPartsTest` (autoplay) y `DefaultRecommenderTest` (artista bloqueado).

### 2.0.33 (experimental): Acceso rápido solo con artistas y la fila que ya no sube al soltarla (26/11)

Reporte del dueño con la 2.0.32:
- **Acceso rápido:** unas portadas abrían su lista, otras no hacían nada o sonaban directo, y salían sus listas de
  YouTube. Ahora solo muestra **artistas de su gusto** (`RoomQuickAccessRepository` filtra `ArtistTarget`); tocar uno
  abre su página (sus canciones y, cada 4, una de un artista parecido). Sus "Me gusta" también cuentan para el
  artista (media escucha de hace una semana cada uno), para que haya suficientes.
- **Reordenar:** la fila seguía viéndose saltar a la portada. Causa: al **soltarla**, la biblioteca la anima desde donde
  estaba el dedo hasta su lugar, y el límite solo se aplicaba mientras se arrastraba. `StayBelowWhileDragging` ahora
  también limita durante esos 0.6 s: nunca se dibuja arriba de los botones Reproducir/Aleatorio.
- Propuestas para el recomendador entregadas al dueño (contar lo elegido y no el autoplay, Selecciones rápidas desde
  la radio de YouTube Music de sus favoritas, "No recomendar a este artista", mezcla conocido/nuevo, no repetir lo de
  hace 3 días); espera su elección.

### 2.0.32 (experimental): Inicio que sí cambia, Acceso rápido de tu gusto y arrastrar sin saltos (26/11)

Lo que reportó el dueño con la 2.0.31:
- **Deslizar para actualizar tardaba y no cambiaba nada.** Selecciones rápidas cambian "poco a poco" (`GradualMix`
  conserva lo no escuchado) y la ruedita esperaba a todos los catálogos. Ahora `Recommender.refreshNow` (lo pide
  Inicio) no usa el cambio gradual: lo que no se había mostrado va primero. La ruedita espera como mucho 3 s
  (`HomeViewModel.SPINNER_MAX_MS`); si el recomendador termina después, lo nuevo entra solo (otra vuelta).
- **Acceso rápido con cosas que no son de su gusto ("Grupo Fórmula").** Las escuchas pesan según cómo se escucharon
  (`PlayContext.weight`): saltada antes de la mitad no cuenta y lo que puso un mix o el autoplay pesa 0.25. Nuevo
  "Quitar de Acceso rápido" (mantener presionado): se guarda en `quick_access_pins` con el prefijo `hidden:` (sin
  migrar la base) y también quita su "Mix de <artista>".
- **Tocar un artista ya no reproduce directo:** abre su página en línea con sus canciones y, cada 4, una de un artista
  parecido (Last.fm/ListenBrainz, 2 de cada uno de 4). `OnlineArtistViewModel` con `mix=1`; la página desde la
  búsqueda sigue igual. Se quitó "Ver artista" del menú.
- **Al arrastrar una canción hacia arriba se iba de golpe a la portada y volvía a su lugar.** La lista se vuelve a
  leer de la base cada vez que cambia una canción (al sonar música se actualizan sus datos), y eso reemplazaba el
  orden a medio arrastre. Ahora no se reemplaza mientras se arrastra, en listas, Me gusta/álbum/artista y la cola.
  Causa probable (no se reprodujo en el teléfono: no estaba conectado).

### 2.0.31 (experimental): Acceso rápido con mix de artista y letras traducidas (26/11)

- **Acceso rápido:** tocar un artista ya no abre su pantalla: suena su **mix** (sus canciones que tienes o escuchaste,
  intercaladas con la radio de su canción más escuchada; sigue solo). "Ver artista" quedó en el menú (mantener
  presionado). `QuickAccessViewModel.artistMix`.
- **Deslizar para actualizar Inicio también renueva el Acceso rápido** (`QuickAccessRepository.reshuffle`): lo fijado y
  tus 3 más escuchados se quedan; el resto se sortea según cuánto lo escuchas (solo entra lo que ya escuchas) y los
  mixes cambian de orden y portada. Prueba nueva en `QuickAccessRankingTest`.
- **Traducir la letra** (botón junto a "Cerrar"): la traducción va debajo de cada línea, más tenue, y se traduce sola
  al cambiar de canción mientras esté encendida. Usa el traductor web de Google (`OnlineLyricsTranslator`, sin clave):
  la letra se manda a Google solo al tocar "Traducir". Se probó también ML Kit en el teléfono, pero sumaba ~35 MB al
  APK (17 → 52 MB), traduce peor y manda estadísticas de uso a Google; el dueño eligió solo "por internet". Si el
  traductor junta o parte renglones, no se muestra nada desfasado. Pruebas: `OnlineLyricsTranslatorTest` (3).
- `EncryptedSettingsTest` (2 pruebas de core:data) falla en esta PC con IOException de DataStore al escribir en
  Windows; no se tocó ese código. Se deja fuera de la revisión.

### 2.0.30 (experimental): mix desde la búsqueda, radios parecidas y la Xbox que no arrancaba (26/11)

Pedido por el dueño (lista del 25/11):
- **La siguiente "no tenía nada que ver"** (desde la búsqueda y desde Inicio): la radio de una canción nueva (sin
  analizar) ordenaba con `Ordering.smoothTransitions`, que pone primero todo lo ya analizado; eso era tu historial en
  línea, sin parecido con la semilla. Ahora, sin análisis de la semilla, manda el parecido (`MixBuilder.radio`); lo de
  tu historial solo entra si es del mismo artista o género. Con la radio de YouTube Music completa (10 o más), ella
  arma el mix: se suman las del mismo artista con menos peso y ya no se rellena con "artistas similares" ni género
  (`DefaultRecommender.remoteForSeed`). La búsqueda por artista ya no devuelve canciones de otros cuando no encuentra
  las suyas. Prueba nueva en `DefaultRecommenderTest`.
- **Búsqueda como una normal:** primero las canciones en línea (8 en "Todo"), luego "En tu biblioteca" (las tuyas que
  no salieron arriba), álbumes, artistas y listas.
- **Tocar una canción en la búsqueda arma su mix** (`TrackActions.playRemoteAsRadio` / `playAsRadio`): suena ya y
  detrás llegan las parecidas, no el resto de los resultados. El mix se alarga solo (`InfiniteMix`).
- **Xbox:** sí conecta y abre Media Player, pero se quedaba en 0:00 con la duración puesta. Play se mandaba antes de
  que la Xbox abriera la canción; ahora se espera y se insiste (`CastPlayer.startWhenLoaded`), y el DIDL lleva la
  duración. Notas completas en `docs/adr/0033-transmitir-red-local-no-confiable.md`.

### 2.0.29 (experimental): elegir qué listas importar y reordenar sin tapar la portada (25/11)

Pedido por el dueño con la 2.0.27 instalada (importó "Watch later videos", 171 canciones, sin poder elegir).
- **Importar con elección:** leer el archivo ya no crea nada; pasa a `ExportImportState.Choosing` y `ImportChoiceSheet`
  muestra cada lista con casilla (sugeridas marcadas; "Ver más tarde" desmarcada), Todas/Ninguna, su contenido al tocar
  la flecha (`ServiceExportImporter.preview`, hasta 200, con caché para no volver a preguntar al importar) y "Me gusta"
  aparte. `confirm` importa solo lo marcado.
- **Reordenar:** al arrastrar una canción en una lista o en Me gusta/álbum/artista se podía subir encima de la portada.
  `StayBelowWhileDragging` (core/ui) mide en cada cuadro dónde dibujó la biblioteca la fila y, si pasa el final de la
  fila "header", la dibuja justo ahí (la biblioteca 3.1.0 no admite límites).
- **"Aleatorio"** ya no se parte en dos líneas: Reproducir y Aleatorio se reparten el ancho, en una línea.
- **Barra rápida más fácil de tocar:** zona de 48×72 dp, 8 dp de grosor (12 al arrastrar) y 2.5 s visible.
- **Borrar listas sin entrar:** en Biblioteca → Listas, mantener presionada una lista empieza a elegir (fila o tarjeta
  resaltada con palomita; "Me gusta" no se elige); la barra de arriba trae "Elegir todas" y borrar, con confirmación
  y "Deshacer" (`PlaylistRepository.restore`). `CollectionRow` y `MediaCard` aceptan `onLongClick` y `selected`.
- **Portadas en HD:** `ArtworkUrls` (core/domain) al mostrarlas: miniaturas de video de YouTube → maxresdefault, hq720,
  sddefault y la original (las HD no tienen franjas negras; `Artwork` prueba la siguiente si una no existe), YouTube Music
  y canales `=w…-h…`/`=s…` → 1200 px, Audius 480 → 1000 px. La notificación, la pantalla de bloqueo y el widget usan
  `best` (hq720). Sirve también para lo ya guardado. Pruebas: `ArtworkUrlsTest` (5).
- **Acceso rápido sin pantallas vacías:** los artistas salían con nombre pero al entrar no había canciones (solo se
  contaban las guardadas). `TrackQueries.ARTIST` acepta ahora las de la biblioteca **o** las ya escuchadas
  (`HEARD`, de `play_events`).
- **Acceso rápido sin deslizar de lado:** se quitó el carrusel por páginas; es una cuadrícula fija de hasta 3×3 que
  solo muestra filas completas (con menos de 3, todas), así no quedan huecos (`visibleCells`, `QuickAccessCellsTest`).
- **Deslizar hacia abajo en Inicio** recalcula las recomendaciones (`HomeViewModel.refresh` → `Recommender.refresh`);
  en esa vuelta sí se acepta el orden nuevo de Selecciones rápidas (normalmente cambian poco a poco). Indicador debajo
  de la barra de arriba (`PullToRefreshBox`).
- **Canciones que no sonaban con la red lenta** (video de otro teléfono): cada plan tenía 3 s para resolver; con la red
  lenta se agotaban, 3 seguidos abrían el interruptor **15 min** y en ese rato ninguna canción en línea sonaba. Ahora un
  plan que se pasó de tiempo tiene el margen largo (10 s) en el siguiente intento (`StreamChain.slow`), y los fallos de
  la red (tiempo agotado, sin conexión, socket) abren el interruptor solo 30 s (`ResilienceConfig.networkCooldown`,
  `ProviderHealth.recordFailure(network = true)`); los errores del proveedor siguen con 15 min. Pruebas: 2 nuevas en
  `StreamChainTest`.
- **El guardado automático de la carpeta de datos** ya no puede cerrar la app si la base no se puede leer: el error se
  anota (`vigilar-datos`) y queda el guardado periódico (`SonoraDataFolder.startAutoSave`).

### 2.0.24 (experimental): el reporte por correo sí abre la app de correo (rama `arranque-rapido`)

Probado en el Vivo (Android 17) con la estable 2.0.22 y `adb shell am crash dev.angel.sonora`: al reabrir sale "Surco
se cerró sin querer"; "Avisar a soporte" abre el reporte en el paso 4 con "Va adjunto lo que registró la app al
cerrarse". Pero **Enviar reporte** abría el selector con "Ninguna aplicación puede realizar esta acción", aunque el
teléfono tiene Gmail, Outlook, Proton y otras (todas aceptan `SEND_MULTIPLE`).

- Causa: el correo usaba `selector = mailto:` para limitar el selector a apps de correo; el selector de Android 17 lo
  ignora y no encuentra nada. Afectaba a **todo** reporte, no solo a los de cierre.
- Ahora `ReportSender.mailApps` busca las apps que abren `mailto:` y, de esas, las que reciben el correo con adjuntos
  (una app de pagos que abre `mailto:` queda fuera); `mailChooser` abre directo si hay una sola, o el selector con
  solo esas (`EXTRA_INITIAL_INTENTS`). Sin ninguna, sigue el "compartir" con la dirección en el texto.
- Pruebas: `ReportSenderTest` (3, Robolectric).
- **Comprobado en el Vivo con la 2.0.24-exp:** cierre con `am crash` → aviso → "Avisar a soporte" → paso 4 → Enviar
  reporte: el selector ofrece Gmail, Proton Mail y Email con "2 elementos"; en Gmail, Para
  `thomasbaker93846@gmail.com`, asunto "Surco 2.0.24-exp · Se cerró o se trabó · Inicio · SR-…" y los adjuntos
  `diagnostico-SR-….json` y `cierre-SR-….txt`. El borrador se descartó sin enviar.
- La estable 2.0.22 publicada tiene este fallo. **Corregido en la estable 2.0.24**, publicada el 15 de noviembre con
  el mismo código (incluye el orden de pestañas de la 2.0.23); notas cortas, porque la 2.0.22 ya junta las de antes.

### 2.0.20 (experimental): se precarga la columna que de verdad se ve (rama `arranque-rapido`)

Medido en el Vivo con la 2.0.19: de las 4 de "Selecciones rápidas", otra vez la 1.ª y la 2.ª en 125–175 ms (todo
precargado) y la 3.ª y la 4.ª en ~1150 ms (audio desde la red y ~470 ms de "dirección lista"), con canciones distintas
a las de la 2.0.18. **Causa real:** con internet, "Selecciones rápidas" es el mix "Para ti" (`HomeScreen`, `forYou`),
del que solo se precargaban 2; la 2.0.18 precargaba `quickPicks`, que solo se muestra sin internet. Y la "dirección
lista" lenta no era la base ni las descargas (las hipótesis de la 2.0.18 y la 2.0.19, que se quedan porque no estorban):
al tocar, `StreamRecovery` pedía también la dirección de la canción actual y el reproductor esperaba esa petición.

- `HomeViewModel.prefetchFirst`: primero las 4 primeras de "Para ti" (la columna que se ve) y luego 2 por sección.
- `StreamRecovery.prefetchFromCurrent`: desde la siguiente; la actual la pide el reproductor. Diagnóstico ya no la marca
  "lista" cuando se estaba pidiendo.
- **Falta medir en el Vivo.**

### 2.0.19 (experimental): el camino rápido solo mira descargas terminadas (rama `arranque-rapido`)

Medido en el Vivo con la 2.0.18 y Wi-Fi (Diagnóstico): búsqueda arreglada ("Yellow" de Coldplay, 1.º de YouTube,
**98 ms**, todo precargado); de las 4 de "Selecciones rápidas", 2 sonaron en 111 y 183 ms y 2 tardaron ~300 ms solo en la
dirección "lista" (camino lento). Esas dos no estaban descargadas, pero seguramente tenían una descarga en cola o fallida
("Sin conexión" baja las más escuchadas), y la 2.0.18 mandaba al camino lento cualquier canción con descarga en cualquier
estado. Ahora solo cuentan las terminadas, que son las únicas con archivo (`RoomDownloadStore.file` ya solo da esas).
Prueba nueva en `StreamChainTest`. Pendiente sin explicar: una de las 4 ("Who can Say") tampoco tenía el audio
precargado; mirar en la próxima medición si se repite.

### 2.0.18 (experimental): la precarga cubre lo que se toca (rama `arranque-rapido`)

Medido en el Vivo con la 2.0.17 y Wi-Fi, leyendo Diagnóstico: con dirección y audio precargados una canción en línea
sonó en **49–101 ms** (un archivo local: 108 ms); sin el audio precargado, 630–980 ms. Tres huecos y su arreglo:

- **Inicio** (`HomeViewModel.prefetchFirst`): "Selecciones rápidas", la sección de arriba, no se precargaba. Ahora van
  primero sus 4 filas visibles y luego 2 por sección, hasta 10 (con Wi-Fi, ~2,5 MB una vez por canción).
- **Búsqueda** (`SearchViewModel`): solo se precargaba la primera fuente que contestaba (casi siempre Audius) aunque
  arriba quedara YouTube. Ahora también la que pasa arriba después, como mucho 2 fuentes por texto.
- **Dirección "lista" que tardaba 200–350 ms al cambiar de canción** (`StreamChain.resolve`): antes de usar la dirección
  guardada se consultaba la base cifrada (la canción y su descarga) y se esperaba el bloqueo, justo cuando se escriben el
  historial y las recomendaciones. Ahora, si la dirección está fresca y la canción no tiene descarga, se usa sin pasar por
  la base. La lista de descargas se vigila en memoria desde la primera canción pedida (no al crear la cadena: en las
  pruebas de `:app` eso abría la base sin SQLCipher y rompía `CrashReportsTest`). Con descarga, el camino de siempre.
- Pruebas nuevas: 3 en `StreamChainTest`, 1 en `SearchViewModelTest`, 1 en `HomeViewModelTest`. 613 pruebas, los 7
  fallos de siempre en Windows. **Falta medir en el Vivo.**

### 2.0.17 (experimental): búsqueda "artista + canción", tiempos a la vista y audio precargado (rama `arranque-rapido`)

Medido antes en el Vivo con la 2.0.16 (por fuera, con la sesión multimedia; margen ~100 ms): archivo local 108 ms;
canciones en línea 700–1100 ms, la primera de la sesión incluida (755 ms); una de Inicio tardó más de 4 s sin saber
por qué. Con la dirección ya resuelta casi no cambiaba: lo que quedaba era conectarse a YouTube y bajar el comienzo.

- **Búsqueda** (`SearchRelevance`): nuevo nivel `ARTIST_AND_TITLE` (90). Lo escrito se parte en dos y un trozo es el
  nombre completo de uno de los artistas (las colaboraciones se separan por `,` `&` `/` `+` `feat` `ft` `x` `with`) y el
  otro está en el título (la última palabra puede estar a medio escribir). "daft punk get lucky" ya pone primero "Get
  Lucky" de Daft Punk y no la parodia "Daft Punk - Get Lucky" de otro canal. `parody` y `parodia` bajan como `cover`.
  Vale para la búsqueda en línea y la de la biblioteca (usan lo mismo).
- **Ajustes → Diagnóstico → "Cuánto tardan en sonar"**: las últimas 10 canciones en línea con el tiempo hasta sonar, el
  plan, si la dirección ya estaba lista, si el comienzo del audio salió del teléfono y si fue la primera del plan. Se
  relee cada 2 s. El informe de "Reportar un problema" suma `audioEnCache`.
- **Comienzo del audio precargado** (`AudioPreloader` en `core/domain`, `CacheAudioPreloader` en `engine/playback`):
  Inicio, Búsqueda y la siguiente de la cola resuelven la dirección (como antes) y, **solo con Wi-Fi**, guardan los
  primeros 256 KB del audio en la caché del reproductor con la misma clave y la misma petición (POST de YouTube) que
  usa él (`StreamingMediaSource.preloadStart`, con `CacheWriter` de Media3). Al tocar la canción esos bytes salen del
  teléfono. Con datos móviles solo la dirección. Un fallo no hace nada: se pide al tocarla.
- Versión 2.0.17 (217). **Falta medir en el Vivo** con Diagnóstico abierto: comparar "audio precargado" contra "audio
  desde la red".

### 2.0.16 (experimental): arranque más rápido y medido (rama `arranque-rapido`)

#### Revisión en la PC (12 de noviembre de 2026): manda sobre el informe de abajo

El informe que sigue lo escribió la sesión en la nube, que no pudo compilar Android. En la laptop se compiló y se corrió
todo, y se cambió una decisión:

- **Preparar ya no marca el plan como "ya respondió".** La primera canción conserva el margen de arranque en frío
  (10 s). Motivo: lo preparado es solo la descarga del reproductor; con el límite de 3 s un teléfono lento caería a los
  planes B y C, cuyas direcciones YouTube rechaza (403). `SourceProvider.prepare()` ya no devuelve nada. Por lo mismo,
  en `"arranques"` la primera canción de la sesión **sigue saliendo con `enFrio` en `true`**: lo que hay que comparar es
  su `resolverMs` con y sin la preparación.
- **Medido contra YouTube real** con la herramienta nueva `LiveWarmupTest` (`engine/youtube`, como las otras "Live";
  `-Psonora.liveWarmup=<id1,id2>[,sin][,n]`), en la laptop: sin preparar, la primera canción tardó 854 ms y la segunda
  263; preparando (829 ms en segundo plano), 410 y 200. Ensayar el descifrado del parámetro "n" con una dirección de
  muestra falla dentro de NewPipe y tarda 2,1 s: no se hace. En el teléfono los tiempos serán otros; para eso está la
  medición.
- **Verificado en la laptop:** ktlint sin correcciones; Detekt solo marca las 2 líneas de `RustTasks.kt` (parche local);
  604 pruebas, con los 7 fallos de siempre en Windows (2 de `EncryptedSettingsTest`, 5 de `NativeEngineTest`). El fallo
  intermitente de `StreamChainTest` que vio la nube no salió.
- Versión subida a 2.0.16 (216). **Falta probarla en el teléfono** (pasos 3 a 5 de "Falta", abajo).

#### Informe de la sesión en la nube


Sale de `experimental/ui` (`9e8bbee`). **Falta compilarla, firmarla y probarla en el teléfono**; no se tocaron
`versionCode` ni `versionName`, ni se hizo PR. Objetivo: que una canción en línea (YouTube vía NewPipe) suene casi al
instante, y poder medirlo. Tres cambios, un commit cada uno (más dos de ajustes, ver abajo).

#### 1. Medición del arranque (`a952af0`, `20ccafe`)

- Por cada canción en línea que suena se anota: fuente, plan que dio la dirección, ms en resolverla, si salió de la
  caché de direcciones/precarga, si fue el arranque en frío del plan y ms desde que se pidió hasta que sonó. Sin título,
  artista ni URL. Solo en memoria, las últimas 20, nada a disco.
- `StartupLog` (+ `StartupEntry`, `StartupResolution`) en `core/domain/.../streaming/StartupLog.kt`. Implementación
  `MemoryStartupLog` (`engine/streaming/.../chain/`), enlazada en `StreamingBindings`. Doble `FakeStartupLog` en `core/testing`.
- `StreamChain.resolve` anota la resolución (caché o plan; "en frío" = el plan que respondió aún no estaba en `warm`).
  Las descargas (Plan 0) no se anotan. `StartupMeter` (`engine/playback/.../streaming/`, oyente del reproductor) cuenta
  desde que la canción pasa a ser la actual hasta el primer `isPlaying`; `StartupTimer` es la parte pura y probada.
  `StreamRecovery.remoteKey()` pasó a función interna compartida.
- Decisiones: no cuentan las canciones que entran solas al terminar la anterior (ya venían cargadas, medirían ~0) ni las
  que quedan listas en pausa (sería el tiempo de la persona); `playing` sin `resolved` previo se descarta. Anotar es un
  `synchronized` de microsegundos en memoria: no bloquea el hilo principal ni la carga.
- `ReportViewModel.diagnostics` agrega `"arranques": [{fuente, plan, resolverMs, deCache, enFrio, sonarMs}]` (la más
  reciente primero). Es lo que hay que mirar en el correo de "Reportar un problema" para comparar antes y después.
- El segundo commit (`20ccafe`) solo cambió seis parámetros por un objeto (límite de Detekt).

#### 2. Preparar el motor de YouTube al abrir la app (`288ffa7`, `7bcc0da`)

- `SourceProvider.prepare(): Boolean` (por defecto `false`, no hace nada) y `StreamResolver.prepare()` (por defecto
  nada). `StreamChain.prepare()` prepara una sola vez por plan cada plan activo (ajustes y política firmada), solo con
  red, con tope de 30 s, **sin pasar por `attempt`**: un fallo no suma ni resta en `ProviderHealth` ni abre el circuito.
  Si el plan devuelve `true`, queda en `warm` y usa `resolveTimeout` (3 s) en vez de `coldStartTimeout` (10 s).
- `StreamWarmup` (`engine/streaming/.../chain/`) se inicia desde `SonoraApp.onCreate`: espera a `NetworkStatus.canStream`
  y llama a `prepare()`; corre en el ámbito de streaming (IO), nunca en el principal.
- **Cómo se prepara NewPipe (decisión mía):** `YoutubeJavaScriptPlayerManager.getSignatureTimestamp("")`, llamada pública
  de v0.27.0. Leí el código de v0.27.0: con el id vacío (que su documentación admite) saca el reproductor del recurso
  `iframe_api` de YouTube, baja `base.js` y lo deja en la caché estática de NewPipe junto con la marca de firma; no pide
  ninguna canción. La otra opción era resolver una canción cualquiera (más datos y una petición a un video de más).
  **Límite:** no deja lista la función que descifra el parámetro "n" (`getUrlWithThrottlingParameterDeobfuscated` la saca
  del mismo `base.js` ya descargado la primera vez que se usa, y necesita una URL real). Esa parte, más el compilado de
  Rhino, sigue en la primera canción; por eso hay que medir cuánto se ganó de verdad (`enFrio` y `resolverMs`).
- Si YouTube cambió el `iframe_api`, NewPipe prueba el camino del video embebido con el id vacío y falla: se ignora.
- No hay aún una prueba contra YouTube real: **no se pudo** (sin SDK ni la dependencia de NewPipe, ver abajo).

#### 3. Precargar antes y más en la búsqueda (`f6ded93`)

- `SearchViewModel`: la precarga sale con el primer parcial de `searchProgressive` que traiga canciones (no al final),
  una vez por texto, con **3** canciones (antes 2) de la primera fuente con resultados. Vive dentro del `transformLatest`
  de la búsqueda: escribir otra cosa la cancela junto con la búsqueda (antes era `viewModelScope.launch` y seguía).
  "Reintentar" cuenta como búsqueda nueva. `StreamChain.prefetch` ya omitía las direcciones frescas.
- `SearchViewModelTest` **ya existía** (8 pruebas); no lo creé de nuevo: le añadí 4 (primer parcial sin esperar a la
  lenta, parcial vacío no gasta la precarga, cancelar al escribir otra cosa, sin resultados no precarga).
  `FakeStreamResolver` ahora anota `prefetched` y acepta `onPrefetch` para simular una resolución lenta.

#### Qué se verificó y qué no

**No se pudo con Gradle.** `./gradlew :core:domain:compileKotlin` falla en este entorno al configurar:

```
Unable to download toolchain matching the requirements ({languageVersion=25, ...}) from
'https://api.foojay.io/disco/v3.0/ids/.../redirect', due to: Could not HEAD '...'. Received status code 403 from server: Forbidden
```

Además `dl.google.com` (SDK de Android, NDK, repositorio de AGP/AndroidX) y `jitpack.io` (NewPipe) responden 403/sin
conexión. Por eso **no corrieron** `./gradlew ktlintFormat`, `ktlintCheck detekt testDebugUnitTest` ni `:app:lintDebug`,
ni se compiló nada de Android (módulos, Hilt/KSP, R8). Tampoco Rust, cargo-ndk ni el NDK.

Lo que sí se hizo, con herramientas fuera de Gradle del proyecto:

- **Pruebas en un proyecto JVM aparte** (Kotlin 2.4.21, coroutines 1.11.0, okhttp 5.5.1, tink 1.24.0, JUnit 4.13.2,
  turbine 1.2.1, con Gradle 9.6.0 y JDK 21) que compila los fuentes reales de `core/domain`, `core/testing`, el paquete
  `chain` de `engine/streaming` y `SearchViewModel`, con **sustitutos mínimos** de `androidx.paging.PagingData`,
  `ViewModel`/`SavedStateHandle`/`viewModelScope` y `@HiltViewModel` (Google Maven no responde). Resultado: 49 pruebas,
  0 fallos (`StartupTimerTest` 5, `MemoryStartupLogTest` 5, `StreamChainTest` 26, `StreamWarmupTest` 1,
  `SearchViewModelTest` 12). Las 22 nuevas son: 5+5+7 (3 de medición y 4 de preparar en `StreamChainTest`)+1+4.
  `StartupTimer` se probó copiado tal cual del archivo (el resto de `StartupMeter` depende de media3).
- Comprobé que las pruebas muestran el cambio: con el `SearchViewModel` original, 3 de las 4 nuevas fallan.
- **Una sola vez** (en más de 15 corridas completas) falló `StreamChainTest › after its audio is rejected while playing...`
  con `expected:<NEWPIPE> but was:<YTDLP>` en su última afirmación; no se repitió (ni en 6 corridas del código original
  de `9e8bbee` ni en las de después en el mío). Parece una carrera preexistente de ese test con `backgroundScope`, no se investigó.
  Si sale en la PC, avisar.
- **ktlint 1.8.0** (CLI con el `.editorconfig`) sobre los 19 `.kt` cambiados: sin errores tras `--format` (corrigió el
  orden de un import). **Detekt 2.0.0-alpha.6** (CLI, `config/detekt/detekt.yml` sobre la config por defecto, sin
  resolución de tipos) sobre los `src/main` cambiados: sin hallazgos tras sacar los oyentes de `PlaybackService.onCreate`
  a una función (pasaba de 60 líneas). No son idénticos a las tareas de Gradle (p. ej. ktlint-gradle puede tener otras
  reglas); correr las de verdad en la PC.
- Sin compilar (Android): `StartupMeter`, `StreamRecovery`, `PlaybackService`, `NewPipeProvider`, `ReportViewModel`,
  `SonoraApp`, el enlace de Hilt y todo lo de `app`. Los revisé a mano contra la API de media3 y el código de NewPipe
  v0.27.0 (leído en GitHub). Los 596 de Kotlin del CI no se contaron.

#### Falta (en la PC y en el teléfono)

1. `git fetch origin`, `git switch arranque-rapido`; `./gradlew ktlintFormat`, `ktlintCheck detekt testDebugUnitTest
   --continue`, `:app:lintDebug` (con Rust y NDK 30.0.16248370 instalados). Cualquier error de compilación de los módulos
   Android sería de los archivos listados arriba como "sin compilar".
2. Compilar, **firmar** (`keystore.properties`) e instalar en el Vivo.
3. Medir: abrir la app, esperar unos segundos y tocar **la primera canción en línea** de la sesión; luego otras dos.
   Reportar un problema (o ver el JSON) y mirar `"arranques"`: la primera debería tener `enFrio` en `false` y un
   `resolverMs` bajo si la preparación sirvió. Para el "antes": en esta misma rama, comentar la línea
   `streamWarmup.start()` de `SonoraApp`, compilar y repetir; la 2.0.15 no tiene la medición.
4. Buscar algo, tocar el primer resultado enseguida: `deCache` debería salir `true`.
5. Confirmar que sin red (modo avión) al abrir no pasa nada, y que con "YouTube" apagado en Ajustes no se prepara.

Archivos cambiados: `app/.../SonoraApp.kt`; `core/domain/.../streaming/{Streaming,StartupLog}.kt`;
`core/testing/.../Fakes.kt`; `engine/playback/.../{PlaybackService.kt,streaming/StartupMeter.kt,streaming/StreamRecovery.kt}`;
`engine/streaming/.../chain/{StreamChain,MemoryStartupLog,StreamWarmup}.kt` y `di/StreamingModule.kt`;
`engine/youtube/.../NewPipeProvider.kt`; `feature/report/.../ReportViewModel.kt`;
`feature/search/.../SearchViewModel.kt`; pruebas en `engine/streaming` (`StreamChainTest`, `MemoryStartupLogTest`,
`StreamWarmupTest`), `engine/playback` (`StartupTimerTest`) y `feature/search` (`SearchViewModelTest`).

### 2.0.72–2.0.74 (experimental): letras, videos descargados y TIDAL

Detalle en `docs/adr/0037-letras-videos-descargados-y-tidal.md` y `docs/ingenieria-de-software.md`.

- **2.0.72:**
  - Tarjeta para compartir la letra.
  - Fuentes de letras ordenables (LRCLIB y LyricsPlus).
  - Pronunciación de letras en otro alfabeto.
  - "Videos descargados" en Sin conexión y en Videos.
  - ✕ y pausa en la ventana flotante.
- **2.0.73:**
  - La hoja de la tarjeta se abre completa y la tarjeta ya no sale negra.
  - El nombre correcto en Ajustes → Letras.
  - Tocar el título de una canción ya no abre al artista (fallo de la 2.0.47).
- **2.0.74:** Ajustes → "Tus suscripciones" → TIDAL. Usa el SDK oficial; el inicio de sesión es en el navegador.
- **2.0.75:** reglas de R8 para el SDK de TIDAL, que se cerraba al tocar una canción.
- **2.0.76: TIDAL retirado.**
  - En el teléfono solo dio la muestra de 30 s y se cerraba al adelantar (Media3 1.5 contra 1.11).
  - El dueño quiere escuchar sin pagar plataformas, así que no le sirve.
- **Probado en el emulador:**
  - la tarjeta;
  - el orden de las fuentes;
  - letra por palabra;
  - pronunciación (群青), sola y con traducción;
  - videos descargados: lista, ver y borrar;
  - la ✕ flotante;
  - en TIDAL: que el SDK arranca y se conecta.
- **Falta:**
  - probar todo en el teléfono;

### 2.0.117 (experimental): los 20 arreglos de la revisión del código y descargas automáticas (21–22/12)

- **Hecho:** pausa mientras carga (aro), siguiente tras un error, temporizador (al terminar la canción y volumen que
  vuelve), aleatorio recordado, ▶ de audífonos con la app cerrada, seguir la cola cuando ya terminó, orden manual sobre
  una automática en espera, cambiar de formato sin perder el archivo, progreso en memoria, videos por calidad, artista
  exacto, deshacer conserva el enlace, respaldo sobre una lista existente, letras sin tiempos que se vuelven a buscar,
  fundido sin mirar cada 200 ms, Exp ya no ofrece la estable, y transmisión (pausa, temporizador y video/música).
- **Revisión:** 1006 pruebas, solo fallan las 2 conocidas de `EncryptedSettingsTest`; ktlint, Detekt, Lint y APK bien.
- **Probado en el emulador:** todo lo de reproducción, temporizador (hora fija y fin de canción), fundido, aleatorio, ▶ con
  la app cerrada, cambio de formato con y sin corte de red, "Solo mientras se carga".
- **Sin probar:** transmitir (necesita la Xbox o la TV), dos calidades de un video a la vez, restaurar un respaldo y
  cancelar el temporizador a medio bajar el volumen.
- **Encontrado al probar, para la 2.0.118:** una descarga que YouTube rechaza (HTTP 403) no prueba otro plan; un cambio de
  formato fallido no avisa; en el menú ⋮ "Descargando…" cancela sin decirlo y no deja bajar ya lo que espera al cargador.

### 2.0.118 (experimental): Inicio nuevo, la portada que viaja y botones que responden (22/12)

- **Inicio** (como `Inicio-propuesta-2.0.118.png`, aprobada por el dueño): tarjeta "Sigue donde te quedaste" con el color de
  la portada y los surcos del logo (`ResumeCard`), "Acceso rápido" en mosaico, y descargar y ▶ de vidrio en "Selecciones
  rápidas". La tarjeta sale con una canción en pausa al abrir Inicio o volver a él; mientras se ve, no hay mini reproductor.
- **La portada viaja:** tarjeta ↔ mini ↔ reproductor grande siguiendo al dedo (`ArtworkFlight`) y de una lista, álbum,
  artista o género a su pantalla y de vuelta (`CoverTravel`). No se usa `SharedTransitionLayout`: mide dos veces todo lo que
  tiene dentro, también al desplazar listas. En Modo Eco nada viaja.
- **Al tocar:** el vidrio se hunde (antes crecía) y vibran reproducir, anterior, siguiente y me gusta (`withTouch`, la del sistema).
- **Descargas:** si YouTube rechaza (HTTP 403) prueba otro plan; un cambio de formato fallido avisa que se queda el archivo
  anterior; el menú ⋮ separa "Descargar ahora" y "Cancelar descarga".
- **Revisión:** 1019 pruebas, solo fallan las 2 conocidas de `EncryptedSettingsTest`; ktlint, Detekt, Lint y APK bien.
- **Probado en el emulador:** Inicio en oscuro, Rosa, Modo Eco y letra grande; todos los viajes, a cámara lenta.
- **Sin probar:** la vibración, los tirones medidos en el teléfono (antes y después) y las correcciones de descargas en la app
  (solo tienen pruebas automáticas).
- **Emulador:** si queda `offline` al abrir con el estado guardado, abrirlo con `-no-snapshot` (y silenciarlo: sube a 5).

### 2.0.119 (experimental): la tarjeta de Inicio, baja (22/12)

- **"Sigue donde te quedaste"** en una fila (portada, textos y ▶) y sin los surcos de fondo: el dueño preguntó qué era el
  cuadro grande y eligió hacerlo bajo. Mide 104 dp (antes unos 285); con letra grande crece.
- **Corregido (venía de la 2.0.118):** sin vidrio (Modo Eco) y en Rosa, el ▶ de la tarjeta y el del mosaico "Para ti" eran
  blancos sobre un botón casi blanco.
- **Revisión:** ktlint, Detekt, Lint, APK y las pruebas de `core:ui`, `feature:home` y `app`, bien.
- **Probado en el emulador:** oscuro, Rosa, Modo Eco, Rosa con Eco y letra grande; seguir, abrir y volver, y la portada que
  viaja al mini al reproducir y al deslizar. Sigue sin probarse en el teléfono, como la 2.0.118.

### 2.0.120 (experimental): portadas guardadas, optimizaciones y 9 arreglos de la prueba completa (22/12)

- **Portadas sin conexión:** cada descarga guarda la suya (`OfflineCoverStore`); se ven en las listas, el reproductor, la
  notificación y el widget en modo avión y con la caché vacía. A una descarga sin portada se le busca (`MissingCoverFinder`).
- **Arreglado tras probar todas las funciones:** portada del artista y ✕ visible en Tu año, "Escuchas", Inicio vuelve solo al
  regresar la red, "Reproducir" sin cortar, espacio antes del tamaño en Descargadas, hojas de un solo tono, texto de Buscar en
  una línea y fechas de los videos relacionados en español.
- **Dos APK** (`compilar_exp_telefono.ps1`): el del teléfono (solo arm64, 17 MB) y el del emulador.
- **Probado en el emulador:** todas las funciones y luego los arreglos. Sin probar: vibración, transmitir y tirones en el teléfono.

### 2.0.121 (experimental): "Sin conexión" con el wifi funcionando (22/12)

- **Fallo (amigo del dueño, en la estable):** Explorar, Inicio y Buscar decían "Sin conexión", pero Videos cargaba.
  `canStream` se apaga en dos casos: Android no valida la red (`NET_CAPABILITY_VALIDATED`) o está "Solo descargadas".
- **Red sin validar:** `InternetProbe` pide un 204 y, si llega, hay internet; `reachable` repite la prueba cada vez más
  espaciada (5 s a 5 min) mientras Android no la valide.
- **"Solo descargadas":** Explorar, Inicio, Buscar y el aviso al tocar una canción lo dicen, con "Escuchar en línea" para apagarlo.
- **También:** la búsqueda se repite sola al volver la red y la tarjeta de Inicio ya no dice "quedan 0:00".
- **Revisión:** ktlint, Detekt, Lint y 1046 pruebas (solo fallan las 2 de `EncryptedSettingsTest` de esta PC).
- **Probado en el emulador:** wifi sin validar, wifi sin internet y su vuelta, los avisos de "Solo descargadas", Rosa y Eco.
- **Reproducirlo en el emulador:** `captive_portal_mode 1` (viene en 0) y rechazar con iptables lo del uid 1073 (NetworkStack).

### Sin versión todavía (rama `mejoras-1-8`): el formato elegido se respeta y mejor "Opciones de calidad" (23/12)

- **Elegir Opus bajaba AAC:** la descarga usaba lo que diera el primer plan que contestara, y desde la 2.0.123 ese es
  YouTube directo, que solo da AAC. Ahora `StreamChain.resolveFormat` pregunta a cada plan hasta que uno tenga el formato
  elegido (`WantedFormat`, por códec). Si ninguno lo tiene, la descarga falla con "No se consiguió en Opus" y se queda
  el archivo que ya había. Las descargas sin formato elegido siguen igual.
- **Las descargas de NewPipe daban 403:** se pedían con GET, y sus direcciones van con POST, como en el reproductor
  (`playerRequest`, que ahora comparten la descarga y `StreamProbe`).
- **"Opciones de calidad" junta los formatos de todos los planes** de YouTube (antes, solo los del primero que contestara) y
  los muestra según llegan. yt-dlp solo se pregunta si faltó Opus.
- **Encuentra más canciones:** si con el nombre completo no sale, busca sin "(Official Video)" ni "feat."; reconoce a los
  mismos artistas en otro orden, y el título exacto va antes que los remixes.
- **"Buscar en FLAC":** un resultado que falla ya no descarta los demás.
- **Buscador FLAC externo (`FlacMusicFinderProvider`):** el dueño permitió tocarlo **por única vez** (23/12), solo en cómo
  busca; después vuelve a valer "no tocar el buscador FLAC externo". Ignora acentos, signos y apóstrofos; quita del nombre
  del archivo el número de pista, el álbum y la calidad; entiende "Título - Artista"; pone la canción normal antes que
  karaokes y remixes; y si ningún resultado tiene todas las palabras, busca sin acentos y en la segunda página.
- **Abrir y bajar del buscador FLAC externo** (segundo permiso del dueño, también por única vez, 23/12): al bajar se espera
  lo mismo que al buscar (30 s; se cortaba a los 20 y la canción que aparecía no se podía descargar) y, si falla una de las
  peticiones para abrirla, se intenta otra vez. Si la red se corta, sigue donde iba con otra dirección, hasta 3 veces
  (`FlacTransfer`). No se da por bueno un archivo a medias ni una página de error, se vigila el espacio libre mientras baja
  y los bits y kHz guardados son los del propio archivo. El paso del reto del sitio no se tocó.
- **Sin probar:** contra YouTube y el sitio FLAC reales, y en el teléfono.

### 2.0.122 y 2.0.123 (experimental): recorrido de lo nuevo y YouTube sin rechazos (22/12)

La 2.0.122 se compiló y probó, pero no se envió; todo sale junto en la 2.0.123.

- **Recorrido de lo nuevo** (para la 3.0.0): 5 páginas animadas que salen una sola vez al abrir la versión nueva
  (`WhatsNewTour`, `WhatsNewScenes`, `TourPage`; `EDITION` en `WhatsNewViewModel`). Se repite desde Ajustes → "Lo nuevo en Surco".
- **YouTube rechazaba canciones (403):** ahora exige un permiso ("poToken") al cliente que usa NewPipe y las cortaba a los
  pocos segundos; el cliente IOS ya no da audio. `InnerTubeProvider` usa IOS_PRODUCER (ID 92), que no lo necesita: AAC de ~129 kbps.
  Desde la PC, 23 de 24 canciones completas (la otra ya no existe). Orden: INNERTUBE, NEWPIPE, YTDLP.
- **Si aun así rechaza una:** `RejectedAddressWatcher` avisa con el primer 4xx, sin esperar a que se vacíe lo cargado, y
  `StreamChain.otherUpload` busca otra subida de la misma canción antes de ir a los demás catálogos.
- **"Reintentar"** en Sin conexión para las descargas que fallaron.
- **"Compartir imagen" (Tu año) no se leía** en oscuro: `PrimaryButton` elige la letra con más contraste sobre el vidrio teñido.
- **También:** portadas de Audius desde su nodo principal, la tarjeta de Inicio en una línea y las etiquetas de Tu año más chicas.
- **Revisión:** ktlint, Detekt y 1059 pruebas (solo fallan las 2 de `EncryptedSettingsTest` de esta PC).

### 2.0.124 (experimental): la vía nueva de YouTube, de verdad en el teléfono (22/12)

La 2.0.123 falló en el emulador y no se envió: las canciones nuevas no sonaban o se quedaban "cargando".

- **Causa:** `InnerTubeProvider` leía la respuesta en el hilo de quien llamaba; en la app era el principal y Android lanza
  `NetworkOnMainThreadException`. Fallaba siempre, desde antes: era el último plan y no se notaba. En la PC no se ve.
- **Arreglo:** `Call.read` (Http.kt) lee y cierra en un hilo de red; lo usan InnerTube, la comprobación de direcciones, las
  carátulas, los tamaños de calidad, AcoustID, la radio de YouTube Music y `InternetProbe`. Usar `read`, no `await().use`.
- **Sin ninguna fuente:** `NoSourceLeft` marca el error; no se reintenta la carga y tras una vuelta más pasa a la siguiente.
- **Formato elegido al descargar:** si "YouTube directo" no lo tiene (solo da AAC), se busca en los demás planes.
- **Para ver qué plan falla:** Reportar un problema → "Enviar reporte" deja `cache/shared/report/diagnostico-*.json` con el
  último error de cada plan (en el emulador, con `adb root`).

### 2.0.125 (experimental, sin publicar): FLAC probado contra el sitio real y letras que avanzan con la voz (22/12)

- **Unión con la otra sesión** (`3e045ed`): vale su `chooseFormat` (se quitó `lackingFormat`) y todo lo de red usa `Call.read`.
- **20 canciones en el emulador, 2.0.124 → 2.0.125:** la original en 9 → 13; otra versión (vivo, demo, remix) en 4 → 0; sin
  encontrar 7 → 7. Tardan de 10 a 21 s.
- **Las 7 que faltan no son del buscador:** Tití Me Preguntó, Hello, Despechá, La Incondicional, Halo y Ella Baila Sola no están
  en las 6 primeras hojas del sitio; De Música Ligera, solo en vivo y como "Soda Estereo". Mirar más hojas no sirve.
- **Video de otro canal** ("Shakira - Hips Don't Lie", de "7clouds Rock"): se busca con el artista del título
  (`TrackMatcher.namedInTitle`) y el nombre exacto. Solo con prueba automática.
- **Descarga:** *Ghosts I–IV* (Creative Commons), 24 bits/96 kHz, 28 MB en 15 s, archivo completo; con la red cortada a los 3 MB
  terminó sola al volver.
- **Redes con filtro:** el DNS de seguridad de algunos proveedores de internet desvía flacmusicfinder.top y "Buscar en FLAC" falla.
  En el emulador se probó con `-dns-server 1.1.1.1`.
- **Letras:** el resaltado avanza palabra por palabra (LyricsPlus). Visto en el emulador; el video quedó para después.
- **APK final en el emulador (23/12):** arranque de una canción en línea ~2 s; primer FLAC a los 7.6 s y el segundo a los 17.6 s;
  un FLAC de 42 MB bajando mientras se buscaba y bajaba otro: los dos completos y sin errores. En el teléfono, sin probar.
- **Primer FLAC sin esperar a los demás** (`findFlacProgressive`) y, si no hay, bajar la mejor calidad o "Avisarme si sale en FLAC"
  (`FlacWatch`, cada 3 días). En el emulador: el aviso se guarda, se quita y su enlace abre la canción. La notificación, sin ver.
- **80 canciones al azar (23/12), sorteadas de 2,131 antes de medir:** la original en 21 (26 %) y una en vivo. No se cambió la búsqueda.
- **Fuentes con licencia libre para esas 80:** Internet Archive 0. Wikimedia Commons y Bandcamp no contestaron a un programa, sin dato.
  Jamendo sin medir. No se agregan más sitios con música comercial sin permiso.
- **Permiso FLAC:** fue solo para esto; vuelve a valer "no tocar el buscador FLAC externo".

### 3.0.0 (estable, compilada; sin publicar hasta que el dueño lo pida): pruebas completas y cierre al encender (23/12)

- **2.0.125 en el Vivo del dueño:** arranque en frío 1.1 s, canciones en 0.45–0.85 s, letras sin tirones, las 15 descargas
  fallidas terminaron con "Reintentar", y todas las pantallas y Ajustes abren sin cierres.
- **Cierre al abrir la app recién encendido el teléfono** (`Volume external_primary not found`), también en la estable: Android
  aún no monta el almacenamiento. Además, una lectura vacía en ese momento podía borrar las canciones del teléfono con sus
  "Me gusta". `PhoneStorage.whenReady` espera hasta 30 s y, si no hay almacenamiento, no se borra nada.
- **Cómo repetirlo:** `adb shell sm unmount "emulated;0"`, abrir la app y luego `sm mount "emulated;0"`. Con la 2.0.125 se
  cierra siempre; con el arreglo sigue abierta y conserva canciones y "Me gusta" (montaje rápido y a los 42 s).
  Lanzarla con `am start` justo después de `adb reboot` no sirve: solo arranca el widget.
- **"Tu año":** 236 minutos decía "3 horas"; ahora redondea a la más cercana.
- **Pruebas automáticas de los 21 módulos:** 1117; solo fallan las 2 conocidas de `EncryptedSettingsTest` en esta PC (en GitHub
  pasan). ktlint, Detekt y Lint, bien.
- **APK estable en el emulador, encima de la 2.0.110:** siguen canciones, "Me gusta", lista, descarga (suena sin internet),
  búsquedas, tema y la canción donde iba; el recorrido sale una sola vez. Canción en línea, letras, Explorar y video a 1080p
  bien; 6,000 toques al azar sin cierres; instalación desde cero bien.
- **"La música se cortó" tras `pm clear`** no es un error: Android conserva el registro de cierres al borrar los datos.
- **Sin probar en el teléfono:** la 3.0.0 estable, vibración, Xbox, widget y reproducir un video.
- **Pulido y seguridad antes de publicar (23/12, mismo número 3.0.0; reemplaza al primer APK):**
  - `surco://cancion/?q=%zz` (o `music.youtube.com/search?q=%zz` compartido) cerraba la app y cualquier página web podía
    provocarlo. `SharedMusic.decodeQuery` lo deja tal cual. También pasaba en la 2.0.110.
  - Un código `surco://lista/…` se podía inflar sin límite: tope de 512 KB y 500 canciones (también para texto con enlaces).
  - Importar de otros servicios guardaba hasta 200 MB de texto en memoria: ahora 60 MB.
  - La foto del reporte se lee ya achicada (`ReportSender.sampleSize`).
  - Tarjeta SD que se monta tarde: se perdían los "Me gusta" de sus canciones (visto en el emulador con
    `sm set-virtual-disk` + `sm unmount`). `PhoneStorage.cardsReady` se mira antes y después de leer MediaStore.
  - Letra muy grande: el artista se cortaba en la barra del reproductor y "Sin conexión" en la de abajo.
  - "Tu año": compartir y escuchar siempre a la vista; con solo historial importado ya no sale "0 minutos" ni una hora
    favorita al azar.
  - Importar solo un historial decía "Importar (0)". En Modo Eco se leía el texto de detrás de las barras.
  - Revisado sin hallazgos: suplantar a los controles del sistema contra `PlaybackService` (6 identidades, rechazadas),
    servidor de transmisión, letras incrustadas, respaldos, listas M3U, secretos en git e historial.
  - Los temporales de las pruebas van a `D:\sonora-temp\tmp`: llenaban C: y hacían fallar 85 pruebas sin motivo.
- **Búsqueda de fallos que no se ven (23/12, sigue siendo la 3.0.0):**
  - **Fallos con código:** todo lo que se atrapa en silencio pasa por `Faults.note(ErrorCode…)` y queda en
    `files/diagnostico/` (`conteo`, `problemas`, `sesiones`, `revision`). Glosario: `docs/codigos-de-error.md` (una prueba
    comprueba que coincida con `ErrorCode`). Nunca lleva canciones, búsquedas, rutas ni direcciones IP.
  - **Soporte:** un solo ZIP (`LEEME.txt`, `registro.txt`, `datos-tecnicos.json`), con volver a abrir el correo y copia en Descargas.
  - **Last.fm fuera:** desde el 1/12/2026 contesta 403 "Pro Required" a las claves de quien no paga. Lo sustituye Deezer
    (`DeezerSimilarArtists`, sin clave); el género queda con iTunes. `lastFmApiKey` ya no se lee de `secrets.properties`.
  - **MusicBrainz** contesta 503 a ratos: un segundo intento y luego Deezer.
  - **Wi-Fi con página de acceso:** una página en vez de datos ya no corta la búsqueda de letras ni la de artistas parecidos,
    ni reemplaza la lista de artistas hechos con IA.
  - **Pantallas partidas** en archivos más chicos (`SonoraAppUi`, `FullPlayer`, `PlaylistDetailScreen`, `LibraryScreen`,
    `VideoScreen`), `openScreen`/`BackOnce` contra el doble toque y claves repetidas quitadas de las listas.
  - **"No contestó" ya no es "no hay":** la búsqueda (artistas, álbumes y "Sin resultados") avisa y deja reintentar; la página
    del artista muestra sus canciones aunque fallen sus álbumes; un género que no se pudo preguntar no queda como
    desconocido 30 días (Android corta la red al salir de la app).
  - **LRCLIB:** contestaba 400 a las canciones sin duración (las de Inicio que aún no suenan): ahora se buscan por nombre.
  - **`writeSafely`:** lo aprendido (nombres reales y géneros) se guarda entero o nada, por si se apaga el teléfono.
  - **Búsqueda:** los álbumes y artistas de YouTube Music salen en cuanto llegan, sin esperar a la fuente más lenta.
  - **"Sin conexión" dice qué espera** (`DownloadActivity`, de las condiciones reales de WorkManager): decía "Bajando N
    canciones…" horas enteras mientras esperaba el cargador, y parecía trabado.
  - **Borrar una descarga que se mantiene** (`StreamingSettings.keepExcept`): volvía a bajar a los 3 s y "Borrar" parecía no
    servir. Ahora no regresa sola; vuelve si se descarga a mano o si se enciende algún interruptor de "Mantener descargado".
  - **En el teléfono del dueño (vivo V2547A, 23/12):** 120 Hz reales medidos con SurfaceFlinger; arranque 1.1 s; menos de
    1.5 % de cuadros lentos. Su registro mostró que el orden con IA se tiraba por tardar 51–62 ms (límite de 50): ahora se
    usa. Los títulos de los archivos se guardan sin espacios a los lados.
  - **Ojo al probar:** tras miles de toques automáticos, Google bloqueó por un rato la búsqueda de YouTube Music para la red de
    la PC (403, página "Sorry…"; en las notas, `BUS-06·R05`). Se quita solo: no insistir.
  - **Emulador:** 6 450 toques al azar (sin conservar actividades, con poca memoria y sin red): ningún cierre. Hubo un "no
    responde" esperando a la tarjeta gráfica simulada, no a código de la app.
- **Lo que sigue:** `docs/plan-3.0.1.md` (solo la lista; no se empieza hasta cerrar la 3.0.0).

**Recorrido con paseo guiado (pedido del dueño, 23/12).** Las páginas cuentan lo que estrena la 3.0.0 respecto a la 2.0.110:

- **5 páginas** (`TourPage`, `WhatsNewTour`): seguir donde ibas, la portada, letras palabra por palabra (antes "Tu música,
  aun sin internet", que ya existía), Tu año y el widget de dos filas. "Saltar" es un botón de vidrio en todas.
- **4 paradas dentro de la app** (`TourStop`, `GuidedTour`), con "Ver en la app" en la última página. Las eligió el dueño en
  lugar de las seis primeras, aunque no todas sean nuevas: recomendaciones con IA, Limpiar nombres, Restaurar nombres y
  Videos de YouTube. Todas están en Ajustes: se abre solo, baja hasta cada una, oscurece lo demás y la explica en un cuadro.
  Solo responden los botones del cuadro.
- **Cómo se señala algo:** `Modifier.tourSpot(...)` en el elemento y, si está en una lista, `ScrollToTourSpot` con la clave de
  su fila (`core/ui/tour/TourGuide.kt`).
- `EDITION` cambió a `3.0-mosaico`: a quien ya vio una versión anterior del recorrido le sale una vez más.

**Mosaico de cambios (pedido del dueño, 23/12; eligió la propuesta 3 de 5).** Cambia el cuadro de texto de "Versión nueva":

- **Al abrir la versión nueva por primera vez** (pedido del dueño, 23/12): primero el mosaico (`TourPhase.CHANGES`) y, con
  "Continuar", la ✕ o Atrás, las 5 páginas y el paseo. Una sola vez por versión. Desde la 3.0.2, las páginas y el paseo
  solo le siguen a quien instala desde cero.
- **También sale:** en el aviso de versión nueva (`UpdateScreen`, con "Actualizar", "Más tarde", la descarga y la oferta de IA) y
  en Ajustes → Acerca de → Versión (`InstalledChangesScreen`). La tarjeta "Actualización pendiente" también lo abre.
- **El aviso lo dibuja la versión instalada:** al pasar de la 2.0.110 a la 3.0.0 todavía sale el cuadro de antes. El mosaico se
  ve en el aviso desde la siguiente (y en la 3.0.0, al abrirla).
- **De dónde salen los textos:** `VersionChanges` separa las notas en lo nuevo, mejoras, correcciones y lo demás. Las de la
  versión instalada van dentro del APK: la tarea `BundledNotes` copia `docs/publicaciones/notas-X.md` al compilar. Sin ese archivo,
  Ajustes no ofrece verlas.
- **Cómo escribir las notas:** en "Implementaciones nuevas", cada línea es `• Título corto: explicación.` (título de 34 letras o
  menos). `ChangePicture` elige el dibujo por las palabras del título; si ninguna le suena, pone una nota musical. El orden
  importa: la primera va a todo lo ancho, luego dos, una, dos… `VersionChangesTest` revisa las notas de la versión actual.
- **Colores:** la letra clara tiene contraste de 4.5 o más sobre todas las manchas del fondo.

### 3.0.1 (publicada como estable el 25/12, código 331): importar de otras apps y lo que quedó de la revisión

La 3.0.0 se publicó el mismo día por la mañana. APK de la 3.0.1: sha256 `db028c8c…56e6`, en `v3.0.1-instalar`. Lista
completa en `docs/plan-3.0.1.md` (secciones 1b y 2 hechas; la 1 necesita el teléfono).

- **Importar de otra app** (pedido del dueño: Pandora). Pandora no deja leer sus listas desde un enlace, así que se importa un
  archivo: Tune My Music lo saca gratis hasta 500 canciones. `SongTable` lee cualquier CSV por el nombre de sus columnas y
  `DefaultServiceExportImporter` usa primero lo que ya está en la biblioteca y busca el resto en línea. Si la búsqueda no
  contesta, lo dice en vez de culpar al archivo, y deja de insistir tras 12 fallos seguidos.
- **Saltar silencios** (`engine/playback/.../silence`): solo al principio y al final. Una pausa a mitad de la canción se aparta
  y se repone con su duración exacta. No es el de Media3, que solo sirve en 16 bits y también se come las pausas. Con el ahorro
  de batería (audio comprimido) no hace nada, y Ajustes lo dice.
- **Tarjeta SD:** sus canciones se guardan 30 días después de sacarla (`MemoryCards`).
- **Biblioteca dañada:** el archivo que no abre se aparta (`LostLibrary`) y `RestoreOffer` ofrece la copia de la carpeta Surco.
- **Letra a tu tiempo:** el ajuste de cada canción va en la tabla `lyrics_offsets` (base de datos 15).
- **Navidad y año nuevo** (pedido del dueño, todo según el reloj del teléfono; `feature/home/.../holidays`): la tarjeta «¡Feliz
  Navidad!» sale solo el 25/12/2026 y «¡Feliz año nuevo!» solo el 1/1/2027. La nieve (`SeasonalSnow`, en `core/ui`) cae del 25 al
  1, una vez por apertura; se quita con el botón que sale mientras nieva o en Ajustes → Apariencia. El 2 de enero ya no queda nada
  a la vista: en la siguiente versión se puede borrar todo.
- **Cómo probar el widget:** su receptor es privado, `adb shell am broadcast` no le llega. Hay que ponerlo en la pantalla y tocarlo.
- **Lo último antes de publicar:** una comilla suelta en un título (`12" Mix`, como los exporta iTunes) se tragaba las
  canciones siguientes de la lista importada (`CsvReader`); y el aviso «Surco se actualizó» se quedaba puesto si la app ya
  estaba abierta (ahora se quita en `onStart`).
- **Comprobado en el emulador al publicar:** pasar de la 2.0.110 y de la 3.0.0 a la 3.0.1 conserva canciones, listas, Me
  gusta y dónde ibas; el aviso de la 3.0.0 baja e instala la 3.0.1; sacar y volver a poner una tarjeta SD (virtual) no borra
  nada; 0 cierres en 1 250 toques al azar. Falta en un teléfono real: vibración, Xbox, video con la pantalla apagada,
  Android Auto y una tarjeta SD de verdad.
- **Quien viene de la 3.0.0** ve los cambios en el aviso de versión nueva; el mosaico que sale solo al abrir era uno por
  edición. Desde la 3.0.2 sale una vez con cada versión (pedido del dueño, 29/12: «con las notas […] que salgan en el app»).
- **GitHub tarda cerca de un minuto** en contarle a la app que hay versión nueva: si se abre justo al publicar, no avisa.

### 3.0.2 (publicada como estable el 29/12, código 332): la calidad a la vista, «Mejorar calidad» y los audífonos a su máximo

APK publicado: sha256 `4f7dd919…34fa7`, en `v3.0.2-instalar`. Sale de la rama `estable/3.0.2`: `88351cf0` más las canciones
fuera de la galería y la lista de cambios en cada versión. **Solo en la Exp:** la pestaña Videos, el video que flota al salir,
perdonar errores al buscar, las listas largas de Spotify y el arreglo de la radio.

- **Comprobado en el emulador al publicar (29/12):** pasar de la 3.0.1, la 3.0.0 y la 2.0.110 a la 3.0.2 conserva canciones,
  listas y Me gusta; el aviso de la 3.0.1 baja e instala la 3.0.2 en unos 20 segundos; instalada desde cero salen la lista, el recorrido y
  la app; 0 cierres. El archivo bajado de GitHub es idéntico al que probó el dueño en su teléfono.

Pedido del dueño el 25/12, con fotos de otra app de música. Las decisiones y sus porqués están en el ADR 0045.

- **Etiqueta y cuadro de calidad** (`QualityPill`, `AudioQualitySheet`, `AudioPath`): debajo de la línea de reproducción, entre
  los dos tiempos. Al tocarla sale el camino canción → teléfono → salida y qué lo mejoraría.
- **Tus audífonos** (`engine/playback/.../route`): se vinculan una vez (`CompanionLink`) y en cada conexión se pide su mejor códec
  (`CodecAsks`): máxima, sin cortes o lo que decida Android. **Falta probarlo en un teléfono con audífonos LDAC**: el emulador
  no tiene. Los Sony traen LDAC apagado de fábrica; se enciende en su app (Sound Connect).
- **Mejorar calidad** (Ajustes → Biblioteca; `core/data/.../quality` y `ImproveQuality*` en `feature/downloads`): analiza toda la
  música y deja elegir de cuáles bajar una versión mejor y hasta qué calidad. Base de datos 17 (`quality_checks`).
- **La versión nueva reemplaza a la de antes** (pedido del dueño, 25/12): al terminar de bajar toma su lugar en las listas, los Me
  gusta, el historial y la cola, y el archivo de antes se borra solo (`ReplacedFiles`). Solo si la nueva se abre y dura lo
  mismo; si no cuadra, la de antes se queda y no se ofrece borrarla. Si está puesta, espera a que se pase a otra. Los archivos
  del teléfono piden «Acceso a todos los archivos»; sin él, Android pregunta una vez por todos desde la tarjeta «Borrar los de
  antes». ADR 0045, punto 10. Probado en el emulador (Android 16); **falta en el Vivo**.
- **Adelantar una canción cuyo archivo acaba de cambiar** (terminó de bajar, o en otra calidad): el reproductor la daba por
  dañada y pasaba a la siguiente. Ahora abre el archivo nuevo y sigue en el mismo segundo (`SameFileResolver`).
- **«Mejorar calidad», más rápida** (pedido del dueño, 25/12: «cuando estoy fuera del app está muy muy lento»). Con el teléfono
  dormido, cualquier interrupción la dejaba parada: bastaban 5 segundos sin red y no volvía hasta despertarlo (reproducido en el
  emulador; **en el Vivo todavía no se ha visto**). Desde Android 14 ahora es una transferencia pedida por el usuario
  (`QualityReviewJob`), que sí puede volver a empezar dormido. Además, una petición menos a YouTube por canción, una canción cada
  6 s en vez de cada 13, y las que ya están en Alta van a la vez que las demás. ADR 0045, punto 7.
- **Su trabajo y las descargas ya no comparten números** (26/12, lo avisó Lint). La búsqueda usaba el 4202 y WorkManager reparte los
  suyos desde el 0, uno por descarga: al llegar ahí, Android dejaba solo uno de los dos y el otro se quedaba parado. Ahora
  WorkManager tiene su rango (`WORK_MANAGER_JOB_IDS`) y la búsqueda un número fuera de él.
- **La pantalla de «Mejorar calidad» ya no espera el espacio libre** para mostrarse: calcularlo le toma a Android unos 2 segundos
  en el emulador. Ese dato llega después; solo sirve para avisar si lo elegido no va a caber.
- **Opciones de calidad** dice cómo va la versión pedida (`VersionDownload`): en espera, bajando, descargada o si falló.
- **La búsqueda en FLAC no estaba rota** (revisada el 25/12 a pedido del dueño): hay redes Wi‑Fi que no dejan abrir la página, y ahí
  falla siempre. Con datos móviles o en otra red funciona igual que el 23/12. Ahora el mensaje distingue «no está» de «tu Wi‑Fi
  no deja abrirla». Los archivos de FLAC no se tocaron.
- **Ajustes** ya no tiene «Letras» (siempre se usan todas las fuentes) ni licencias (van en `licencias-de-terceros.txt`, dentro
  de la app, y el aviso de privacidad las menciona). Al agregar una biblioteca hay que sumarla ahí.
- **El recorrido ya no sale al actualizar** (pedido del dueño, 25/12): quien actualiza ve solo el mosaico de cambios y entra a la
  app. Las 5 páginas y el paseo quedan para quien instala desde cero o borra los datos (`WhatsNewViewModel.newcomer`: todavía no
  contesta lo de la primera vez, `restoreOffered`). A mano siguen en Ajustes → Lo nuevo en Surco.
- **YouTube bloquea ratos a una red** que pregunta mucho («confirma que no eres un bot», 403 en YouTube Music). No se rodea: el
  análisis descansa y sigue solo, y en las pruebas conviene hacer pocas búsquedas.
- **Cuánto aguanta YouTube** (medido el 28/12 a pedido del dueño, desde la PC, en su red y con el código de la app; YouTube no
  publica ningún límite):
  - Abrir un video son 7 peticiones, más la imagen y el sonido; poner una canción, 1; buscar canciones, de 1 a 4.
  - **Videos:** 400 seguidos en 12 minutos (2 893 peticiones) sin bloqueo.
  - **Buscar canciones** (YouTube Music): se bloqueó a las 108 peticiones, 36 búsquedas en 51 segundos. Se quitó solo entre los 15 y
    los 20 minutos. Mientras tanto los videos y las canciones siguieron abriendo: son bloqueos separados.
    Más tarde se bloqueó otra vez a unas 70 peticiones en 75 segundos: el límite no es fijo.
  - **Más despacio:** una petición cada 2 segundos, 200 seguidas sin rechazo.
  - No es solo la cantidad: ese mismo día bloqueó los videos a las 20:33 con pocas peticiones, y a las 22:08 ya no.
- **Importar una lista ya no se queda a medias** (28/12). Buscaba sus canciones sin pausa y, tras 12 seguidas sin respuesta, lo que
  faltaba se quedaba fuera. Ahora va a una búsqueda cada 2 segundos (`SearchPace`): 100 canciones toman unos 4 minutos. Si aun así
  YouTube deja de contestar, la app lo dice y agrega sola las que faltan, desde los 25 minutos (`PlaylistSync.finishLater`). Detalle en
  el ADR 0016. Con una lista real de 100 entraron las 100 en 4 minutos, sin corte (la primera versión, 46).
- **Poner al día una lista de Spotify** (cada semana, o a mano) volvía a buscar todas sus canciones. Ahora solo busca las que faltan.
- **Por saber:** la página pública de Spotify solo da las primeras 100 canciones de una lista, y la app no lo dice. Con un archivo
  («Importar de otra app») entran todas.
- **Las canciones ya no salen en la galería como videos en negro** (reportado el 28/12 en un Xiaomi con Android 13). El sonido de
  YouTube se guardaba como `.webm`, que para Android siempre es un video. Ahora se guarda como `.mka`, y las que ya estaban se
  renombran al abrir la app (ADR 0029). Probado en el emulador (Android 16) actualizando encima: salen de la galería, siguen en la
  Biblioteca sin repetirse y suenan sin internet; un video ajeno puesto en esa carpeta no se toca. Con 560 canciones, como las del
  reporte, la galería queda limpia en 11 segundos. También con «descargas en la carpeta Surco» apagada (`DownloadMover`). El dueño
  la pidió para la próxima actualización: va en la estable 3.0.2, publicada el 29/12.
- **Una canción borrada ya no tira la radio ni una mezcla entera** (del mismo reporte, REP-03·R14): si se borraba mientras se armaba,
  la base rechazaba guardar lo recomendado y no salía ninguna (`RecommenderDao.saveServed`).
- **Probado en el emulador (25/12):** la etiqueta y el cuadro con Hi-Res, sin pérdida y Opus, en claro y oscuro; analizar, pausar y
  seguir hasta terminar (20 canciones, 9 con versión mejor); elegir dos, bajarlas y ver que cambian solas; borrar las de antes;
  los estados de «Opciones de calidad»; el mensaje de FLAC en una Wi‑Fi que bloquea la página, y Ajustes. 1486 pruebas (en
  Windows fallan las dos de `EncryptedSettingsTest` de siempre).

### Idea (pedida el 2026-12-04, sin hacer): descargar desde khinsider.squid.wtf

Es la página del dueño para bandas sonoras de videojuegos, sobre KHInsider. Se probó y entrega la canción completa:
`/api/album?url=` → `/api/resolve?url=` (enlace mp3/flac) → `/api/download?url=`. Con "Main Menu" de *Aquaman:
Battle for Atlantis* llegó un MP3 de 3.8 MB. La idea: pegar un link de la página en Surco y que descargue el álbum o
la canción, sin tocar las descargas que ya existen.

### 2.0.91 (experimental): videos más livianos y en GB, historial de YouTube Music, Lint y la IA concluida (10/12)

Hecho el 1/12 como 2.0.53 sin commit; el 10/12 se pasó encima de la 2.0.90 (rama local `trabajo-2.0.53`).

- **La IA de recomendaciones se da por concluida** (pedido del dueño). Está en la app desde la 2.0.48 (ADR 0035);
  después vinieron "Descubre con IA" y el identificador de canciones (2.0.55–2.0.59) y la firma de los modelos (2.0.87). Evaluación del 1/12 en `docs/plan-ia.md` → "Resultado": el modelo del
  teléfono (paso 596 mil) acierta la siguiente canción entre 10 el 19.8 % de las veces (lo más popular: 0 %); la 2.ª
  pasada (paso 640 mil, en pausa desde el 29/11) salió 1.1 puntos peor, así que no se termina. Si un día se rehace el
  modelo del teléfono, usar `paso_498k.pt` (igual en total y mejor con las canciones poco conocidas).
- **Importar el historial de YouTube Music** (pedido del 24/11, punto 1). Al importar un Takeout, "Historial de escuchas
  (para tus recomendaciones)" sale como casilla aparte con cuántas escuchas trae. Cada entrada de YouTube Music de
  `watch-history.json` con fecha (`time`) se vuelve una escucha de Surco de esa canción en ese momento
  (`ServiceExport.history`, `ExportedPlay`, `PlaybackHistoryRepository.importPlays`):
  - Cuenta como escucha a medias (fracción 0.6, `STOPPED`, origen `IMPORTED`): suma al gusto sin pesar más que lo
    escuchado en Surco, y Takeout no dice si se saltó.
  - Reimportar el mismo archivo no repite escuchas (misma canción y mismo momento). Con el historial en pausa no se
    guarda nada.
  - Tope: las 5 000 canciones más escuchadas del historial, con todas sus escuchas.
  - Las escuchas importadas también salen en "Tus datos" y en los resúmenes del mes y del año.
  - No hace falta internet de más: las entradas traen título y artista, así que no se busca cada canción.
  - Límite que queda: un `watch-history.json` de más de 20 MB (unas 50 000 entradas) se corta y no se lee. El historial
    de Spotify (`StreamingHistory`) no se importa todavía. Los puntos 2 (Drive automático) y 3 (historial propio, que
    ya existe: las escuchas de Surco) no se hacen.
- **Descargar videos: tamaño real y formato más liviano** (pedido del dueño, 10/12: "un video de 40 minutos en 1440p
  pesa 7 GB"). Medido con `LiveVideoSizesTest` (`-Psonora.liveVideos=<ids o buscar:texto>`) en 3 videos de 30–60 min:
  - **El tamaño estaba inflado:** YouTube no da el promedio de bits, así que la app usaba el pico (3–4 veces lo que se
    baja). En un video de 41.6 min a 1440p decía ~6.8 GB y el archivo real pesa 1.59 GB (VP9) o 1.42 GB (AV1). Ahora usa
    el tamaño exacto que YouTube sí da (`contentLength`: `VideoStream.sizeBytes`, `VideoAudio.sizeBytes`); sin él, dice
    "hasta" con el pico.
  - **De cada calidad, el formato más liviano** (`VideoDownloadOptions`): antes 1080p iba en H.264 (el más pesado). VP9
    pesa 30–45 % menos que H.264 en 1080p; AV1, 10–26 % menos que VP9 en 1440p y 4K. AV1 va en MP4 con AAC y solo si el
    teléfono tiene Android 14+ y decodificador AV1 por hardware que llegue a 1440p (`VideoCodecSupport`).
  - **Siempre en GB** (pedido del dueño: "aunque sea 0.3 GB"): "Descargar" y la lista de videos descargados
    (`formatGigabytes`, GB de 10⁹ bytes como Android). "MB/min" de Opciones de calidad también usa el tamaño exacto.
  - Falta probar en el Vivo: descargar un 1440p en AV1 y en VP9, que se vea y que el tamaño final sea el que dijo.
- **Fecha de los videos en español** (anotado el 7/11): YouTube a veces la manda en inglés ("17 years ago") aunque se
  pida en español. `UploadDates.localize` la traduce ("hace 17 años", "Transmitido hace 2 semanas") con el teléfono en
  español. Prueba: `UploadDatesTest`.
- **ADR 0038**: el registro de diagnóstico (estaba "ADR pendiente" desde la 2.0.46).
- **Lint:**
  - Se borraron 79 textos sin usar, en español e inglés: casi todos de lo que se quitó en la 2.0.26 (modo técnico,
    proveedores, diagnóstico viejo) en `feature/settings` y `core/ui`.
  - 7 textos con un solo número pasan a plural ("1 canción" / "3 canciones"): resultados de carpetas, descargas del
    artista y del mix, y exportar, actualizar y quitar repetidas de una lista.
  - Los 15 que llevan varios números ("X de Y canciones") o uno que nunca es 1 ("16 bits") quedan con
    `tools:ignore="PluralsCandidate"`: ahí el plural no tiene sentido.
- Revisado y ya resuelto antes: los canales como artista ("Ryuu Music", "Daily Earfood") y Explorar → Rock (2.0.46),
  y la sección "Avanzado" que no aparecía (el modo técnico se quitó en la 2.0.26).
- Pruebas nuevas: `ImportedPlaysTest` (fracción, duración, no repetir, historial en pausa) y el historial con fechas en
  `ServiceExportParserTest`.
- **Falta probar en el Vivo:** importar el Takeout real con la casilla del historial, ver que "Tus datos" sume las
  escuchas y que reimportar no las repita; la fecha de un video viejo en los relacionados.

### Sin versión todavía (experimental, 10/12): modelos de IA cifrados (ADR 0039)

Del `prompt-agente-app-ia-cifrado.md` del dueño. Sin versión nueva ni commit, como pide el prompt.
- Las torres (`usuario.tflite`, `cancion.tflite`) pueden venir cifradas (AES-256-GCM, sección `cifrado` del
  manifiesto). La llave la da el portero de Cloudflare solo a la app original en un teléfono sin root ni bootloader
  abierto, con la constancia de llave de Android (RSA 2048 en el Keystore, alias `surco_ia_portero`).
- Código: `IaCrypto`, `IaDeviceKey`, `IaKeyBroker`, `IaModelKeys` e `IaPortero` (engine/recommender); `OkHttpIaPortero`
  (app); `IaManifest.Encryption`; `LiteRtTowers.open` descifra en memoria; `LiteRtIaScorer` pide la llave si falta;
  `IaDownloadWorker` la pide al terminar de bajar; Ajustes → Algoritmo muestra "Llave del modelo: …".
- Un modelo sin `cifrado` se usa como siempre (los publicados siguen funcionando). Sin llave o ante cualquier error,
  el algoritmo de siempre y el motivo al registro.
- Pruebas JVM: `IaCryptoTest.kt` (13, con los vectores del portero en `src/test/resources/ia`). En el teléfono:
  `IaDeviceKeyTest` (`:engine:recommender:connectedDebugAndroidTest`), sin correr todavía.
- No se hicieron las mejoras de `prompt-agente-app-ia-mejoras.md` (rareza, AcousticBrainz, sesión, "Por qué te la
  recomiendo", radio y completar lista): el prompt del cifrado permite hacerlo aparte.
- **Falta en el Vivo:** `IaDeviceKeyTest`; después, con `Activar cifrado de modelos.cmd` en la PC, un modelo cifrado
  real: que llegue la llave, que la IA recomiende, que pase `prueba.json` y el tiempo de descifrado en el registro.

### Sin versión todavía (experimental, 10/12): mejoras de la IA, primera tanda, y "Tu resumen"

Del `prompt-agente-app-ia-mejoras.md`. Sin versión ni commit.
- **A. Rareza:** al puntaje IA se le resta `alfa · log10(escuchas)` (`IaEngine`, también en "Descubre con IA"); la
  mediana de las candidatas fuera del mapa se calcula después. Alfas del manifiesto (`rareza`) o 0.02/0.04; tope 0.07.
  Ajustes → Algoritmo de recomendación → "Canciones menos conocidas": Normal, Más desconocidas o Sin ajuste
  (`IaModels.setRarity`, guardado en las preferencias de la IA).
- **B. Audio de AcousticBrainz** (tabla `audio`, opcional): la radio ordena por tempo y tonalidad también lo que el
  teléfono no analizó (`IaAudioFit.features`, confianza de tonalidad 0.5, solo en memoria; el análisis propio gana). Las
  mezclas por ánimo suman `RankWeights.mood · (encaje − 0.5)` con los ánimos de catálogo; lo del teléfono sin análisis
  entra si encaja ≥ 0.6. "Descubre con IA por ánimo" (opcional) no se hizo.
- **C. Sesión** (`SessionReaction`): 2 saltos tempranos (< 30 s) del mismo artista principal en la última hora sin
  terminar ninguna suya → −1 en el puntaje (no bloquea); 2 terminadas seguidas → +0.1. Una hora sin reproducir =
  sesión nueva. También en la radio y en "Descubre con IA". No se guarda nada.
- **5.1 "Por qué te la recomiendo":** la canción de tu historial más parecida (coseno de la torre de la canción ≥ 0.5,
  sin rechazadas ni hechas con IA) como `SimilarTo`, solo si el motivo era genérico (Popular, Discovery, Session,
  TimeOfDay). Más de 5 ms por tanda → esa tanda sin motivos.
- **"Tu resumen":** los tres números (Reproducciones, Canciones, Artistas) reparten el ancho y se achican en vez de
  partirse ("Artistas" salía hacia abajo); los minutos van en una línea que se achica si no cabe y, desde una hora,
  también en horas. Los minutos son de música de verdad: nunca más que lo que dura la canción (30 min si no se sabe) y
  sin las escuchas importadas de YouTube Music (`RecapCalculator.listenedMs`). La etiqueta dice "minutos de música".
- Pruebas: `IaImprovementsTest.kt` (10) y una de minutos en `RecapCalculatorTest`.
- APK: `app/release/Surco-Exp-2.0.91-ia-tanda1.apk` (lleva también el cifrado de modelos).
- **Falta en el Vivo:** con el modelo nuevo (mapa de 4 M, tablas `audio` e `idioma`), medir "Descubre con IA" y la
  RAM; ver la tarjeta del resumen con números grandes.

### Sin versión todavía (experimental, 10/12): mejoras de la IA, segunda tanda

Del mismo prompt (5.2–5.4). Sin versión ni commit. Detalle y decisiones en el ADR 0040.
- **Radio de una canción:** suma las ~100 vecinas de la semilla en el mapa (solo las que tienen video de YouTube),
  sin otras versiones de la semilla, rechazadas, lo del teléfono ni lo hecho con IA. Pesan como mucho 0.6, así que la
  radio de YouTube Music sigue arriba. Sale aunque internet no responda para la semilla.
- **Radio de artista:** botón "Radio" junto a "Reproducir" en la página del artista. Semillas: sus 5 más escuchadas
  del mapa (por fila, escalón 10). Candidatas: sus vecinas, lo de internet del artista y sus parecidos. Como mucho 1
  de cada 3 canciones es suya (`IaStations.artistShare`). Sin IA, con lo de internet.
- **"Sugerir canciones":** en el menú ⋮ de la playlist, solo con una IA elegida. La lista hace de historial (escalón
  10), y las candidatas son sus vecinas en el mapa, sin lo que ya tiene ni otras versiones. Muestra 20 en una hoja,
  con motivo, "+" y "Agregar todas". Con menos de 3 canciones en el mapa, dice que no hay suficientes datos.
- **Estaciones por idioma:** chips en Inicio detrás de los ánimos: los idiomas con ≥ 10 % de tu historial del mapa
  (90 días, hasta 4) y los que agregues con "+ Idioma" (se guardan en los ajustes). Cada estación es la torre del
  usuario más el mapa filtrado por `BitSet`, sin instrumentales ni lo ya escuchado, como mucho 2 por artista. Sin
  tabla `idioma` o sin IA, no hay chips.
- Pruebas: `IaStationsTest` (6), 4 en `DefaultRecommenderTest` y 1 en `PlaylistDetailViewModelTest`. Revisión
  completa: 903 pruebas sin fallas, ktlint, detekt, Lint y los dos APK.
- APK: `app/release/Surco-Exp-2.0.91-ia-tanda2.apk` (lleva todo: cifrado, tandas 1 y 2 y "Tu resumen").
- **Falta en el Vivo:** el tiempo de la radio (ahora recorre el mapa en cada radio, en paralelo con internet) y de una
  estación de inglés (la primera lectura de 3.1 M filas tarda 1.4 s en la PC).

### 2.0.92 (estable y experimental, 10/12): todo lo anterior y la IA que se actualiza sola

- Junta el cifrado de modelos (ADR 0039, todavía sin modelos cifrados publicados), las dos tandas de mejoras de la IA
  (ADR 0040) y "Tu resumen".
- **La IA se actualiza sola** (pedido del dueño): al abrir la app y en la revisión diaria de versiones
  (`UpdateCheckWorker`), `IaModelManager.checkForUpdates` baja la versión nueva de cada modelo que ya está en el
  teléfono (`IaReleases.updatesFor`): solo la ligera, solo la completa o las dos (una tras otra, en cadena de
  WorkManager). Con Wi-Fi si así está elegido. Sin ningún modelo no baja nada; uno copiado a mano (versión 0) no se
  toca. Como mucho una revisión cada 6 h. El modelo anterior sigue hasta que el nuevo está comprobado, y la IA abierta
  se suelta al instalarse otro (`LiteRtIaScorer` mira `installedInfo`).
- **Modelo nuevo:** `celular.rar` traía la ligera y la completa del 29/11, idénticas a `ia-ligero-v1` e
  `ia-completo-v1` (manifiestos iguales). El nuevo es `F:\IA\celular\2026-12-10-paso640k-nuevas` (solo completa,
  4,000,678 canciones, tablas `audio` e `idioma`, `rareza` en el manifiesto) → se publica como `ia-completo-v2`. La
  ligera queda en v1.
- APK: `app/release/Surco-2.0.92.apk` (comprobado con `comprobar_apk.py`) y `Surco-Exp-2.0.92.apk`. Notas en
  `app/release/notas-2.0.92.md` y `notas-ia-completo-v2.md`. Revisión: 904 pruebas sin fallas, ktlint, detekt y Lint.
- **Publicada el 10/12** con `bash app/release/publicar-2.0.92.sh`: `ia-completo-v2` y `v2.0.92` (APK sha256
  `3652dcb4…87d1`).

### 2.0.93 (estable y experimental, 11/12): mantenimiento y seguridad

Pedido del dueño: "enfocarnos en mantenimiento" y "que nadie descompile la app".
- **Que la música no se corte** (`BackgroundPlayViewModel`): la primera vez que algo suena, si Android puede cerrar la
  app en segundo plano, un cuadro lleva al permiso del sistema (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`; sin él, la
  página de la app en Ajustes). Una sola vez.
- **Radio de artista con más variedad:** suma la radio de YouTube Music de su canción más conocida. En el emulador,
  sin modelo, antes salía casi solo Café Tacvba entre Soda Stereo; ahora Cerati, Héroes del Silencio, The Cure,
  Charly García. Las mezclas con la IA pasaron a `IaMixes` (`DefaultRecommender` superaba el tamaño de detekt).
- **Radio más rápida:** las vecinas del mapa se recuerdan (las últimas 32 búsquedas) mientras el modelo está abierto.
- **Espacio libre real:** `DownloadFiles.freeBytes` cuenta la caché que Android puede borrar (`getAllocatableBytes`) y
  `reserve` la pide antes de escribir (`allocateBytes`). La descarga mira la carpeta donde escribe (antes siempre la
  privada).
- **Restos de la IA:** al abrir, se borran `.parcial` sin descarga pendiente y `.viejo` de actualizaciones cortadas (si
  el nuevo no llegó, el viejo vuelve).
- **Análisis de audio:** "cargando y batería no baja" en vez de "cargando e inactivo" (combinación que el Vivo casi no
  da), con `ExistingPeriodicWorkPolicy.UPDATE`.
- Lint: `StaticFieldLeak` (contexto de la app, falso positivo), `ApplySharedPref` (el `commit` es a propósito) y
  `EnqueueWork` (la cadena sí se encola) anotados.
- **Seguridad (ADR 0041):** copia modificada o depurador en la de producción → solo la pantalla "Esta copia de Surco
  fue modificada"; claves escondidas con la huella de la firma (`HiddenSecrets`; comprobado: 0 claves legibles en el
  APK); reglas de R8 fijas (ya lo hacía en modo completo: solo ~160 clases con nombre, las que Android busca).
- Ya estaban hechos (el pendiente estaba viejo): el filtro de comerciales ("cindys Florida LLC") y la etiqueta de Opus
  (≥100 kbps = Alta).
- Probado en el emulador con el APK final (ofuscado y firmado): abre, conserva datos, suena, aparece el cuadro de
  segundo plano y abre el permiso del sistema, la búsqueda en línea y la radio de artista.
- APK: `app/release/Surco-2.0.93.apk`, `Surco-Exp-2.0.93.apk` y `mapping-2.0.93.txt` (para leer cierres). Notas en
  `notas-2.0.93.md`; publicar con `bash app/release/publicar-2.0.93.sh`.

### 2.0.96 (estable y experimental, 14/12): modelos desde Cloudflare R2 y en pedazos

- Para publicarla se borró además el par `v2.0.78` (respaldo en `app/release/respaldo-releases-2026-12-14.json`): con
  la 2.0.96 vuelven a ser 20 publicaciones, el máximo que ven los teléfonos con la 2.0.94. Antes de la 2.0.97 hay que
  borrar otro par viejo mientras queden teléfonos con la 2.0.94.

- **GitHub entrega muy lento los archivos de los Releases:** medido el 13/12, 66 KB/s en el teléfono y ~140 KB/s por
  conexión en la PC (Cloudflare en las mismas redes: 9–21 MB/s). La IA completa tardaba horas.
- **Espejo en R2:** bucket `surco-modelos` y Worker `surco-modelos` (código en `F:\IA\modelos`, fuera del repo;
  acepta `Range`). Subir un modelo: `node F:\IA\modelos\subir.mjs ia-completo-v3 <carpeta ia>` (comprueba las sumas
  del manifiesto; la clave de subida está en `F:\IA\modelos\.subida` y en el secreto `SUBIDA` del Worker). Ya están
  `ia-ligero-v3` e `ia-completo-v3`. Al publicar una versión nueva de un modelo hay que subirla también (y borrar la
  vieja para quedar dentro de los 10 GB gratis).
- **App:** cada archivo trae su copia en el espejo (`IaReleases.MIRROR`); se prueba primero y, si falla, sigue desde
  GitHub sin perder lo bajado. La firma y las sumas se comprueban igual. Los archivos de 16 MB o más se bajan en 6
  pedazos a la vez (`.parteN`, se juntan al final).
- Probado en el Vivo (Exp): la IA completa v3 bajó de GitHub en pedazos en 12.5 min (antes horas); la ligera v3 bajó
  del espejo en ~25 s. Completa v3 cifrada abierta (torres en 26 ms, prueba.json 10/10), llave lista.

### 2.0.95 (estable y experimental, 13/12): la app lee todas las páginas de publicaciones

- **Fallo de la 2.0.94 (y anteriores):** la app leía solo la primera página de la lista de Releases (50 para la IA,
  20 para las actualizaciones de la app). GitHub ordena por la fecha del commit de la etiqueta, y todas las
  publicaciones de sonora-releases apuntan al mismo commit (30/10): el orden entre ellas es cualquiera. Con 56
  publicaciones, `ia-completo-v1/v2/v3` quedaron en la segunda página: la IA completa daba "Algo falló al bajar" y
  quien tenía la v2 no veía la v3. Confirmado en el emulador.
- **Arreglo:** `ReleasePages` lee todas las páginas (100 por página, hasta 5) y lo usan `IaModelManager` y
  `GitHubUpdateNotice`. Pruebas en `IaReleasesTest` y `PendingUpdateTest`.
- **Limpieza en sonora-releases (13/12, con permiso del dueño):** se borraron 39 publicaciones viejas (de la v1.7.1 a la
  v2.0.52 con sus `-instalar`, más `ia-ligero-v1` e `ia-completo-v1`). Quedan 18 + la 2.0.95 = 20. Respaldo de sus datos
  (no de los APK) en `app/release/respaldo-releases-2026-12-13.json`.
  - **Ojo:** los teléfonos con la 2.0.94 o anterior siguen leyendo solo 20 publicaciones para el aviso de
    actualización. Antes de publicar la 2.0.96 hay que borrar un par viejo (p. ej. v2.0.78) para que la lista no pase
    de 20, mientras queden teléfonos con la 2.0.94.
- Incluye 7403b1a: Inicio vuelve a pedir los idiomas cuando llega la llave de un modelo cifrado.
- Probado en el emulador: con el arreglo, la Exp baja la IA completa v3 (1.5 GB) e instala "v3"; el portero le niega
  la llave (403, el emulador no tiene constancia de hardware) y la app sigue con el algoritmo normal, sin cerrarse.
- APK: `app/release/Surco-2.0.95.apk`, `Surco-Exp-2.0.95.apk` y `mapping-2.0.95.txt`; publicar con
  `bash app/release/publicar-2.0.95.sh`.

### 2.0.94 (estable y experimental, 13/12): IA ligera v2, librerías al día, Lint y llave única por teléfono

La 2.0.93 nunca llegó a publicarse en GitHub: la 2.0.94 la incluye (sus notas también).
- **IA ligera v2** publicada (`ia-ligero-v2`): `2026-12-13-paso640k-ligero` (paso 640k, 2,000,272 canciones, tablas
  `audio` 66 % e `idioma`, 715 MB), hecha con `exportar_celular.py --modelo celular_paso_640k --canciones 2000000
  --sufijo ligero` + `convertir_tflite.py`. Sin cifrar (como la completa v2).
- **Rama `surco-2.0`** igualada con `experimental/ui` (commit de unión `b5dff67`; solo difería el README, igual en las dos).
- **Librerías:**
  - Compose BOM 2026.12 (Material3 1.5), Coil 3.7, Hilt 2.61, SQLCipher 4.21, JNA 5.19.1, Backdrop 2.0.2,
    Roborazzi 1.81, jsoup 1.24.1, AGP 9.5.3, detekt alpha.7 y Gradle 9.9.4;
  - compileSdk 37.2 (`compileSdkMinor` en el catálogo; plataforma instalada con sdkmanager);
  - huellas nuevas en `verification-metadata.xml`.
  - **Kotlin se queda en 2.4.21:** Hilt 2.61 no lee metadatos de 2.5.
  - **El plugin de ktlint se queda en 14:** el 15 es versión mayor y cambia reglas.
  - `MinimalSlider` pasó a `SliderState` (Material3 1.5 quitó el `Slider` con `thumb`/`track` sin estado); probado en
    el ecualizador del emulador.
  - detekt alpha.7 trae `StringShouldBeRawString` (68 expresiones regulares): apagada en `detekt.yml`.
- **Lint:**
  - `tools:locale="es"` en los `strings.xml` en español ("momento" ya no sale como errata);
  - 5 textos a plural ("se corrigió 1 canción"), más el `many` que faltaba en 3;
  - 38 `UseKtx` (`toUri`, `edit { }`, `scale`), con `core-ktx` en audio-analysis, recommender y report.
- **Cifrado formato 2 (ADR 0042):**
  - el portero vuelve a cifrar las torres con una llave al azar por teléfono (`POST /torres`); `/llave` da 410;
  - registro de teléfonos en KV `TELEFONOS` (10 pedidos al día por teléfono, 300 nuevos al día, bloqueo);
  - scripts `F:\IA\Ver telefonos.cmd` y `Bloquear telefono.cmd`;
  - `cifrar_modelo.mjs` escribe formato 2;
  - portero desplegado y probado desde la PC (vivo, 410, rechaza constancias falsas).
  - Costo medido en la PC: AES 6.6 ms y ~10 ms con WebCrypto; en Cloudflare debería caber en los 10 ms gratis, pero
    hay que confirmarlo con el primer pedido real.
  - **No publicar modelos cifrados hasta que los teléfonos tengan la 2.0.94.**
- Revisión: 909 pruebas sin fallas, ktlint, detekt, Lint y APK. Probado en el emulador: abre, suena, reproductor y
  ecualizador con los deslizadores nuevos.
- APK: `app/release/Surco-2.0.94.apk`, `Surco-Exp-2.0.94.apk` y `mapping-2.0.94.txt`; publicar con
  `bash app/release/publicar-2.0.94.sh`.

## Pendiente

### Rama de respaldo

Ya está todo traído (1.9.9). `respaldo-experimental-local` queda solo como referencia.

### Opcional (Lint)

- ~~Plurales y textos sin usar~~: hechos en la 2.0.91 (ver esa sección).
- Hay librerías con versión nueva (la tanda 2: Compose BOM, Material3 1.5). Hay que probar bien antes de subirlas.
- Hechos en la 2.0.93 y la 2.0.94: `UseKtx`, `Typos`, `UsableSpace` y plurales. Quedan avisos sueltos de librerías.
- El aviso `ExportedService` del video es un falso positivo: los servicios de sesión multimedia deben ser exportados.

### Siguiente sesión (dejado el 7 de noviembre de 2026)

- **Probado ya en el Vivo (2.0.13)**: notificación y pantalla de bloqueo, 5 min con pantalla apagada, cola, modo coche,
  videos (1080p) y la radio sin noticias. El Vivo se conecta por USB con depuración activada (Android 17, OriginOS 7).
- **Falta probar**: el widget (el usuario lo agrega a mano: mantener presionada la pantalla de inicio → Widgets → Surco
  Exp) y Android Auto con el simulador de pantalla de auto de Google (DHU) en la PC.
- ~~**Arreglar**: la sección "Avanzado" que no aparecía tras el modo técnico~~ (el modo técnico se quitó en la 2.0.26)
  ~~y la fecha en inglés en Videos~~ (traducida en la 2.0.91).
- **Transmitir**: con el teléfono real en el Wi-Fi, la Xbox simulada de la PC no recibió la búsqueda; seguramente el
  firewall de Windows (no se confirmó). Falta probar con la Xbox One S real con "Permitir Play To".
- Roku: no se hizo; la documentación de Roku no permite mandar una canción por URL. Opciones en la conversación (app de
  Surco para Roku en modo desarrollador, recomendada).

### Por probar en el teléfono (Vivo)

- Que salgan los controles en la notificación al salir de la app, ya con el permiso. Si no salen, hay que guiar al
  usuario a "Consumo en segundo plano → Permitir".
- Que la cola suba fluida con el dedo. En el emulador se comprobó la posición, pero no se vio la animación.
- Lo que no se ha probado:
  - videos;
  - Android Auto;
  - el widget;
  - el modo coche;
  - "Descargar mix (50)".

- La 2.0 en el teléfono: el nombre al instalar, el explorador de carpetas con la música real y que no salgan
  pódcasts en Selecciones rápidas durante unos días.

### Importar el historial de YouTube Music (pedido el 24 de noviembre de 2026)

**El punto 1 está hecho en la 2.0.91** (casilla "Historial de escuchas" al importar un Takeout). El 2 (Drive
automático) no se hace; el 3 ya existe (Surco guarda cada escucha, salto y Me gusta). La idea original:

Para que la IA de Surco (ver `docs/plan-ia.md`) aprenda el gusto del usuario con lo que escuchó fuera de Surco. Va
junto con la integración del modelo en la app.

1. **Botón "Importar historial de YouTube Music"** (primero). El usuario elige el `.zip` de Google Takeout con el
   selector de archivos de Android (SAF). La app lee `Takeout/YouTube y YouTube Music/historial/watch-history.json`
   (o `.html` si se exportó así). Se queda con las entradas cuyo `header` es "YouTube Music" y saca el id del video de
   `titleUrl` (`watch?v=…`). Con ese id reconoce la canción en el catálogo de la IA (`youtube_id` de LAION-DISCO en
   `F:\IA\limpio\unido\canciones.parquet`); si no está, por artista (`subtitles[0].name`, quitando " - Topic") y
   título (`title`, quitando "Watched "/"Has visto "). Guarda fecha y hora (`time`). Debe poder reimportarse sin
   duplicar.
2. **Automático con Google Drive** (opcional, solo si el usuario sigue usando la app oficial de YouTube Music). En
   Takeout: destino "Añadir a Drive" y "Exportar cada 2 meses" (dura 1 año, 6 exportaciones; luego hay que volver a
   programarlo). Surco se conecta a Drive con OAuth, detecta el `.zip` nuevo en la carpeta "Takeout", lo baja e
   importa como en el punto 1. El permiso de solo lectura de Drive es "restringido" para apps públicas; para uso
   personal con la cuenta propia como usuario de prueba funciona.
3. **Historial propio de Surco** (lo mejor a largo plazo). Registrar cada reproducción, skip (cuánto se escuchó),
   repetición y "me gusta". Es más rico que Takeout (que no trae skips) y hace innecesario el punto 2 si se escucha
   desde Surco.

Descartado: la Data Portability API oficial de Google (hasta donde se sabe solo está disponible en la Unión Europea;
verificar antes de descartarla del todo) y leer el historial con la sesión por la API interna de YouTube (solo da lo
reciente, se rompe seguido y va contra los términos de YouTube).

### Pedidos ya resueltos (2.0.1)

- **Etiqueta "Opus · Baja" injusta.** `QualityClassifier` (`core/domain/.../model/AudioQuality.kt`) usa los mismos
  umbrales para todo (<160 kbps Baja, 160–255 Estándar, ≥256 Alta), pensados para MP3. YouTube gratis da Opus de
  ~128–160 kbps con VBR (promedio real 110–140), que suena como un MP3 de 256 o mejor, así que casi todo sale "Baja".
  Propuesta: umbrales por códec; para Opus, ≥128 kbps = Alta y 96–127 = Estándar. Solo cambia la etiqueta, no el
  audio. Sí es baja de verdad cuando entra un plan de respaldo con Opus de 50–70 kbps o con ahorro de datos.
- **Pulir el filtro de "solo música".** En las recomendaciones salió "cindys Florida LLC", que es un comercial o
  anuncio. Ideas: reconocer nombres de empresa en el título o canal (LLC, Inc, Corp, S.A. de C.V., Ltd, "official
  store", "commercial", "anuncio", "promo", "spot", "advert"); exigir algo de señal musical a los "relacionados" de
  YouTube (canal "- Topic", VEVO, que también aparezca en la búsqueda de música), o descartar los de muy pocas
  vistas. Va en `Recommendable` (`engine/recommender/.../SongIdentity.kt`) y `NewPipeRelatedTracks.kt`; agregar el
  caso a `OnlineCandidatesTest`.

### Por probar de la 2.0.2 en el teléfono

- Que "Reportar un problema" abra Gmail con los adjuntos y llegue a thomasbaker93846@gmail.com.
- "Sin conexión": que se bajen solas las 50 más escuchadas con Wi-Fi.
- Con la Sonora vieja desinstalada, que no aparezca una segunda tarjeta de música.

## CI en verde (22/12/2026)

El CI fallaba en todas las corridas desde que se revisa `experimental/ui`. Al detenerse en el primer error, los pasos
siguientes no corrían y había más de un problema:

- **Compilación:** faltaba la suma de `aapt2-9.5.3-16666295-linux.jar` (solo estaba la de Windows). Agregada; es la que
  publica Google. Pasará otra vez al subir AGP desde Windows: ver el README, "Las dependencias se verifican".
- **gitleaks:** 4 falsas alarmas del historial, revisadas y anotadas una por una en `.gitleaksignore`.
- **osv-scanner, cargo audit y cargo deny:** `serde_json` (RUSTSEC-2026-0649, 0650 y 0659) y `rustix`
  (RUSTSEC-2026-0486), más `serde` 1.0.229 retirado. Corregido en `Cargo.lock`, sin excepciones nuevas.

Corridos en Linux con los mismos comandos del CI: 960 pruebas de Kotlin (7 saltadas) y 23 de Rust, sin fallos.
A veces Maven Central contesta 429 ("Too Many Requests") y la corrida falla sin culpa del código: se repite.

## Doble firma preparada, sin activar (23/12/2026)

GitHub avisa (CWE-327) que Ed25519 no resistiría una computadora cuántica. La app ya sabe exigir una segunda firma ML-DSA
en la política de fuentes y en los modelos de IA (ADR 0044). Mientras `sourcePolicyMlDsaKeySha256` esté vacío, todo
funciona como antes. Falta que el dueño cree la llave y vuelva a firmar los modelos, en el orden de
`tools/politica-fuentes/README.md`, y probar en un teléfono la descarga de un modelo.

## Notas del entorno

En la PC donde se hizo esto (Windows, sin Rust ni NDK) fallan 7 de 451 pruebas, y no es por el código:

- **5 de `NativeEngineTest`.** No hay motor nativo para Windows.
- **2 de `EncryptedSettingsTest`.** Windows no deja renombrar el archivo temporal de DataStore.

Detekt marca 2 líneas largas en `RustTasks.kt` solo ahí, por el parche local que esa PC aplica para compilar sin Rust.
En Linux, WSL o la nube no deberían aparecer.
