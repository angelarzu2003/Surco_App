n# Plan de desarrollo — App de música estilo YouTube Music

Oct 23, 2026 · @angel

## Resumen y visión

La propuesta es una app **Android primero**, nativa en Kotlin + Rust, con la experiencia visual de YouTube Music, reproducción local y en línea, y un recomendador que aprende de cómo escuchas. Se estima en unas **34 semanas** para un equipo de 1–2 desarrolladores, en 7 fases.

Android va primero por una razón técnica: LDAC, LHDC y aptX solo existen en Android. iOS únicamente transmite AAC por Bluetooth, así que una versión para iPhone no podría ofrecer el audio de alta resolución que pides.

Los cuatro pilares del producto:

- **Reproductor completo**: biblioteca local, streaming, descargas offline, cola, listas editables con arrastrar y soltar.
- **Diseño tipo YouTube Music**: tema oscuro, mini reproductor, reproductor a pantalla completa con colores de la portada, carruseles en Inicio.
- **Recomendador propio**: analiza género, duración, tempo (BPM), tonalidad, energía y tu comportamiento (escuchas completas, saltos, likes) para proponer música similar.
- **Audio de alta fidelidad**: fuentes sin pérdida (FLAC 24-bit) para aprovechar LDAC/LHDC, y perfiles equilibrados (AAC/Opus) para ahorrar datos y batería.

## Fuentes de música y aspectos legales

Extraer audio de YouTube (scraping o descarga del stream) es viable para una app que quieras publicar dejan acceder o descargar contenido por medios distintos a los que el propio servicio autoriza.

