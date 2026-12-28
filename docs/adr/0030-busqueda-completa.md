# ADR 0030: búsqueda completa (álbumes y artistas en línea, listas con la canción, sin audios cortos)

Estado: aceptada (versión 1.9.0, sin publicar).

## Contexto

Al buscar un artista, solo "Todo" y "En línea" mostraban resultados de internet. Las pestañas Álbumes, Artistas y
Listas solo mostraban lo del teléfono, y la búsqueda en línea traía solo canciones. Además aparecían audios cortos
(notas de voz, avances, Shorts). El dueño pidió:
- que cada pestaña tenga resultados;
- que Listas muestre las listas que contienen la canción, con la canción debajo;
- poder abrir un álbum en línea con todas sus canciones y guardarlo en Listas o descargarlo.

## Decisión

- **`OnlineBrowser`** (dominio), implementado con NewPipe en `YouTubeMusicBrowser`:
  - álbumes con `MUSIC_ALBUMS`;
  - artistas con `MUSIC_ARTISTS`;
  - las canciones de un álbum con `PlaylistInfo`, como `LinkPlaylistReader`.
  
  Si YouTube está apagado en los ajustes, devuelve vacío.
- **Búsqueda en línea:**
  - las canciones, los álbumes y los artistas se piden en paralelo;
  - si fallan los álbumes o los artistas, las canciones siguen apareciendo;
  - la espera bajó de 500 a 350 ms y no hace falta tocar "Buscar".
- **Pestañas:**
  - Canciones, Álbumes y Artistas juntan lo del teléfono y lo de internet;
  - "En línea" muestra solo lo de internet;
  - Listas muestra primero las listas que contienen una canción encontrada (con esa canción debajo, con sangría) y
    luego las que coinciden por nombre. Usa `PlaylistDao.playlistsContaining`.
- **`SongFilter`:** fuera lo que dura menos de 60 s y los títulos con "preview", "teaser", "snippet", "#shorts",
  "adelanto" o "avance" (como palabra completa). Una duración desconocida (0) no descarta nada. Se aplica a los
  resultados del teléfono, a los de internet y a las canciones de un álbum (salvo que el álbum quedara vacío).
- **Pantalla de álbum en línea** (como la de una lista en YouTube Music):
  - portada a todo lo ancho que se funde con el fondo;
  - título grande y "Álbum · artista · N canciones";
  - botones redondos para Guardar, Descargar y Compartir;
  - Aleatorio y un Reproducir grande.
  
  Qué hace cada acción:
  - **Guardar en Listas** crea una lista con las canciones en línea, sin descargarlas, enlazada al álbum con
    `sourceUrl`. Guardar otra vez no la duplica.
  - **Descargar álbum** guarda la lista y encola todas las descargas.
- **Diferenciador:** en Listas y en la búsqueda, una lista enlazada a internet dice "☁ En línea · N canciones".
- **Pantalla de artista en línea:** sus canciones y sus álbumes. Solo los suyos: el nombre se compara completo entre
  los artistas separados por coma, "&", "feat." y similares.

## Consecuencias

- Una búsqueda hace tres peticiones a YouTube Music en lugar de una (en paralelo, sin más espera). Desde la 3.0.2 las de
  álbumes y artistas esperan a que se deje de escribir (abajo).
- Si YouTube cambia, se rompen juntas la búsqueda de álbumes y artistas y la de canciones; se arregla subiendo NewPipe.
- Pruebas:
  - `SongFilterTest`;
  - `OnlineAlbumViewModelTest`;
  - en `SearchViewModelTest`, sin cortos y con álbumes y artistas que, si fallan, no ocultan las canciones;
  - en `RoomLibraryRepositoryTest`, las listas que contienen la canción.

## Cambios en 3.0.2 (26/12/2026)

- **Menos preguntas a YouTube Music.** Con muchas seguidas contesta 403 («Sorry…») y deja de atender a esa red un rato.
  Escribir «gimme more britney» con dos pausas cortas hacía nueve; ahora, cinco.
  - Los álbumes y artistas se piden 420 ms después que las canciones, y solo si el texto sigue igual.
  - Se recuerdan 10 minutos (`RecentAnswers`), como ya pasaba con las canciones.
  - Con un 403 o un 429, no se le pregunta más desde esa red durante 5 minutos (`SearchRest`) y contestan los demás
    catálogos. Preguntar de nuevo enseguida solo alarga el bloqueo.
- **Orden** (`SearchRelevance`): el título completo con parte del nombre del artista («gimme more britney», «one more time
  britney») vale casi como el título exacto. Antes salía arriba el video de otro canal que tenía las tres palabras en el
  título.
- **Tu archivo primero** (`SongResult`): si una canción de internet ya está en tu biblioteca (mismo nombre y artista, hasta
  10 s de diferencia), en su lugar sale la tuya y suena tu archivo. La pestaña «En línea» sigue siendo solo de internet.
- **Biblioteca**: se comparan todas las coincidencias (hasta 500) y luego se recorta. Antes se tomaban las primeras 50 por
  orden alfabético, y con muchas que empiezan igual podía faltar la que se llama exactamente así («You»).
- **Al volver** de un álbum o de un artista, la lista sigue donde estaba. Antes se subía sola, y si habían pasado más de 5
  segundos también se vaciaba y volvía a cargar.
