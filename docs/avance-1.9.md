# Avance de Sonora 1.9 (para retomar si se pierde el contexto)

Plan completo: `docs/plan-1.9.md`. **Rama de trabajo: `experimental/ui`** (local, sin subir) en `F:\App_Musica`; `main` no se toca. **No publicar nada**: el dueño prueba
primero "Sonora Exp" (variante `experimental`) en su teléfono.

Última actualización: 3 nov 2026.

## Reglas de trabajo

- Todo lo que se le dice al usuario, en **español**.
- Carpeta compartida con otras sesiones: `git add` solo con rutas explícitas; nunca `git add -A` ni `git clean`.
- Un commit local por fase. Antes de cada commit: `./gradlew ktlintFormat` y luego `ktlintCheck detekt testDebugUnitTest :app:lintDebug --continue`.
- Entorno (Git Bash):
  - `export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"`;
  - SDK en `F:\Android`, `adb` en `/f/Android/platform-tools`, emulador `Pixel_8`.
- Los scripts Python largos se escriben con Write en la carpeta de borrador: los heredocs de bash largos fallan.
- Detekt no admite `@Suppress` nuevos salvo el patrón de la casa en los `catch`.

## Estado por fase

| Fase | Estado | Commit |
|---|---|---|
| 0. Carpeta Sonora (datos que sobreviven) | ✅ hecha | `6bb2016` |
| 1. Búsqueda | ✅ hecha (ADR 0030) | ver `git log` |
| 2. Selecciones rápidas | ✅ hecha (ADR 0031) | ver `git log` |
| 3. Acceso rápido | ✅ hecha (ADR 0031, base de datos v11) | ver `git log` |
| 4. Reproductor y lista | ✅ hecha (ADR 0032) | ver `git log` |
| 5. Pruebas en emulador + APK Sonora Exp | ✅ hecha | `app/release/Sonora-Exp-1.9.0.apk` |
| + Mejoras de la nube (c203220) | ✅ unidas en `experimental/ui` | `a9cda1d` |

### Fase 0: hecha (ADR 0029)

- `core/data/.../backup/SonoraDataFolder.kt`: la carpeta `Sonora/` (o `Sonora Exp/`).
  - `datos/sonora-datos.json` (v2), `anteriores/` y `Descargas/`.
  - Guardado automático; no escribe hasta `restoreOffered`.
- Primer arranque (`app/.../ui/RestoreOffer.kt`): permiso de archivos → música → "Usar datos de usuario guardados" →
  pregunta de descargas.
- Descargas en `Sonora/Descargas`, sin cifrar (`DownloadFiles`, `DownloadWorker`).
- Ajustes → Tus datos → Carpeta Sonora (`feature/settings/.../DataFolderViewModel.kt`).
- Pruebas: `SonoraDataFolderTest` y `FirstRunViewModelTest`.

### Fase 1: búsqueda

Hecho:
- **Dominio:**
  - `core/domain/.../streaming/OnlineBrowser.kt` (`OnlineAlbum`, `OnlineArtist`, `OnlineAlbumDetail`);
  - `model/SongFilter.kt` (menos de 60 s, "preview", "teaser", "#shorts" y "adelanto" fuera);
  - `PlaylistHit` y `SearchResults.playlistHits`.
- **Motor:** `engine/youtube/.../YouTubeMusicBrowser.kt` (`MUSIC_ALBUMS`, `MUSIC_ARTISTS`, `PlaylistInfo`), enlazado en
  `YouTubeModule`.
- **Datos:** `PlaylistDao.playlistsContaining`; `RoomLibraryRepository.search` devuelve las listas que tienen la canción.
- **Búsqueda** (`SearchViewModel`, `SearchScreen`):
  - espera de 350 ms en línea;
  - álbumes y artistas en paralelo con las canciones;
  - filtro de cortos;
  - cada pestaña junta lo del teléfono y lo de internet;
  - "Listas" muestra la lista y, debajo, la canción.
- **Pantallas nuevas:**
  - `OnlineAlbumScreen`/`ViewModel`: estilo `album-playlist.jpg`; Guardar en Listas (lista con `sourceUrl`, sin
    descargar), Descargar álbum, Compartir, Aleatorio y Reproducir;
  - `OnlineArtistScreen`/`ViewModel`.
- **Navegación:** `SearchNavigation.kt` (`OnlineNavigation`, `navigateToOnlineAlbum` y `navigateToOnlineArtist`), conectada
  en `app/.../SonoraAppUi.kt`.
- **Pruebas:** `SongFilterTest`, `OnlineAlbumViewModelTest`, `SearchViewModelTest` (dos nuevas) y
  `RoomLibraryRepositoryTest` (listas). En total 468 pruebas, todas pasan.