| Fuente | Para qué sirve | Reproducción completa | Notas |
| --- | --- | --- | --- |
| Archivos del dispositivo (MediaStore) | Biblioteca offline principal | Sí | FLAC, ALAC, WAV, MP3, AAC, Opus |
| [Audius API](https://docs.audius.org/api/) | Catálogo abierto de artistas independientes | Sí (streaming) | Plan gratuito: 10 req/s y 500 000 req/mes |
| [Jamendo API](https://developer.jamendo.com/v3.0/docs) | Música Creative Commons con filtros por género, tempo y mood | Sí, y descarga según licencia | Respetar la licencia CC de cada pista |
| Last.fm API | Pistas y artistas similares, etiquetas de género | No (solo metadatos) | Base del descubrimiento |
| MusicBrainz / ListenBrainz | Metadatos, IDs, artistas similares | No | Abierto, sin costo |
| YouTube Data API v3 | Búsqueda y metadatos de videos | Solo con el reproductor oficial embebido | Sin audio en segundo plano ni descarga |
| Spotify Web API | Metadatos y gustos del usuario | No | Desde nov. 2024 las apps nuevas ya no acceden a recomendaciones ni audio features ([TechCrunch](https://techcrunch.com/2024/11/27/spotify-cuts-developer-access-to-several-of-its-recommendation-features/)) |

Cómo queda el flujo de la “búsqueda por API” que pediste:

1. El recomendador genera semillas (artistas, géneros, tempo, tonalidad) a partir de tu perfil.
2. Consulta Last.fm y ListenBrainz para obtener pistas similares.
3. Resuelve cada pista a una fuente reproducible: primero tu dispositivo, luego Audius o Jamendo, y después YouTube con el reproductor oficial.
4. Si no hay fuente con licencia, la muestra con enlace “Abrir en YouTube Music” o con el reproductor embebido oficial.

Si en el futuro quieres catálogo comercial completo (artistas de discográficas), el camino legal es licenciar un catálogo con un agregador B2B o integrar los SDK oficiales de un servicio de streaming.

### YouTube para uso personal (no comercial)

No existe una API oficial de YouTube que entregue el audio para reproducirlo en segundo plano o descargarlo; las opciones que sí lo hacen son no oficiales. Que el uso sea personal y no comercial no cambia lo que dicen los Términos: permiten escuchar para uso personal, pero solo a través del propio servicio o del reproductor embebido.

| Opción | Cómo funciona | Segundo plano / offline | Riesgos |
| --- | --- | --- | --- |
| YouTube Data API v3 + reproductor embebido (oficial) | Clave gratuita en Google Cloud; búsqueda y metadatos por API; reproduce en un WebView con el reproductor oficial | No: el reproductor debe estar visible y no se puede separar el audio ni descargar ([políticas de la API](https://developers.google.com/youtube/terms/developer-policies)) | Ninguno; cuota diaria limitada |
| [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) (Java, GPLv3) | Librería que lee la interfaz web de YouTube en vez de usar la API oficial; la usan NewPipe y varias apps de música estilo YouTube Music | Sí, técnicamente | Incumple los Términos de YouTube; se rompe cuando YouTube cambia su web (hay que actualizarla seguido); posible bloqueo de IP o de la cuenta si inicias sesión; tu app queda obligada a GPLv3 |
| InnerTube directo | Llamar la API interna no documentada que usa la app oficial | Sí, técnicamente | Los mismos que la anterior, con más mantenimiento propio |

**Cómo lo resuelve la arquitectura:** toda fuente implementa una misma interfaz `SourceProvider` (buscar, obtener metadatos, resolver stream). El plan incluye los proveedores Local, Audius, Jamendo y YouTube oficial (embebido). Como es tu proyecto personal, la decisión de agregar un proveedor no oficial es tuya; si lo haces, conviene aislarlo en su propio módulo, no iniciar sesión con tu cuenta principal de Google y no distribuir esa versión de la app.

Para la música que más escuchas, la opción más estable a largo plazo es tener los archivos (compras en Bandcamp, Qobuz o 7digital en FLAC): suenan mejor por LDAC/LHDC y nunca se rompen.

### Cadena de respaldo A/B/C/D con autorreparación

Cada canción se intenta resolver con una cadena de proveedores en orden; si uno falla o tarda más de 3 s, entra el siguiente, y la canción sigue sonando con lo que ya está en el búfer mientras tanto. Se apoya en librerías y servicios ya mantenidos por sus comunidades, no en un extractor propio, porque YouTube cambia su web seguido y mantener uno solo sería un trabajo de tiempo completo.

&#91;embedded content: cadena de respaldo · plan 0 y A–D\]

El monitor de salud mueve al primer lugar el plan que mejor esté funcionando, así que el orden A–D es solo el inicial.

| Plan | Proveedor | Dónde corre | Fortaleza | Punto débil |
| --- | --- | --- | --- | --- |
| 0 | Copia local o caché | Teléfono | Instantáneo, sin red | Solo lo que ya bajaste o sonó |
| A | [NewPipe Extractor](https://github.com/TeamNewPipe/NewPipeExtractor) (Java) | Dentro de la app | El más rápido, sin servidor | Se rompe cuando YouTube cambia; hay que actualizar la librería |
| B | [yt-dlp](https://github.com/yt-dlp/yt-dlp) en un servicio pequeño en tu PC o servidor casero | Tu PC; el teléfono le pide la URL por red local o Tailscale | El extractor con actualizaciones más frecuentes; se autoactualiza a diario | Tu PC debe estar encendida |
| C | Piped o Invidious (instancia propia o pública) | Servidor | Entrega el audio a través de su propio proxy | Las instancias públicas se caen o son bloqueadas seguido |
| D | Respaldo final | Teléfono | La misma canción en otra fuente (Audius, Jamendo, tu biblioteca) o el reproductor oficial embebido con la app visible | Puede no existir otra fuente; el embebido no suena en segundo plano |

**Mecanismos de autorreparación:**

1. **Límites de tiempo por plan**: 3 s para obtener la URL y 2 s para el primer audio; pasado eso, salta al siguiente plan.
2. **Pre-resolución**: la app resuelve la canción actual y las 2 siguientes de la cola por adelantado. Las URL de YouTube caducan, así que se guardan con su fecha de expiración y se renuevan antes.
3. **Falla a mitad de canción** (error HTTP 403/410 o corte de red): mientras suena el búfer (hasta \~50 s en ExoPlayer), se resuelve con el siguiente plan y se retoma en el mismo segundo con un fundido de 150 ms.
4. **Interruptor por proveedor** (circuit breaker): 3 fallos seguidos lo apagan 15 min; después se prueba con una sola petición antes de reactivarlo.
5. **Orden dinámico**: cada proveedor tiene un puntaje con su historial de las últimas 24 h, y la cadena se reordena sola; el plan que mejor funciona hoy pasa a ser el primero.
6. **Actualización de las piezas**: el servicio del Plan B ejecuta `yt-dlp -U` cada día; la app revisa las versiones nuevas de NewPipe Extractor y avisa para actualizar.
7. **Pantalla “Diagnóstico”**: estado de cada plan, último fallo y tiempo promedio, para ver qué está pasando sin conectar la app a la computadora.

```latex
puntaje = 0.6\,\acute{e}xito_{24h} + 0.3\,(1 - latencia_{norm}) + 0.1\,calidad_{norm}
```

**Plan de pruebas (para correr en tu teléfono):**

- Banco de 50 canciones variadas: populares, recién subidas, en vivo, con restricción de edad y con bloqueo regional en México.
- Cada plan reproduce las 50 canciones completas 3 veces al día durante 7 días, en Wi-Fi y en 4G, usando el modo “Prueba automática” de la pantalla Diagnóstico.
- Prueba de caos: apagar a propósito el plan activo a mitad de canción y medir si hay corte audible.

| Plan | Éxito (%) | Primer audio p95 (s) | Calidad máxima obtenida | Cortes por hora | Fallos tras cambios de YouTube |
| --- | --- | --- | --- | --- | --- |
| A · NewPipe Extractor |  |  |  |  |  |
| B · yt-dlp |  |  |  |  |  |
| C · Piped / Invidious |  |  |  |  |  |
| D · Respaldo final |  |  |  |  |  |
| Cadena completa |  |  |  |  |  |

La tabla queda vacía a propósito: no pude ejecutar estas pruebas desde mi entorno porque no tiene acceso a YouTube. La meta para la cadena completa es 0 cortes audibles por hora.

## Stack tecnológico y arquitectura

App nativa Android en Kotlin con Jetpack Compose y Media3, con un motor en Rust para audio y recomendaciones, arquitectura limpia en capas (UI → dominio → datos) y un backend opcional solo para sincronizar entre dispositivos. Todo el recomendador puede correr en el teléfono.

### Elección de lenguaje

Decisión: **Kotlin + Jetpack Compose para la interfaz y la lógica de la app, y Rust para el motor de audio y el recomendador**, unidos con UniFFI. Cada lenguaje hace la parte en la que gasta menos memoria y CPU.

| Opción | Memoria | Tamaño de app | Audio / DSP en tiempo real | Veredicto |
| --- | --- | --- | --- | --- |
| Kotlin + Compose | Baja para UI; usa el runtime de Android que ya está cargado | Pequeño: no incluye motor propio | Bueno, pero el recolector de basura puede pausar en cálculos pesados | **Interfaz, navegación, Media3, base de datos** |
| Rust (vía UniFFI / JNI) | Sin recolector de basura; memoria exacta y predecible | Pequeño con LTO, `opt-level = "z"` y `panic = "abort"` | Excelente, con seguridad de memoria | **Análisis de audio, índice de vectores, ranking, Automix** |
| C++ (NDK) | Igual que Rust | Pequeño | Excelente | Descartado: mismos beneficios que Rust pero con riesgo de errores de memoria; Essentia además es AGPL |
| Flutter (Dart) | Mayor: carga su propio motor de render | Mayor por el motor incluido | Necesita puente a nativo para el DSP | Descartado: solo vale la pena si quisieras iOS |
| React Native (JS) | La más alta: motor JavaScript + puente | La mayor | Puente lento para audio | Descartado |

**Técnicas de memoria y espacio que aplica este diseño:**

- Embeddings cuantizados a int8: 10 000 canciones × 64 dimensiones = 640 KB, frente a 2.5 MB en float32.
- Índice de vecinos (HNSW) guardado en un archivo y abierto con `mmap`: el sistema solo carga en RAM las páginas que se consultan.
- Audio analizado en bloques de 4 096 muestras con buffers reutilizados, nunca el archivo completo en memoria.
- Datos entre Kotlin y Rust con `ByteBuffer` directo: sin copias.
- En Kotlin: `FloatArray` / `IntArray` en vez de `List<Float>` (sin boxing), `value class` para IDs, consultas Room que solo leen las columnas necesarias.
- Crates de Rust ligeros y puros: Symphonia (decodificar FLAC, MP3, AAC), RealFFT (espectro), Rubato (remuestreo), algoritmos propios de BPM (autocorrelación de onsets) y tonalidad (chroma + perfiles de Krumhansl).

| Capa | Tecnología | Por qué |
| --- | --- | --- |
| UI | Jetpack Compose + Material 3 (color dinámico) | Animaciones fluidas, temas, listas reordenables |
| Navegación / estado | Navigation Compose, ViewModel, StateFlow (MVI) | Estado predecible del reproductor y la cola |
| Reproducción | Media3 ExoPlayer + MediaSessionService | Segundo plano, notificación, pantalla de bloqueo, Android Auto, gapless |
| Base de datos | Room (SQLite) + FTS4 | Biblioteca, listas, historial y búsqueda local instantánea |
| Preferencias | DataStore | Ajustes de calidad, EQ, tema |
| Red | Retrofit + OkHttp + kotlinx.serialization | Clientes de Audius, Jamendo, Last.fm, ListenBrainz |
| Imágenes | Coil 3 + Palette | Portadas y color de fondo del reproductor |
| Trabajo en segundo plano | WorkManager | Descargas, escaneo de biblioteca, análisis de audio |
| Análisis de audio | Rust (Symphonia + RealFFT) vía UniFFI + LiteRT para el embedding | BPM, tonalidad, energía y embeddings en el dispositivo |
| Inyección de dependencias | Hilt | Módulos desacoplados y testeables |
| Backend (opcional) | Ktor o FastAPI + PostgreSQL con pgvector | Sincronizar listas y perfil, búsqueda vectorial a escala |

Módulos Gradle propuestos: `:app`, `:core:ui`, `:core:data`, `:core:database`, `:feature:home`, `:feature:player`, `:feature:library`, `:feature:search`, `:feature:playlists`, `:engine:playback`, `:engine:recommender`, `:engine:audio-analysis`.

## Funcionalidades principales

El MVP cubre reproducción local, biblioteca y listas editables; streaming, recomendaciones y audio Hi-Res llegan en las fases siguientes.

| Área | Funcionalidad | Fase |
| --- | --- | --- |
| Reproductor | Play/pausa, siguiente/anterior, barra de progreso, aleatorio, repetir (una / todas) | MVP |
| Reproductor | Reproducción sin pausas (gapless) y crossfade configurable 0–12 s | MVP |
| Reproductor | Notificación multimedia, pantalla de bloqueo, controles de audífonos, Android Auto | MVP |
| Reproductor | Temporizador de apagado, velocidad 0.5×–2×, normalización de volumen | v1 |
| Cola “A continuación” | Ver, reordenar arrastrando, deslizar para quitar, “Reproducir siguiente” / “Agregar a la cola” | MVP |
| Biblioteca local | Escaneo de MediaStore y carpetas elegidas; vistas por canciones, álbumes, artistas, géneros y carpetas | MVP |
| Biblioteca local | Lectura de etiquetas (ID3, Vorbis), portadas embebidas, “Me gusta” | MVP |
| Búsqueda | Búsqueda local instantánea (FTS) con filtros: canciones, álbumes, artistas, listas | MVP |
| Búsqueda | Búsqueda en línea en la misma pantalla, historial, sugerencias y “Buscar canción” con todas sus calidades | v1 |
| Listas | Crear, renombrar, portada, descripción, eliminar con “Deshacer” | MVP |
| Listas | Agregar desde cualquier menú (⋮ → “Guardar en lista”), selección múltiple, aviso de duplicados | MVP |
| Listas | Reordenar con pulsación larga y arrastre; quitar deslizando | MVP |
| Listas | Listas inteligentes por reglas (ej. “BPM > 120 y género electrónica”) | v2 |
| Listas | Importar/exportar M3U y CSV | v1 |
| Online / offline | Streaming con caché, descargas de pistas con licencia, modo “solo descargadas” | v1 |
| Online / offline | Descargar solo por Wi-Fi, límite de almacenamiento, calidad de descarga independiente | v1 |
| Descubrimiento | Radio infinita desde una canción, Mixes personalizados en Inicio | v1 |
| Letras | Letras sincronizadas (archivos .lrc y API LRCLIB) | v1 |

**Cómo funciona el reordenamiento en listas y cola:**

1. Pulsación larga sobre la fila (o arrastrar desde el ícono ≡) levanta el elemento con elevación y vibración háptica.
2. Al moverlo, las demás filas se desplazan con animación; la lista hace scroll automático cerca de los bordes.
3. Al soltar, se guarda la nueva posición en una sola transacción de Room.
4. Se usa la biblioteca `Reorderable` para Compose; cada fila guarda una posición fraccional, así que mover una canción solo actualiza esa fila, no toda la lista.

**Modo offline:** la app detecta la red. Sin conexión, Inicio y la búsqueda muestran solo lo local y descargado, y las pistas no disponibles aparecen atenuadas.

## Buscar canción y opciones de calidad

Escribes una canción, eliges la coincidencia correcta y la app te muestra todas las versiones que encontró en internet, ordenadas de mayor a menor calidad, cada una con su botón **DESCARGAR** y su peso.

&#91;embedded content: pantalla de opciones de calidad · ejemplo\]

La opción de mayor calidad va arriba y resaltada; el peso aparece en letra chica bajo cada botón, como pediste.

**Flujo:**

1. Escribes título, artista o un fragmento (ej. “luz de neon faros”).
2. La app busca coincidencias en MusicBrainz, Last.fm y los proveedores activos, y muestra una lista de candidatos con portada, artista, álbum, año y duración. Las versiones se agrupan (original, remasterizada, en vivo, acústica) para que no elijas la equivocada.
3. Tocas la correcta. La app fija su identidad: ID de MusicBrainz, ISRC si existe y duración.
4. Busca en paralelo en todas las fuentes activas (tu biblioteca, Audius, Jamendo, proveedores de YouTube y tiendas Hi-Res) y pide a cada una los formatos que ofrece.
5. Descarta resultados que no son la misma canción: duración fuera de ±3 s, título o artista distintos, o huella acústica (Chromaprint) que no coincide.
6. Pide el peso real de cada archivo (`Content-Length` con una petición HEAD); si la fuente no lo da, lo estima.
7. Muestra la lista. Tocar una fila la reproduce como vista previa; DESCARGAR la baja en segundo plano con barra de progreso.

**Sobre “LDAC” en la lista:** LDAC y LHDC no son archivos que se descargan, sino la forma en que el teléfono envía el audio a tus audífonos. Por eso cada fila muestra el formato real del archivo y una etiqueta “ideal para LDAC / LHDC” cuando tiene calidad suficiente para aprovecharlos.

| Nivel en la lista | Formato | Bitrate aprox. | Codec Bluetooth ideal | Peso de una canción de 4 min | Dónde suele estar |
| --- | --- | --- | --- | --- | --- |
| Hi-Res | FLAC 24-bit / 96 kHz | \~2 800 kbps | LDAC 990, LHDC v5 | \~84 MB | Tu biblioteca; tiendas Hi-Res (botón COMPRAR que abre la tienda) |
| Sin pérdida | FLAC 16-bit / 44.1 kHz | \~900 kbps | LDAC, LHDC, aptX Lossless | \~27 MB | Tu biblioteca; Audius o Jamendo si el artista lo permite |
| Alta | AAC u Opus 256 kbps | 256 kbps | AAC, aptX | \~7.7 MB | Audius; YouTube con cuenta Premium |
| Estándar | Opus 160 kbps | 160 kbps | AAC, SBC, LC3 | \~4.8 MB | YouTube (su máximo habitual sin Premium) |
| Ahorro | Opus 96 / MP3 128 kbps | 96–128 kbps | SBC | \~2.9–3.8 MB | Jamendo, YouTube |

El peso estimado se calcula así (s = duración en segundos):

```latex
peso_{MB} = \frac{kbps \times s}{8000}
```

Lo mejor que entrega YouTube es audio con pérdida, así que esas opciones nunca aparecen como Hi-Res; convertirlas a FLAC no mejora el sonido. Si ya tienes la canción en menor calidad, la app ofrece “Buscar mejor versión” desde su menú ⋮.

## Diseño UI/UX

Se toma la estructura de YouTube Music (fondo casi negro, carruseles, mini reproductor que se expande) con identidad propia: nombre, logo y color de acento originales.

**Navegación inferior (4 pestañas):** Inicio · Explorar · Biblioteca · Descargas. El mini reproductor vive justo encima de la barra.

**Pantallas clave:**

- **Inicio**: chips de ánimo arriba (Relax, Energía, Entrenamiento, Concentración, Fiesta); secciones “Selección rápida” (cuadrícula de 4×4 canciones), “Tus mixes”, “Volver a escuchar”, “Similar a \[artista\]”, “Descubrimientos nuevos”.
- **Explorar**: géneros y estados de ánimo en tarjetas de color, novedades y tendencias de las fuentes en línea.
- **Biblioteca**: chips de filtro (Listas, Canciones, Álbumes, Artistas, Carpetas), orden por reciente / A–Z / más escuchado, vista lista o cuadrícula.
- **Reproductor a pantalla completa**: portada grande con esquinas redondeadas, fondo en degradado con el color dominante de la portada (Palette), título, artista, botones de like/dislike, barra de progreso con forma de onda opcional, controles grandes.
- **Hoja inferior del reproductor**: pestañas “A continuación”, “Letra” y “Relacionado”, se desliza hacia arriba.
- **Pantalla de lista**: cabecera con portada colage de 4 canciones, botones Reproducir / Aleatorio / Descargar, filas con ≡ para arrastrar.

**Lenguaje visual:**

- Tema oscuro por defecto (#0F0F0F de fondo, superficies #1E1E1E), tema claro y color dinámico Material You como opciones.
- Tipografía: Inter o Roboto Flex; títulos 22–28 sp, cuerpo 14–16 sp.
- Esquinas de 8–12 dp en tarjetas, 16 dp en la portada del reproductor.
- Movimiento: transición de elemento compartido de la miniatura del mini reproductor a la portada grande; animaciones de 200–300 ms.
- Gestos: deslizar el mini reproductor hacia arriba para expandir, hacia abajo para minimizar, a los lados para cambiar de canción.

**Accesibilidad:** contraste mínimo 4.5:1, objetivos táctiles de 48 dp, soporte de TalkBack con etiquetas en cada control, y acciones de accesibilidad “Mover arriba / Mover abajo” como alternativa al arrastre.

## Motor de recomendación

Cada canción se convierte en un vector de características de audio y metadatos; tu perfil es un conjunto de vectores aprendidos de lo que escuchas completo, repites, guardas o saltas. Las recomendaciones son las pistas candidatas más cercanas a tu perfil, con algo de exploración para no encerrarte en lo mismo.

&#91;embedded content: ciclo del recomendador · 7 pasos\]

El perfil es el centro: lo alimentan tus señales y el análisis de audio, y cada canción recomendada que escuchas o saltas lo corrige.

### 1. Características de cada canción

| Grupo | Características | Cómo se obtienen |
| --- | --- | --- |
| Metadatos | Género y etiquetas, artista, álbum, año, idioma, duración | Etiquetas del archivo, Last.fm, MusicBrainz |
| Ritmo | Tempo (BPM), estabilidad del beat, bailabilidad | `Motor Rust: autocorrelación de onsets` |
| Tonalidad | Tono (C…B) y modo (mayor/menor), codificado en el círculo de quintas con seno/coseno | `Motor Rust: chroma + perfiles de Krumhansl` |
| Energía y timbre | Volumen (LUFS), energía RMS, brillo (centroide espectral), MFCC, chroma | Motor Rust (RealFFT) |
| Embedding | Vector de 64 dimensiones que resume “cómo suena” | Modelo preentrenado de Essentia (Discogs-EffNet o MusiCNN) en LiteRT, reducido con PCA |

El análisis corre en WorkManager **solo cargando y con pantalla apagada**, unos 30 s centrales de cada pista, y se guarda en Room. Para pistas en línea se analiza el stream la primera vez que suena.

### 2. Señales de comportamiento y su peso

| Evento | Peso | Interpretación |
| --- | --- | --- |
| Me gusta | +3 | Señal explícita fuerte |
| Agregar a una lista o descargar | +2 | Interés alto |
| Repetir la canción / volver atrás para oírla | +1.5 | Le gustó mucho |
| Escucha completa (≥ 90 %) | +1 | Le gustó |
| Escucha parcial (50–90 %) | +0.3 | Neutral-positivo |
| Salto entre 30 s y 50 % | −0.5 | No convenció |
| Salto antes de 30 s | −1.5 | No le gustó |
| No me gusta | −3 | Excluir pista y bajar peso del artista |

También se guarda el contexto: hora del día, día de la semana, tipo de salida (audífonos Bluetooth, altavoz) y si la canción vino de una recomendación o la elegiste tú.

### 3. Perfil del usuario

- **Gusto de largo plazo**: entre 3 y 8 “clusters de gusto” (k-means sobre las pistas con peso positivo), cada uno con decaimiento temporal de vida media 30 días. Así, si escuchas rock y también lo-fi, no se mezclan en un promedio que no es ninguno de los dos.
- **Sesión actual**: media móvil exponencial de las últimas 10 pistas, para seguir el ánimo del momento.
- **Contexto**: perfiles por franja horaria (ej. mañana = energía alta) cuando haya suficiente historial.

```latex
w_i = s_i \cdot 2^{-\Delta t_i / 30}
```

Donde s es el peso del evento y Δt los días transcurridos.

### 4. Generación de candidatos

1. **Locales**: vecinos más cercanos (similitud coseno) en tu biblioteca que hace tiempo no suenan.
2. **Remotos**: Last.fm `track.getSimilar` y `artist.getSimilar`, ListenBrainz artistas similares, Jamendo por etiquetas y rango de BPM, Audius por género y tendencias.
3. **Exploración**: 10 % de pistas de géneros vecinos a los tuyos.

### 5. Ranking

```latex
score = 0.45\,sim_{largo} + 0.30\,sim_{sesión} + 0.10\,popularidad + 0.15\,novedad - penalizaciones
```

- Similitud = coseno entre el vector de la pista y el cluster más cercano o el vector de sesión.
- Penalizaciones: sonó en las últimas 48 h, mismo artista 3 veces seguidas, marcada “No me gusta”.
- Diversidad con MMR (Maximal Marginal Relevance) para que la lista no sean 20 canciones casi idénticas.
- Transiciones suaves en radio y mixes: ordenar por BPM cercano (±8 %) y tonalidad compatible en la rueda Camelot.
- Los pesos (0.45, 0.30…) se ajustan con el tiempo usando un bandido multibrazo (Thompson sampling) según la tasa de saltos.

### 6. Arranque en frío y privacidad

- Primer uso: elegir 3–5 artistas y géneros favoritos; si hay biblioteca local se analiza primero.
- Todo el perfil vive en el dispositivo. Pantalla “Tus datos” para ver por qué se recomendó una canción, pausar el historial o borrarlo.

## Audio de alta calidad y codecs Bluetooth

El codec Bluetooth lo negocia Android con los audífonos, no la app: una app normal no puede forzar LDAC o LHDC por API pública. Lo que sí controla la app es **entregar el audio con la mayor calidad posible** (fuente sin pérdida, sin remuestreo innecesario) para que el codec tenga qué transmitir, y **guiar al usuario** para activarlo.

| Codec | Bitrate máx. | Resolución | Disponibilidad | Perfil en la app |
| --- | --- | --- | --- | --- |
| LHDC v5 | 1000 kbps | 24-bit / 192 kHz (96 kHz en Pixel) | Nativo desde Android 17; teléfonos chinos (Xiaomi, OnePlus, OPPO, vivo) desde antes; no Galaxy ni iPhone | Máxima |
| LDAC | 990 kbps (330 / 660 / 990) | 24-bit / 96 kHz | Nativo desde Android 8 | Máxima |
| aptX Adaptive / Lossless | \~420 kbps (Lossless \~1.2 Mbps) | 24-bit / 96 kHz | Teléfonos Snapdragon Sound | Alta |
| aptX HD | 576 kbps | 24-bit / 48 kHz | Snapdragon | Alta |
| AAC | \~256 kbps | 16-bit / 44.1–48 kHz | Universal, el mejor en iPhone | Equilibrada |
| LC3 (LE Audio) | hasta \~345 kbps | 24-bit / 48 kHz | Android 13+ con audífonos LE Audio | Equilibrada / Ahorro |
| SBC | \~328 kbps | 16-bit / 48 kHz | Universal | Compatibilidad |

**Perfiles de calidad en la ap****p** (Ajustes → Calidad de audio):

| Perfil | Fuente | Ideal con | Datos aprox. por hora |
| --- | --- | --- | --- |
| Máxima (Hi-Res) | FLAC / ALAC 24-bit, sin remuestreo | LDAC 990, LHDC v5, DAC USB | 1–2.5 GB (local o descarga) |
| Alta | FLAC 16-bit / 44.1 kHz | aptX HD, aptX Adaptive | \~400–600 MB |
| Equilibrada | AAC 256 kbps u Opus 160 kbps | AAC, LC3, SBC | \~70–115 MB |
| Ahorro | Opus 96 kbps | Datos móviles | \~45 MB |
| Automática | Cambia según red (Wi-Fi / móvil) y codec detectado | Uso diario | Variable |

**Qué implementa la app para el audio:**

1. **Detección del codec activo** cuando el sistema lo expone; si no, una pantalla de ayuda explica cómo activarlo en Opciones de desarrollador → Códec de audio Bluetooth (ej. LDAC “Optimizado para calidad de audio, 990 kbps”).
2. **Aviso inteligente**: si suena una fuente con pérdida (MP3/AAC) sobre LDAC o LHDC, mostrar que la calidad real está limitada por el archivo.
3. **Salida bit-perfect por USB**: con DAC USB externo, usar la API de atributos de mezclador de Android 14+ en modo `BIT_PERFECT`, que envía el audio sin cambios de volumen, remuestreo ni efectos ([AOSP](https://source.android.com/docs/core/audio/preferred-mixer-attr)).
4. **Ecualizador paramétrico de 10 bandas** como `AudioProcessor` de Media3, con presets y preamplificación para evitar saturación; se desactiva solo en modo bit-perfect.
5. **Normalización de volumen** (ReplayGain / LUFS a −14) para que no haya saltos de volumen entre canciones.
6. **Decodificación en 32-bit flotante** dentro de la cadena de efectos para no perder resolución al aplicar EQ.

Ten en cuenta que LDAC y LHDC siguen siendo compresión con pérdida: mejoran mucho frente a SBC o AAC, pero la conexión estable también cuenta; con interferencia el bitrate baja automáticamente.

### Indicador de calidad al reproducir

Debajo del artista, el reproductor muestra siempre en texto chico la calidad real de lo que suena, leída del propio archivo descargado o del stream: por ejemplo “FLAC · 24-bit / 96 kHz · Hi-Res”. También aparece como insignia en las filas de la biblioteca y como filtro “Solo Hi-Res”.

| Etiqueta | Regla | Texto que verías |
| --- | --- | --- |
| Hi-Res | Sin pérdida (FLAC, ALAC, WAV) con 24-bit o más de 48 kHz | FLAC · 24-bit / 96 kHz · Hi-Res |
| Sin pérdida | Sin pérdida a 16-bit y 44.1 o 48 kHz (calidad CD) | FLAC · 16-bit / 44.1 kHz · Sin pérdida |
| Alta | Con pérdida a 256 kbps o más (AAC, Opus, MP3 320) | AAC · 256 kbps · Alta |
| Estándar | Con pérdida entre 160 y 255 kbps | Opus · 160 kbps · Estándar |
| Baja | Con pérdida bajo 160 kbps | MP3 · 128 kbps · Baja |

**Cómo se obtiene:**

- Archivos locales y descargados: el motor Rust lee la cabecera con Symphonia (códec, bits por muestra, frecuencia, canales) y calcula el bitrate real como tamaño × 8 / duración, una sola vez, guardado en Room.
- Streams: se lee el `Format` que reporta Media3 (tipo MIME, frecuencia, bitrate).
- **Verificación de autenticidad**: el motor analiza el espectro de 10 fragmentos con RealFFT. Un FLAC real tiene contenido hasta casi el límite de su frecuencia; si hay un corte brusco cerca de 16 kHz, probablemente salió de un MP3 de 128 kbps, y cerca de 19–20 kHz, de un MP3 320 o AAC. Entonces la etiqueta añade “posible conversión desde MP3”. Es una estimación: algunas grabaciones antiguas no tienen agudos por naturaleza.

**Al tocar la etiqueta** se abre una hoja con el detalle: formato, bitrate real, bits, frecuencia, tamaño del archivo, resultado de autenticidad y la ruta completa del audio cuando el sistema la expone (ej. “FLAC 24/96 → remuestreo a 48 kHz → LDAC 990 kbps”, o “bit-perfect por USB”). Si la canción está en calidad Baja o Estándar, la hoja ofrece “Buscar mejor versión”.

## Optimizaciones

Las metas: arranque en frío bajo 1 s, scroll a 60/120 fps sin tirones, y consumo de batería en reproducción comparable al de YouTube Music.

| Área | Técnica | Meta |
| --- | --- | --- |
| Arranque | Baseline Profiles, inicialización diferida (App Startup), splash sin trabajo pesado | Arranque en frío < 1 s |
| UI | Compose con claves estables en `LazyColumn`, `derivedStateOf`, clases `@Immutable`, Paging 3 para bibliotecas grandes | < 1 % de frames lentos con 10 000 canciones |
| Imágenes | Coil con caché en disco y memoria, miniaturas al tamaño exacto, prefetch en carruseles | Sin parpadeo de portadas |
| Batería | Audio offload de Media3 para archivos locales (el DSP decodifica con la CPU dormida) | Menor consumo con pantalla apagada (medir en dispositivos reales) |
| Batería | Análisis de audio y escaneo solo cargando y en reposo (restricciones de WorkManager) | Cero análisis en uso normal |
| Red | Caché de ExoPlayer (`SimpleCache` LRU, 500 MB–2 GB configurable), precarga de la siguiente canción | Cambio de pista instantáneo |
| Red | Calidad adaptable por tipo de red, reintentos con backoff exponencial, caché HTTP de respuestas de API | Respetar límites de Last.fm y Audius |
| Base de datos | Índices en artista, álbum y género; FTS4 para búsqueda; transacciones por lotes al escanear | Búsqueda < 50 ms |
| Recomendador | Embeddings en float16, búsqueda de vecinos con índice HNSW en memoria | Mix de 50 canciones en < 300 ms |
| Tamaño de app | Android App Bundle con división por ABI (la librería NDK pesa), R8 y recursos optimizados | APK descargado < 25 MB |
| Almacenamiento | Limpieza automática de caché, descargas por calidad, aviso cuando queda poco espacio | Nunca llenar el teléfono |

Todo se mide con Macrobenchmark y Android Vitals en cada versión, no a ojo.

## Seguridad

Ninguna app de Android es imposible de desempaquetar: el objetivo es que hacerlo sea caro, que lo que se saque no sirva (sin claves ni secretos dentro) y que la app no tenga huecos explotables. La referencia es el estándar [OWASP MASVS v2](https://mas.owasp.org/MASVS/), nivel L1 en todo y controles de resiliencia contra ingeniería inversa.

### Vulnerabilidades posibles y su medida

| Vulnerabilidad | Qué podría pasar | Medida |
| --- | --- | --- |
| Desempaquetado y lectura del código (jadx, apktool) | Copiar la lógica o encontrar secretos | R8 en modo completo (ofusca y elimina código muerto); la lógica sensible en el motor Rust compilado con símbolos eliminados; sin secretos dentro del APK |
| Claves de API dentro del APK | Uso de tus claves por otros, consumo de tu cuota | Nada de claves en el código: viven en el servicio del Plan B (que hace de proxy) o se restringen en la consola del proveedor al nombre del paquete y la huella SHA-256 del certificado; se rotan si se filtran |
| APK modificado y reempaquetado | Versión con código malicioso | Verificación de la firma del APK al arrancar; Play Integrity API si se instala desde Google Play; el motor Rust se niega a iniciar si la firma no coincide |
| Inyección en tiempo de ejecución (Frida, Xposed) o dispositivo rooteado | Saltarse validaciones | Detección básica de root y de hooks con aviso; no se bloquea la app (es tuya), pero se apagan las funciones con credenciales |
| Base de datos o ajustes leídos desde otro proceso o un respaldo | Exposición de historial y gustos | Room cifrado con SQLCipher; ajustes en DataStore cifrado con [Tink](https://developers.google.com/tink) (EncryptedSharedPreferences ya está obsoleto); la clave maestra la guarda el Android Keystore con hardware (StrongBox si existe) |
| Respaldo de Android o transferencia a otro teléfono | Copia de datos sin cifrar | `dataExtractionRules` que excluyen la base de datos y las claves |
| Tráfico interceptado (Wi-Fi pública, proxy) | Robo de tokens o cambio de URLs | Solo HTTPS (TLS 1.2+), `cleartextTrafficPermitted="false"`, pinning de clave pública hacia tu servicio del Plan B, con un pin de respaldo |
| Servicio del Plan B expuesto en internet | Que otros usen tu PC | Solo accesible por Tailscale (WireGuard); token por dispositivo y límite de peticiones; nunca un puerto abierto en el router |
| Archivos de música o metadatos maliciosos | Fallos o ejecución de código al leer etiquetas, portadas o .lrc | Lectura de archivos en Rust (seguro en memoria), límites de tamaño a etiquetas, imágenes y letras; decodificación de portadas con tamaño máximo |
| Nombres de archivo de descargas | Escritura fuera de la carpeta (`../`) | Nombres generados por la app a partir del ID; el título nunca se usa como ruta |
| URLs devueltas por proveedores | Redirección a sitios maliciosos | Lista de esquemas y dominios permitidos por proveedor; límite de tamaño y verificación del tipo de archivo |
| WebView del reproductor oficial | Ejecución de código desde la web | JavaScript solo en ese WebView, sin `addJavascriptInterface`, sin acceso a archivos, navegación limitada a youtube.com/embed |
| Componentes exportados e intents | Otra app controlando la tuya | Todo `exported="false"` salvo el servicio de MediaSession; `PendingIntent` inmutables; validar los datos de cada intent y deep link |
| Tapjacking | Toques engañosos sobre DESCARGAR o COMPRAR | `filterTouchesWhenObscured` en esos botones |
| Registros (logs) | Tokens o datos personales visibles con `adb logcat` | Sin logs en la versión de producción (R8 los elimina); nunca registrar tokens, URLs firmadas ni el historial |
| Dependencias con fallos conocidos | Heredar vulnerabilidades | Versiones fijas, verificación de checksums en Gradle, escaneo automático con osv-scanner y `cargo audit` / `cargo deny` |
| Pérdida de la llave de firma | No poder actualizar la app | Llave guardada fuera de la computadora de trabajo, con respaldo cifrado; Play App Signing si se publica |

### Permisos mínimos

Solo `READ_MEDIA_AUDIO`, `INTERNET`, `POST_NOTIFICATIONS`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` y `BLUETOOTH_CONNECT` (para leer el codec activo). Sin acceso a todo el almacenamiento, ubicación ni contactos.

### Descargas cifradas (opcional)

Las canciones bajadas desde la app se guardan en el almacenamiento privado de la app. Hay una opción para cifrarlas con Tink (AES-GCM por bloques, se descifra al vuelo al reproducir); viene apagada por defecto porque gasta algo de batería en archivos Hi-Res. Tu biblioteca local existente no se toca.

### Verificación antes de cada versión

- [ ] Escaneo del APK con MobSF sin hallazgos altos.
- [ ] Lista de control MASVS L1 revisada (almacenamiento, criptografía, red, plataforma, código, resiliencia, privacidad).
- [ ] Lint de seguridad de Android, Detekt y `cargo clippy` sin advertencias.
- [ ] Búsqueda de secretos en el repositorio (gitleaks) sin resultados.
- [ ] Prueba manual: descompilar el APK con jadx y confirmar que no hay claves ni URLs internas legibles.

## Buenas prácticas de ingeniería

El código se escribe como lo exigiría un equipo senior: cada valor tiene un solo lugar donde vive, cada decisión importante queda escrita, y nada entra a la rama principal sin pruebas, revisión y análisis automático.

### Nada hardcodeado

| Tipo de valor | Dónde vive | Ejemplo |
| --- | --- | --- |
| Ajustes de comportamiento (tiempos, límites, umbrales) | Clases de configuración tipadas por módulo, con valores por defecto en un solo lugar y sobrescribibles desde DataStore o un archivo JSON | `ResilienceConfig`, `RecommenderParams`, `CacheConfig` |
| URLs y hosts por entorno | Variantes de compilación (debug, personal, release) y `BuildConfig` generado desde Gradle | Dirección del servicio del Plan B |
| Claves y tokens | Fuera del código: `local.properties` ignorado por git o secretos del CI; en ejecución, Keystore | Clave de Last.fm |
| Textos de la interfaz | `strings.xml` con traducciones (español e inglés) | “Descargar”, “Buscar mejor versión” |
| Colores, tamaños, tipografía | Tokens del tema de Material 3, nunca valores sueltos en pantallas | `MaterialTheme.colorScheme.primary` |
| Pesos del recomendador | `RecommenderParams` versionado y guardado en Room, ajustado por el bandido multibrazo | Los pesos 0.45 / 0.30 / 0.10 / 0.15 |
| Activar o apagar funciones | Feature flags locales | Automix, proveedores no oficiales |

Así se ve una configuración tipada (los números viven aquí y solo aquí):

```kotlin
data class ResilienceConfig(
    val resolveTimeout: Duration = 3.seconds,
    val firstByteTimeout: Duration = 2.seconds,
    val failuresToOpenCircuit: Int = 3,
    val circuitCooldown: Duration = 15.minutes,
    val prefetchAhead: Int = 2,
)
```

### Principios de diseño

- **Arquitectura limpia por capas**: la interfaz depende del dominio, el dominio no depende de nada externo; los datos implementan interfaces del dominio.
- **Abierto a extensión**: agregar un proveedor nuevo es crear una clase que implementa `SourceProvider` y registrarla con Hilt, sin tocar el reproductor ni la cadena.
- **Flujo de datos en un solo sentido (MVI)**: cada pantalla tiene un estado inmutable, eventos de entrada y efectos; nada de estado escondido en vistas.
- **Errores explícitos**: resultados tipados (`sealed interface AppError`) en vez de excepciones sueltas; en Rust, `thiserror` y prohibido `unwrap()` en producción (`clippy::unwrap_used` como error).
- **Concurrencia estructurada**: corrutinas con scopes ligados al ciclo de vida, `withTimeout` en toda llamada de red y cancelación respetada.
- **Decisiones documentadas**: cada decisión de arquitectura (por ejemplo Rust para el motor o la cadena A–D) en un ADR corto dentro del repositorio.

### Calidad automática

| Herramienta | Qué revisa | Cuándo |
| --- | --- | --- |
| ktlint + Detekt | Estilo y malos patrones en Kotlin | Antes de cada commit y en CI |
| `cargo fmt` + `cargo clippy -D warnings` | Estilo y errores en Rust | Antes de cada commit y en CI |
| Android Lint (seguridad incluida) | Permisos, componentes exportados, APIs inseguras | CI |
| Pruebas unitarias, de UI y de contrato | Lógica, pantallas y respuestas de cada proveedor contra ejemplos grabados | CI en cada cambio |
| Pruebas de propiedades (Kotest, proptest) | Casos raros: posiciones fraccionales, parsers de etiquetas | CI |
| Pruebas de migración de Room | Que actualizar la app no pierda datos | CI |
| osv-scanner, `cargo deny`, gitleaks | Dependencias vulnerables y secretos | CI diario |
| Macrobenchmark | Que el rendimiento no empeore entre versiones | CI semanal |

Meta de cobertura: 80 % en dominio y motor Rust; las pantallas se cubren con pruebas de UI y capturas.

### Escalabilidad

- **Módulos independientes**: cada función es un módulo Gradle; se compila solo lo que cambia y se puede quitar una función sin romper el resto.
- **Datos que crecen**: paginación en todas las listas, índices en Room y el índice de vectores en disco con `mmap`, probado con 50 000 canciones.
- **Esquemas versionados**: base de datos, resultados del análisis (`versiónModelo`) y configuración llevan versión, así una mejora del modelo recalcula solo lo necesario.
- **Backend listo para crecer**: si se activa la sincronización, el servicio es sin estado (Ktor), con PostgreSQL + pgvector, API versionada (`/v1/…`) y resolución de conflictos por campo para listas editadas en dos teléfonos.
- **Motor portable**: el motor Rust no depende de Android, así que podría reutilizarse en escritorio u otra plataforma sin reescribirlo.

### Flujo de trabajo

- Git con ramas cortas y pull requests, commits convencionales (`feat:`, `fix:`) y versionado semántico.
- CI en GitHub Actions: compilar, analizar, probar, escanear y generar el APK firmado de cada versión.
- Lista de revisión en cada pull request:

* [ ] Sin valores, URLs ni claves fijas en el código.
* [ ] Pruebas nuevas para la lógica nueva, y todas pasan.
* [ ] Sin advertencias de Detekt, Lint ni clippy.
* [ ] Errores manejados y sin logs de datos sensibles.
* [ ] Textos en `strings.xml` y accesibilidad revisada (TalkBack, contraste).
* [ ] ADR escrito si cambia una decisión de arquitectura.

## Modelo de datos

Doce tablas en Room cubren biblioteca, listas, historial y recomendador; las listas usan posición fraccional para que reordenar sea una sola escritura.

| Tabla | Campos principales | Uso |
| --- | --- | --- |
| `Track` | id, fuente (local/audius/jamendo), uri, título, artistaId, álbumId, duraciónMs, códec, bitDepth, sampleRate, hash | Cada canción, local o en línea |
| `TrackFeatures` | trackId, bpm, tono, modo, energía, loudnessLufs, brillo, embedding (BLOB float16), versiónModelo | Resultado del análisis de audio |
| `Artist` / `Album` | id, nombre, portada, etiquetas de género, mbid (MusicBrainz) | Navegación y semillas de recomendación |
| `Playlist` | id, nombre, descripción, portadaUri, esInteligente, reglas (JSON), creadaEn, actualizadaEn | Listas del usuario |
| `PlaylistTrack` | playlistId, trackId, posición (REAL), agregadaEn | Orden de la lista; mover = recalcular solo esa posición entre sus vecinas |
| `PlayEvent` | id, trackId, inicio, msEscuchados, porcentaje, motivoFin (completa / salto / siguiente), origen (manual / recomendación), salida (BT / altavoz / USB) | Señales implícitas del recomendador |
| `Feedback` | trackId, tipo (like / dislike), fecha | Señales explícitas |
| `TasteCluster` | id, centroide (BLOB), peso, actualizadoEn | Perfil de gustos |
| `Download` | trackId, estado, ruta, bytes, calidad | Gestión offline |

Cuando dos posiciones vecinas quedan demasiado juntas tras muchos movimientos, un trabajo en segundo plano renumera la lista completa.

Para “Buscar canción”, el indicador de calidad y la cadena de respaldo se suman:

| Tabla o campo nuevo | Campos principales | Uso |
| --- | --- | --- |
| `SourceOption` (tabla) | trackId, proveedor, formato, bits, sampleRate, bitrate, bytes, url, expiraEn | Opciones de calidad encontradas para cada canción y URL con su caducidad |
| `ProviderHealth` (tabla) | proveedor, éxitos24h, fallos24h, latenciaP95, estadoInterruptor, últimoFallo | Puntaje y orden dinámico de la cadena A–D |
| `Track` (campos) | nivelCalidad, bitrateReal | Etiqueta Hi-Res / Sin pérdida / Alta / Estándar / Baja |
| `TrackFeatures` (campos) | corteEspectralHz, autenticidad | Verificación de “posible conversión desde MP3” |

## Fases y cronograma

La primera versión sale en la semana 34; desde la semana 8 ya hay un reproductor local usable para probar a diario.

&#91;embedded content: roadmap · 7 fases, 34 semanas\]

La seguridad y las pruebas automáticas se aplican desde la Fase 1; la Fase 6 cierra con una auditoría completa. Cada fase termina con un criterio de “listo cuando” medible; si no se cumple, la siguiente fase no arranca. Los extras que elijas en la última sección se suman a la fase indicada y alargan el plan.

## Pruebas, métricas y riesgos

**Pruebas:**

- Unitarias: ranking, pesos de señales, posición fraccional, parsers de API (JUnit + Turbine para Flows).
- UI: Compose UI tests para listas, arrastre y cola; capturas de pantalla con Roborazzi.
- Rendimiento: Macrobenchmark de arranque, scroll de biblioteca y cambio de pista.
- Audio en dispositivos reales: un Pixel con Android 17 (LDAC + LHDC v5), un Xiaomi u OnePlus (LHDC 192 kHz), un Samsung (Scalable / AAC), audífonos LDAC y LHDC, y un DAC USB para bit-perfect.
- Beta cerrada en Google Play (pista de pruebas internas) con 20–50 personas.

**Métricas de éxito del recomendador y la app:**

| Métrica | Meta inicial |
| --- | --- |
| Tasa de salto en recomendaciones (antes de 30 s) | < 25 % |
| Escucha completa de recomendaciones | > 50 % |
| Canciones recomendadas guardadas por semana | ≥ 3 por usuario activo |
| Sesiones sin crash | > 99.5 % |
| Retención día 7 | > 30 % |

**Riesgos:**

| Riesgo | Impacto | Mitigación |
| --- | --- | --- |
| Usar audio de YouTube u otro servicio sin licencia | Retiro de Google Play, demandas | Solo fuentes con licencia; YouTube solo con reproductor oficial |
| Catálogo en línea limitado (independientes / CC) | Usuarios no encuentran artistas comerciales | Biblioteca local fuerte + enlace a servicios oficiales; evaluar licencia de catálogo después |
| Codec no disponible en el teléfono del usuario | Expectativa no cumplida | Detectar y explicar; perfiles de calidad según codec real |
| Análisis de audio consume batería | Desinstalaciones | Solo cargando y en reposo; analizar 30 s por pista |
| Límites de las APIs (Last.fm, Audius, Jamendo) | Recomendaciones lentas o fallidas | Caché local, lotes, backoff; recomendador local como respaldo |
| Arranque en frío del recomendador | Recomendaciones genéricas al inicio | Onboarding de gustos + análisis de la biblioteca local |

## Funcionalidades extra

Confirmadas: Automix tipo DJ, letras con karaoke y resumen anual. Suman unas 2 semanas al plan, con lanzamiento en la semana 32.

| Extra | Cómo funciona | Fase |
| --- | --- | --- |
| Automix tipo DJ | El motor Rust detecta intro y outro de cada pista (energía + beats) y elige el punto de mezcla. Iguala el tempo con `PlaybackParameters` de Media3 (algoritmo Sonic, cambia velocidad sin cambiar el tono, máximo ±8 %). Ordena la cola por tonalidad compatible en la rueda Camelot. Mezcla con crossfade de potencia constante en un `AudioProcessor`. | Fase 5 |
| Letras y karaoke | Letras de archivos .lrc locales o de la API LRCLIB, guardadas en caché para offline. Vista a pantalla completa con la línea actual resaltada y desplazamiento automático; resaltado palabra por palabra cuando el .lrc trae marcas por palabra. Tocar una línea salta a ese momento. | Fase 3 |
| Resumen anual (y mensual) | Consultas sobre la tabla `PlayEvent`: minutos escuchados, top 5 artistas, canciones y géneros, BPM promedio, hora del día favorita y “descubrimiento del año”. Tarjetas visuales generadas en el teléfono para compartir como imagen. | Fase 6 |

Otros extras disponibles para más adelante:

- [ ] **EQ automático por modelo de audífono** (perfiles tipo AutoEQ)
- [ ] **Escuchar juntos**: sesión compartida en tiempo real con amigos
- [ ] **Chromecast y Wear OS** (controles desde el reloj)
- [ ] **Widgets** de pantalla de inicio y controles en Ajustes rápidos
- [ ] **Corregir etiquetas** de archivos mal nombrados con huella acústica (AcoustID / Chromaprint)
- [ ] **Modo coche** con botones grandes y Android Auto completo
- [ ] **Visualizador** de audio en el reproductor
- [ ] **Sincronización en la nube** de listas e historial entre dispositivos

## Fuentes

- [Términos de servicio de YouTube](https://www.youtube.com/static?gl=FR&template=terms)
- [Políticas para desarrolladores de la API de YouTube](https://developers.google.com/youtube/terms/developer-policies)
- [NewPipe Extractor en GitHub](https://github.com/TeamNewPipe/NewPipeExtractor)
- [TechCrunch: Spotify limita recomendaciones y audio features a desarrolladores (nov. 2024)](https://techcrunch.com/2024/11/27/spotify-cuts-developer-access-to-several-of-its-recommendation-features/)
- [Documentación de la API de Audius](https://docs.audius.org/api/)
- [Documentación de la API de Jamendo](https://developer.jamendo.com/v3.0/docs)
- [Android Authority: Android 17 añade soporte nativo de LHDC v5](https://androidauthority.com/android-17-lhdc-audio-support-3679757/)
- [Android Authority: LHDC explicado (disponibilidad por marca)](https://www.androidauthority.com/lhdc-bluetooth-explained-3679869/)
- [AOSP: atributos de mezclador preferidos y bit-perfect por USB](https://source.android.com/docs/core/audio/preferred-mixer-attr)

* [OWASP MASVS v2](https://mas.owasp.org/MASVS/)
* [Include Security: EncryptedSharedPreferences está obsoleto y qué usar](https://blog.includesecurity.com/2026/08/encryptedsharedpreferences-is-dead-heres-what-you-should-use-instead/)
* [Google Tink](https://developers.google.com/tink)
* [yt-dlp en GitHub](https://github.com/yt-dlp/yt-dlp)
