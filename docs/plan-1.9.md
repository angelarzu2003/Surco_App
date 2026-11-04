# Plan de Sonora 1.9: datos que sobreviven, búsqueda completa e interfaz estilo YouTube Music

Escrito el 3 de noviembre de 2026 sobre la 1.8.7 (rama `mejoras-1-8`). Pensado para que cualquier persona o IA pueda
continuarlo: cada fase dice qué archivos tocar, cómo y cómo probarlo. **No se publica nada** hasta que el dueño pruebe
"Sonora Exp" en su teléfono.

Referencias visuales del dueño: `C:\Users\angel\Downloads\musica\demostracion.mp4` (YouTube Music en su teléfono) y
`album-playlist.jpg` (pantalla de una lista). Sin audio: solo importa cómo se ve.

## Reglas que no se rompen

- Todo texto visible en **español** (y su traducción en `values-en`). Comentarios en español, como el resto del código.
- `ktlintCheck detekt testDebugUnitTest :app:lintDebug` sin errores. Detekt no se silencia con `@Suppress` nuevos ni
  baselines (ver `docs/guia-completa.md`).
- YouTube y las fuentes que ya funcionan **no se modifican** sin comprobar que sigan funcionando.
- Las funciones nuevas se prueban en la variante `benchmark` (R8) en el emulador antes de entregar un APK.
- Para el teléfono del dueño se entrega la variante **`experimental`** ("Sonora Exp", `dev.angel.sonora.experimental`):
  se instala junto a la estable y se desinstala sin tocarla. Un "downgrade" encima de la estable no es posible en
  Android sin desinstalar (y desinstalar borra los datos).
- Cada fase termina en un commit local en `mejoras-1-8` con un ADR corto en `docs/adr/` (0029 en adelante).

---

## Fase 0. Datos de usuario que sobreviven a reinstalar o desinstalar

**Decisiones del dueño:** pedir "Acceso a todos los archivos"; que el usuario elija al primer arranque si las canciones
descargadas van también a esa carpeta.

### Carpeta
- Android 11+: `Environment.getExternalStorageDirectory()/Sonora/` con `MANAGE_EXTERNAL_STORAGE`
  (`Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`, `Environment.isExternalStorageManager()`).
- Android 8–10: la misma ruta con `READ/WRITE_EXTERNAL_STORAGE` (ya declarado con `maxSdkVersion=28` para escribir;
  ampliar a 29 y `requestLegacyExternalStorage="true"` para Android 10).
- La variante experimental usa `Sonora Exp/` para no tocar los datos de la estable.
- Estructura:
  - `Sonora/datos/sonora-datos.json`: los datos actuales.
  - `Sonora/datos/anteriores/sonora-datos-<fecha>.json`: las 3 copias anteriores.
  - `Sonora/Descargas/`: las canciones descargadas, solo si el usuario lo eligió.

### Qué se guarda (`sonora-datos.json`, `version: 2`)
Se extiende el formato de `FileLibraryBackup` (`BackupFile`), compatible con las copias viejas:
- `likes`, `playlists` (ya existen), con `sourceUrl` y si es una lista guardada en línea sin descargar.
- `history`: las últimas 5 000 escuchas (canción, fecha, cuánto se escuchó) para que el recomendador no empiece de cero.
- `settings`: los ajustes que no son secretos (tema, calidad, Modo Eco, opciones de video…). **Nunca** claves ni tokens.
- `videoHistory`, `quickAccessPins`, `trackEdits` (nombres editados a mano), `savedAt`, `appVersion`.

### Cuándo se guarda (`UserDataStore`, en `:core:data`)
- Tras cada cambio de Me gusta, listas, ajustes o fijados, con espera de 5 s (agrupa cambios seguidos).
- Al pasar la app a segundo plano (`ProcessLifecycleOwner`) y una vez al día (WorkManager, como `AutoBackupWorker`).
- Escritura segura: se escribe `sonora-datos.json.tmp`, se sincroniza y se renombra. Antes, la copia actual pasa a
  `anteriores/` y se conservan 3.