También: las listas con `sourceUrl` dicen "☁ En línea · N canciones" (`playlistSubtitle` en `core/ui/format`).

Nota: `CrashReportsTest` falla a veces en la corrida completa y pasa sola. Ya pasaba antes y no tiene relación con la 1.9.

### Fases 2 y 3: hechas (ADR 0031)

- **Selecciones rápidas** (`feature/home/.../HomeScreen.kt`, `QuickPicks`):
  - columnas al 88 % del ancho;
  - al deslizar se acomoda columna por columna;
  - hasta 20 canciones;
  - `TrackRow(showSource = false)`.
- **Acceso rápido:**
  - interfaz y ViewModel en `feature/home/.../QuickAccessViewModel.kt` (`QuickAccessSection`);
  - orden en `core/domain/.../model/QuickAccess.kt` (`QuickAccessRanking`);
  - repositorio en `core/data/.../library/RoomQuickAccessRepository.kt`;
  - acceso a la base en `QuickAccessDao` y la tabla `quick_access_pins` (versión 11).
  
  La navegación por tipo (lista, álbum, artista o Me gusta) está en `app/.../SonoraAppUi.kt`.

### Fase 4: hecha (ADR 0032)

- `feature/player/.../PlayerQueuePanel.kt`: `SeekLine` (línea sin círculo), `QueueGrip` (rayita) y `ExpandedQueue` (lista
  abierta con Guardar, Descargar y filtros).
- `QueueViewModel.kt`: filtros Todo, Música conocida y Por descubrir; `LibraryRepository.playedAmong`.
- `QueueSheet.kt`: `QueueList` reutilizable.
- `FullPlayer.kt`:
  - `SharedTransitionLayout`: la portada se encoge arriba a la izquierda;
  - título y artista en chico;
  - botón "Letra" con texto.

### Fase 5: pruebas en emulador y APK (siguiente)

1. Compilar la variante `benchmark`, instalarla en el emulador `Pixel_8` y recorrer:
   - el primer arranque (permiso de archivos, datos guardados y pregunta de descargas);
   - la búsqueda "joji" en todas las pestañas;
   - un álbum en línea;
   - Inicio;
   - el reproductor y la lista.
2. Probar reinstalar: debe aparecer "Usar datos de usuario guardados".
3. APK `experimental` firmado: `app/release/Sonora-Exp-1.9.0.apk`. Comprobar la firma con `tools/comprobar_apk.py`.
4. Dejar el emulador abierto. **No publicar.**

## Ramas (4 nov 2026)

- **`experimental/ui` (local, sin subir)**: aquí va todo. Es la del GitHub `origin/experimental/ui` (1.7.0) avanzada hasta:
  - la 1.8.7 (`202e9fd`);
  - las fases 0–4 de la 1.9;
  - "Check" (`21b7fb3`, arreglos de la fase 5);
  - la unión con las mejoras de la nube (`a9cda1d`).
- **`mejoras-1-8` (local)**: se quedó en `21b7fb3` (sin la unión). En GitHub, `origin/mejoras-1-8` tiene `c203220`, la
  versión de la nube, que partía de la 1.8.6.
- **`main`**: no se tocó (sigue en la 1.7.1 en GitHub).
- **Unión con la nube** (detalle en el mensaje de `a9cda1d`):
  - El código de la nube no compilaba tal cual: textos movidos de módulo en la 1.8.7 y el menú "Borrar lista" partido.
  - Tampoco pasaba detekt: `TrackActions` con 16 funciones, `onCreate` largo y números sueltos.
  - Todo quedó arreglado: 483 pruebas, ktlint, detekt y lint OK.

## Fase 5: hecha

- **Emulador `Pixel_8`, Sonora Exp 1.9.0** (R8, firmada con CLAVE-SONORA):
  - primer arranque;
  - "Usar datos de usuario guardados" tras desinstalar y reinstalar: recuperó Me gusta, listas e historial;
  - búsqueda "joji" (álbumes y artistas en línea);
  - álbum en línea (Guardar);
  - Selecciones rápidas (desliza por columnas);
  - Acceso rápido;
  - reproductor y lista (portada que se encoge, filtros);
  - mix infinito.
- **Arreglos de la prueba:**
  - título "Album – " limpiado;
  - mensaje del filtro vacío;
  - `sourceUrl` de las listas en el respaldo.
- **Pendiente para otra versión:**
  - los gustos de "Dinos qué te gusta" no van en la carpeta Sonora (se vuelven a preguntar tras reinstalar);
  - "Reproduciendo de <origen>" en la lista.
