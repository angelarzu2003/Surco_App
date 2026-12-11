# ADR 0040: mejoras de la IA de recomendaciones

Estado: aceptada (experimental, encima de la 2.0.91, sin versión nueva ni commit todavía; 10 de diciembre de 2026).
Pedida por el dueño (`prompt-agente-app-ia-mejoras.md`). Amplía el ADR 0035.

## Contexto

La IA (ADR 0035) ordenaba candidatas y armaba "Descubre con IA", pero:
- se inclinaba hacia lo popular;
- no usaba los datos de audio de catálogo;
- tardaba en reaccionar a lo que saltas;
- solo servía en Inicio.

El modelo nuevo trae en `canciones.db` dos tablas más: `audio` (AcousticBrainz) e `idioma`.

## Decisión

### A. Corrección de popularidad ("rareza")

Al puntaje IA de cada candidata del mapa se le resta `alfa · log10(max(escuchas, 1))`.
- Lo mismo se aplica al orden de "Descubre con IA", a las estaciones por idioma y a "Sugerir canciones".
- Las candidatas fuera del mapa reciben la mediana de la tanda, calculada **después** de restar.
- `prueba.json` sigue sin rareza.

Medición en la PC (`probar_respaldo.py`):
- 6,654 usuarios reservados;
- hay que adivinar la siguiente canción entre los 4 millones del mapa;
- "raras" son las de menos de 1,000 escuchas.

| alfa | acierto @10 | @100 | raras @10 | raras @100 | escuchas típicas del top 10 |
|---|---|---|---|---|---|
| 0 (antes) | 18.65 % | 29.82 % | 5.73 % | 12.78 % | 225 mil |
| 0.01 | 19.43 % | 30.34 % | 9.69 % | 15.20 % | 136 mil |
| **0.02** | **19.52 %** | **30.42 %** | **11.23 %** | **16.52 %** | 71 mil |
| 0.04 | 16.65 % | 27.28 % | 11.67 % | 18.94 % | 5 mil |
| 0.08 | 3.22 % | 10.08 % | 11.01 % | 20.93 % | 369 |

**Dónde se elige:** Ajustes → Algoritmo de recomendación, en la tarjeta "Canciones menos conocidas", visible con una IA
elegida.
- "Normal" (0.02, por omisión), "Más desconocidas" (0.04) y "Sin ajuste" (0).
- Los valores salen de `manifiesto.json` (`"rareza": {"normal", "mas_desconocidas"}`). Sin esa sección, 0.02 y 0.04.
- Nada pasa de `MAX_RARITY` = 0.07: con 0.08 deja de servir.

### B. Datos de audio de catálogo (tabla `audio`)

- Lo que el teléfono no analizó, pero está en el mapa con datos de AcousticBrainz, se ordena en la radio por tempo y
  tonalidad (`IaAudioFit.features`, con confianza de tonalidad 0.5). El análisis propio siempre gana.
- **Mezclas por ánimo:** los ánimos de AcousticBrainz (fiesta, relajada, acústica, agresiva) suman o restan con el
  peso `RankWeights.mood`.
  - El peso base es 0.30, y cada brazo del bandido trae el suyo.
  - Lo del teléfono sin análisis entra si encaja al menos 0.6.
- Sin tabla `audio`, todo queda como antes.

### C. Reacción a la sesión

- La sesión se corta tras 1 h sin escuchar.
- Dos saltos del mismo artista principal antes de los 30 s lo bajan (−1) el resto de la sesión.
- Dos terminadas seguidas lo suben un poco (+0.1).
- Vale con y sin IA: Inicio, radio, "Descubre con IA" y las estaciones por idioma.

### 5.1 "Por qué te la recomiendo"

Para cada candidata del mapa se busca, entre tus canciones del historial que están en el mapa, la de salida de
`cancion.tflite` más parecida (coseno).
- Solo cuenta si el parecido es ≥ **0.5**.
- Las salidas del historial se guardan mientras el modelo esté abierto.
- Nunca se usa como motivo una canción de "No me gusta", una saltada a menudo ni una hecha con IA.
- Solo reemplaza motivos genéricos (Popular, Descubrimiento, Sesión, Hora del día); tu artista, una semilla o la
  radio se quedan.
- Si tarda más de **5 ms** por tanda, esa tanda va sin motivos.

### 5.2 Radio con canciones del mapa

**Radio de una canción:**
- Se suman las ~100 vecinas del vector de la semilla en el mapa (`SongMap.nearest`), con el motivo "Se parece a
  «semilla»".
- Solo entran las que tienen video de YouTube. La app no busca por nombre las demás: serían 100 búsquedas por radio.
- Pasan los filtros:
  - nada hecho con IA, ni de sus artistas;
  - sin otras versiones de la semilla ni repetidas (`IaKeys.version`);
  - sin lo rechazado, lo que ya tienes en el teléfono ni lo que no es canción.
- Pesan como mucho 0.6 de evidencia (lo primero de la radio de YouTube Music llega a 1), así que la radio de YouTube
  sigue mandando.