- Sin permiso todavía: no hace nada (no falla).

### Primer arranque (`FirstRun` en `app/.../ui/RestoreOffer.kt`)
Orden nuevo:
1. Pantalla que explica el permiso → abre el ajuste de "Acceso a todos los archivos".
2. Si la app está vacía (sin Me gusta ni listas) y existe `Sonora/datos/sonora-datos.json`, aparece un cuadro con el
   estilo de `UpdateDialog`:
   - **Usar datos de usuario guardados**
   - "234 Me gusta · 12 listas · guardado el 3 nov 2026"
   - [Usar datos existentes] [No, iniciar desde 0]
   - "No" renombra la carpeta `datos` a `datos-<fecha>` (no borra) y empieza limpio.
3. Pregunta de descargas (una vez): "¿Guardar las canciones descargadas en la carpeta Sonora?" Sí: sobreviven a
   reinstalar, visibles, sin cifrar. No: privadas y cifradas, se pierden al desinstalar. Se cambia en Ajustes → Tus datos.
4. El permiso de música (`READ_MEDIA_AUDIO`) sigue como hoy.

Si el usuario niega el permiso de archivos, todo sigue funcionando como en la 1.8.7 (respaldo manual de ADR 0026).

### Descargas en la carpeta Sonora
- `engine/streaming/.../download/DownloadFiles.kt` decide la ruta. Con la opción activa:
  `Sonora/Descargas/<Artista> - <Título>.<ext>`, sin cifrar.
- Al restaurar datos, las descargas que existen en esa carpeta se vuelven a enlazar por su nombre o por título y
  artista.

### Pruebas
- Unidad: formato v2 (lee las copias v1), rotación de copias, escritura segura y "desde 0" sin borrar.
- Emulador:
  1. Instalar, crear Me gusta y listas.
  2. Desinstalar y reinstalar.
  3. Debe aparecer el cuadro, y "Usar datos existentes" debe recuperar todo.

---

## Fase 1. Búsqueda

Archivos: `feature/search/*`, `engine/youtube/NewPipeProvider.kt` (búsqueda), dominio `OnlineSearchResults`.

1. **Mientras escribes:** ya hay espera de 150 ms (local) y 500 ms (en línea). Bajar en línea a 350 ms y no exigir
   tocar "Buscar".
2. **Sin audios cortos:** se filtran canciones de menos de 60 s, y títulos con "preview", "teaser", "snippet" o
   "#shorts". Se aplica a resultados locales y en línea (un filtro en el dominio, probado).
3. **Cada pestaña con resultados del teléfono y en línea:**
   - **Canciones:** locales + en línea (filtradas).
   - **Álbumes:** locales + YouTube Music (`YoutubeSearchQueryHandlerFactory.MUSIC_ALBUMS`). Un álbum en línea abre
     `OnlineAlbumScreen`, que lee las canciones con `PlaylistInfo` (como `LinkPlaylistReader`).
   - **Artistas:** locales + YouTube Music (`MUSIC_ARTISTS`). Su página tiene canciones populares y álbumes.
   - **Listas:** solo las tuyas con al menos una canción que coincida. Cada lista muestra debajo la o las canciones
     que coinciden. Si no hay, la pestaña queda vacía, sin mensaje de error.
   - **En línea:** como hoy.
4. **Pantalla de álbum o lista** (como `album-playlist.jpg`):
   - portada grande con degradado;
   - título y datos;
   - botones redondos: guardar/sincronizar, editar, compartir;
   - Aleatorio y un Reproducir grande;
   - "Añadir una canción";
   - canciones y "Sugerencias" al final.

   En un álbum en línea:
   - **"Guardar en Listas"** crea una lista con sus canciones en línea, sin descargar, marcada con un ícono de nube.
   - **"Descargar álbum"** encola todas las descargas y crea la lista.