- **No se publicó nada.**

## 1.9.1 (4 nov 2026, rama `experimental/ui`)

- **Unión:** los arreglos de YouTube de la nube (82de612 y eff06db; la nube llamó 1.9.2 al último). La versión queda en
  **1.9.1 (191)** por pedido del dueño. `YouTubeRequestDataSource` se movió a `:engine:video`.
- **Canciones de YouTube que no sonaban desde Inicio** (Mix, Selecciones rápidas, Acceso rápido):
  - Explorar solo usa Audius y Jamendo, por eso ahí sí sonaban.
  - Causa: las direcciones del plan C (cliente iPhone, InnerTube) ya no sirven sin poToken; YouTube responde 403 al pedir
    el audio. Con la "petición cubierta" de la nube el plan C (0.3 s) le ganaba a NewPipe (1–3 s, ahora hace dos
    consultas): todas las canciones daban 403 y a las 3 se detenía.
  - Arreglo: `PlayableCheck.ensurePlayable`. Los planes B (servicio propio) y C piden el audio como el reproductor
    (rango abierto) antes de ofrecerlo; si YouTube lo rechaza, el plan cuenta como fallo y gana NewPipe (visionOS).
  - Herramienta: `LiveStreamAccessTest` (`-Psonora.liveStream=<ids>`) muestra qué responde YouTube a cada forma de
    pedir el audio.
- **Sin controles de música en notificaciones al cerrar la app:**
  - Causa: Sonora Exp nunca pidió POST_NOTIFICATIONS. En Android puro los controles salen igual, pero en Vivo y otros
    no.
  - Arreglo: el paso `AskNotifications` al final del primer arranque (una vez, ajuste `notificationsAsked`). También
    aparece en instalaciones que ya pasaron el primer arranque.
- **Pendientes resueltos (mismo día):**
  - **Recomendaciones sin videos que no son música:** `Recommendable` revisa título y canal (entrevistas, reacciones,
    programas de TV, reseñas) y el tope baja a 10 minutos.
  - **Acceso rápido:** un artista entra solo con 2 canciones distintas escuchadas, así que un canal que subió un solo
    video ya no aparece.
  - **Gustos ("Dinos qué te gusta") en la carpeta Sonora:** `tastes` en `sonora-datos.json`. Se recuperan al
    reinstalar y no se vuelven a preguntar.
  - **"Reproduciendo de <origen>":** parámetro `from` en `TrackActions.play`/`playRemote`/`playRecommended` y en
    `PlaybackController.play`.
    - Se guarda en los metadatos de la lista de Media3, así que sobrevive a cerrar la app.
    - Se usa en álbum en línea, artista en línea, lista, Selecciones rápidas y mixes.
  - **`CrashReportsTest` determinista:** llama directo al manejador. Fallaba según cómo el entorno de pruebas manejara
    los hilos.
- **Videos (cloud 1.9.2):** comprobados desde la computadora; las direcciones visionOS de video responden 206.

## 1.9.7 (4 nov 2026): unión con `origin/experimental/ui`

El dueño subió desde la nube 1.9.3–1.9.7 a `origin/experimental/ui`. Partían de la 1.9.2 de la nube, sin la 1.8.7 ni
las fases de la 1.9 locales. **Regla del dueño: la rama experimental de GitHub es la que más se modificó; en los
conflictos gana su versión.**

- **Tomado de GitHub:**
  - un plan de streaming a la vez, sin la carrera, y no repetir el plan que falló;
  - precarga de las URLs de Inicio;
  - deslizar la portada a la izquierda pasa a la siguiente;
  - el widget "Sonora Exp";
  - la cola que sube siguiendo al dedo (`QueuePanel`);
  - versión 1.9.7 (197).
- **Se conserva de lo local** (sin chocar con lo anterior):
  - Dentro de `QueuePanel`, `QueueList` (`QueueList.kt`) trae "Reproduciendo de…", Guardar, Descargar lo que falta,
    el mix infinito, los filtros Todo / Música conocida / Por descubrir y `QueueRows` (la lista, con `nestedScroll`
    para cerrar el panel).
  - La rayita de abajo del reproductor solo se toca; deslizar hacia arriba lo maneja `verticalSwipes` de la 1.9.7.
  - La animación compartida de la portada (fase 4) se quitó: la reemplaza el panel que sigue al dedo.
  - Siguen la comprobación de audio de los planes B y C (`PlayableCheck`) y lo demás de la 1.9.1.
- `FullPlayer` recibe `queueTracks: QueueViewModel` (como `mixer`) para poder probarlo sin Hilt.
