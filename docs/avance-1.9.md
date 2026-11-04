# Avance de Sonora 1.9 (para retomar si se pierde el contexto)

Plan completo: `docs/plan-1.9.md`. Rama: `mejoras-1-8` en `F:\App_Musica`. **No publicar nada**: el dueño prueba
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
| 2. Selecciones rápidas | ⏳ pendiente | — |
| 3. Acceso rápido | ⏳ pendiente | — |
| 4. Reproductor y lista | ⏳ pendiente | — |
| 5. Pruebas en emulador + APK Sonora Exp | ⏳ pendiente | — |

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

### Fase 2: Selecciones rápidas (siguiente)

`feature/home/.../HomeScreen.kt` ya tiene `QuickPicks`, un `LazyHorizontalGrid` de 4 filas. Falta:
- título "Selecciones rápidas";
- la duración en cada fila (artista · 3:30);
- columna al ~88 % del ancho para que se asome la siguiente;
- avanzar de columna en columna al deslizar;
- hasta 20 canciones.

### Fases 3–5

Ver `docs/plan-1.9.md`.