- Sale aunque internet no responda para la semilla.

**Radio de un artista:** un botón **"Radio"** junto a "Reproducir" en la página del artista. Esa pantalla no tenía
menú propio, así que el botón va junto al que ya existía.
- **Semillas:** sus 5 canciones más escuchadas del mapa (`clave_artista_principal`, índice `i_base`; ~66 ms en la PC).
  Van al final del historial de la torre con escalón 10, por su fila: muchas no traen video de YouTube.
- **Candidatas:**
  - las vecinas del promedio de sus direcciones;
  - lo que internet da para el artista;
  - lo de sus artistas parecidos (ListenBrainz).
- **Orden:** puntaje de siempre con la IA. Después, `IaStations.artistShare`: sus canciones van en los lugares 1, 4,
  7… (como mucho 1 de cada 3). Si se acaban las de otros, la radio termina ahí.
- Sin IA, la radio se arma con lo de internet, con la misma regla.

La radio ya pedía tandas nuevas con el historial actualizado (`InfiniteMix`): cada salto o canción terminada entra en
la siguiente, sin nada nuevo.

### 5.3 "Sugerir canciones" en una playlist

Está en el menú ⋮ de la playlist, solo con una IA elegida.
- **Historial:** las canciones de la playlist en su orden (las últimas 200 se buscan; la torre usa las últimas 50 que
  están en el mapa), con escalón 10 entre todas. No se usa el historial de escuchas.
- **Candidatas:** las vecinas del promedio de sus direcciones.
  - Las de internet no se suman: sin historial de escuchas no hay una semilla clara, y el mapa ya da 60 vecinas.
- **Sin:**
  - lo que ya está en la lista ni otras versiones de ello;
  - lo hecho con IA;
  - lo rechazado.
- Lleva la rareza elegida.
- **Muestra 20** en una hoja, con su motivo (5.1 contra las canciones de la lista).
  - Tocar una la pone a sonar.
  - "+" la agrega a la lista con el mismo `addTracks` de "Guardar en lista"; "Agregar todas" agrega las que falten.
- Con menos de 3 canciones de la lista en el mapa, dice que no hay suficientes datos.

### 5.4 Estaciones por idioma

Son chips en Inicio, detrás de los estados de ánimo: "Japonés", "Español"… y **"+ Idioma"**.
- **Los de tu historial:** idiomas con ≥ 10 % de tus canciones del mapa de los últimos 90 días, hasta 4.
- **Los tuyos:** en "+ Idioma" se marcan otros de la lista completa; se guardan en los ajustes cifrados
  (`RecommendationSettings.languages`).
- **Nombres:** con `java.util.Locale`. Si no conoce el código, se muestra el código.
- **Cada estación:**
  - la torre del usuario (con tu historial normal) más el mapa filtrado por un `BitSet` de las filas del idioma
    (`SELECT fila FROM idioma WHERE idioma = ?`);
  - busca cerca de tus canciones en ese idioma si hay 3 o más; si no, cerca de tu historial;
  - sin instrumentales (`voz` < 30), sin lo ya escuchado, como mucho 2 por artista, con rareza;
  - el motivo es la canción parecida (5.1) o "Descubre con IA".
- Sin tabla `idioma` (modelo viejo) o sin IA, no hay chips de idioma.

**Tiempos en la PC** (`canciones.db` del 10/12):
- filas de español: 48 ms;
- filas de inglés (3.1 millones): 1.4 s, la primera vez; quedan guardadas mientras el modelo esté abierto;
- todos los idiomas, para "+ Idioma": 228 ms.

## Consecuencias

- **Sin pantallas ni dependencias nuevas.** Hay dos piezas de UI que antes no existían:
  - el botón "Radio" en la página del artista;
  - la hoja de sugerencias de la playlist, que reutiliza `SonoraSheet` y `TrackRow`.
- **Archivos clave:**
  - `IaEngine` (`near`, `rank`, `languages`, `station`);
  - `SongMap.nearest` (filtro por filas);
  - `SqliteSongIndex` (`artistTop`, `languageRows`, `languages`);
  - `IaScorer` (`near`, `artistTop`, `languages`, `allLanguages`, `station`);
  - `IaStations` (reglas puras);
  - `DefaultRecommender` (`radio`, `artistRadio`, `playlistSuggestions`, `languageStations`, `languageMix`).
- **Pruebas JVM:**
  - `IaImprovementsTest.kt`: rareza, motivo, sesión, audio, vecinas, idioma, 1 de 3, playlist y escalón 10;
  - `DefaultRecommenderTest`: radio con el mapa, radio de artista, sugerencias y estaciones;
  - `PlaylistDetailViewModelTest`.
- **Falta en el Vivo con el modelo nuevo:**
  - que `IaSelfTest` pase todos los casos;
  - el tiempo y la RAM con el mapa completo: "Descubre con IA", la radio (recorrer el mapa por cada radio) y una
    estación de inglés (la primera lectura de filas);
  - anotarlo aquí.
