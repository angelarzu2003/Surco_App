# Seguimiento de Surco Exp (rama `experimental/ui`)

Estado al 5 de noviembre de 2026. Sirve para seguir el trabajo en otra PC o en la nube sin repetir nada.

## Lo esencial

- **La app ahora se llama Surco** (desde la 2.0). El paquete sigue siendo `dev.angel.sonora(.experimental)` a propósito:
  cambiarlo haría otra app distinta y se perderían las actualizaciones y los datos.
- **Solo se trabaja en la experimental**: paquete `dev.angel.sonora.experimental`, nombre "Surco Exp", versión
  `2.0.0-exp` (versionCode 200). La estable (`dev.angel.sonora`, 1.9.2, ramas `main` y `mejoras-1-8`) **no se toca**.
- Todo se sube a **`experimental/ui`**. La rama `sonora-exp` es una copia vieja de lo mismo y se puede borrar.
- La 2.0 todavía **no se publicó** en Releases: el usuario la prueba y avisa cuándo pasarla a la estable.
- **Secretos**: `keystore.properties`, `secrets.properties`, el `.jks` y las llaves nunca van a git ni a chats ni a
  enlaces. Se copian a mano a la raíz del proyecto desde `CLAVE-SONORA` (la huella de la firma es `20546b8c…31d8`).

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

## Pendiente

### Rama de respaldo

Ya está todo traído (1.9.9). `respaldo-experimental-local` queda solo como referencia.

### Opcional (Lint)

- 82 textos deberían usar plurales. Hay que cambiar cada llamada a `pluralStringResource`.
- Hay librerías con versión nueva. Hay que probar bien antes de subirlas.
- Hay 5 textos sin usar. No se borraron porque probablemente regresan con la rama de respaldo.
- El aviso `ExportedService` del video es un falso positivo: los servicios de sesión multimedia deben ser exportados.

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

### Pedidos nuevos (pendientes, sin tocar código todavía)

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

## Notas del entorno

En la PC donde se hizo esto (Windows, sin Rust ni NDK) fallan 7 de 451 pruebas, y no es por el código:

- **5 de `NativeEngineTest`.** No hay motor nativo para Windows.
- **2 de `EncryptedSettingsTest`.** Windows no deja renombrar el archivo temporal de DataStore.

Detekt marca 2 líneas largas en `RustTasks.kt` solo ahí, por el parche local que esa PC aplica para compilar sin Rust.
En Linux, WSL o la nube no deberían aparecer.