Pruebas: filtro de cortos, filtrado de listas por coincidencia y el lector de álbumes (con un JSON de ejemplo). En el
emulador, buscar "joji" y recorrer todas las pestañas.

---

## Fase 2. Inicio → "Selecciones rápidas"

- Fuente: `recommendations.forYou` (en línea, ADR 0023). Sin red, las del teléfono, como hoy.
- Diseño: `LazyHorizontalGrid` de 4 filas. Cada columna ocupa ~88 % del ancho, para que se asome la siguiente.
- Cada fila: portada 48 dp, título, artista · duración y menú ⋮.
- Arriba a la derecha, "Reproducir todo". Deslizar a la derecha muestra más columnas (hasta 20 canciones).

## Fase 3. Inicio → "Acceso rápido"

Lo que hace YouTube Music (visto en el video):
- Cuadrícula de **3×3 portadas por página** y **puntos** de página.
- Lo fijado lleva una chincheta, y lo escuchado a medias una barrita roja.
- El nombre va abajo de la portada.

Implementación:
- Elementos: tus listas, álbumes, mixes de artistas, "Me gusta" y radios.
- Orden:
  - primero lo **fijado** (mantener presionado → "Fijar en Acceso rápido" / "Quitar");
  - luego por **frecencia**: suma de escuchas con peso que decae a la mitad cada 7 días.
- Datos: una tabla nueva `quick_access_pins` (Room, migración automática) y las escuchas que ya existen
  (`play_events`, con el contexto de dónde se reprodujo: lista, álbum o mix). Si falta el contexto, se agrega una
  columna opcional `contextKey`.
- `HorizontalPager` con páginas de 9 e indicador de puntos. Máximo 27 elementos.

---

## Fase 4. Reproductor y lista de reproducción

Archivos: `feature/player/FullPlayer.kt`, `QueueSheet.kt`, `PlayerViewModel.kt`.

- **Pantalla:**
  - portada grande con esquinas redondeadas, minimalista;
  - debajo, el título en chico (`titleMedium`) y, pegado debajo, el artista (`bodyMedium`, color secundario);
  - botón **"Letra"** (abre la vista de letra que ya existe).
- **Línea de avance:** sin círculo. Una línea de 3 dp que se llena hacia la derecha. Se puede tocar y arrastrar
  (zona táctil invisible de 24 dp) y muestra los tiempos debajo.
- **Botones:** Aleatorio · Anterior · Pausa/Reproducir · Siguiente · Repetir (con 3 estados: no, todo, una).
- **Rayita inferior:** al arrastrarla hacia arriba, la portada se encoge con animación compartida
  (`SharedTransitionLayout`) a la esquina superior izquierda junto al título, y aparece la lista completa:
  - encabezado "Reproduciendo de <origen>";
  - filtros **Todo / Música conocida / Música por descubrir**: conocida es lo que ya escuchaste o tienes; por
    descubrir, lo que nunca sonó;
  - filas con asa para reordenar (respetando `LocalReorderLocked`).
- **Origen en línea** (álbum, lista o mix):
  - **"Guardar"** guarda sin descargar, con ícono de nube en Listas;
  - **"Descargar"** descarga todo, con ícono de descarga.
- **Mixes:** siguen con canciones relacionadas (`RelatedTracksSource`).

---

## Fase 5. Pruebas y entrega (sin publicar)

1. Puerta de calidad completa: `ktlintCheck detekt testDebugUnitTest :app:lintDebug`.
2. Variante `benchmark` en el emulador:
   - recorrer Inicio, búsqueda, álbum, reproductor y lista;
   - medir que no haya tirones al desplazarse;
   - probar reinstalar y recuperar los datos.
3. APK `experimental` firmado con CLAVE-SONORA: `app/release/Sonora-Exp-1.9.0.apk`. Se comprueba la firma con
   `tools/comprobar_apk.py` usando el paquete `.experimental`.
4. Dejar el emulador abierto con la app instalada para que el dueño la pruebe.
5. **No** usar `tools/publicar.sh` hasta que el dueño lo pida.
