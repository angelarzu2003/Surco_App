# ADR 0009 — Fase 4: recomendador en el teléfono y motor en Rust

**Estado:** aceptada · 2026-10-25

## Contexto
La Fase 4 del plan es el "Motor de recomendación": características de audio por canción, señales de comportamiento
con decaimiento, grupos de gusto, sesión, candidatas locales y en línea, ranking con MMR y bandido, arranque en frío
y la pantalla "Tus datos". El plan pide que el análisis de audio y las operaciones de vectores corran en Rust,
unido a Kotlin con UniFFI, y que todo el perfil viva en el teléfono.

## Decisiones

### Motor nativo: `:engine:audio-analysis` (crate `rust/`)
- **Symphonia 0.6** decodifica FLAC, MP3, AAC/M4A, ALAC, WAV y Ogg Vorbis; **RealFFT** calcula el espectro.
  Se analizan los **30 s centrales**, en bloques, sin cargar el archivo entero.
- Todo se calcula **a la frecuencia original** (ventana de 2048/4096/8192 según 44.1–48/96/192 kHz) en vez de
  remuestrear: así no hace falta Rubato y el corte espectral de un FLAC convertido desde MP3 sigue visible.
- Características: tempo (autocorrelación de la envolvente de onsets con preferencia suave por 120 BPM), tonalidad
  (chroma con picos interpolados + perfiles de Krumhansl–Kessler), sonoridad integrada **BS.1770-4** (filtro K
  con los coeficientes exactos de la norma, compuertas −70 LUFS y −10 LU), energía, brillo, corte espectral y
  marcas `suspectedLossy` / `suspectedUpsampled` (base de "posible conversión desde MP3").
- **Embedding de 64 dimensiones hecho a mano** (MFCC media/desviación, chroma relativa a la tónica, reparto de
  energía por bandas, ritmo, dinámica, deltas de MFCC) en vez del modelo Essentia/LiteRT del plan: el modelo pesa
  decenas de MB y su licencia (CC BY-NC-SA) no es clara para empaquetarlo. `ANALYSIS_VERSION` permite cambiarlo
  después: lo analizado con otra versión se vuelve a analizar solo.
- **Índice de vectores** (`VectorIndex`): estandariza cada dimensión con la biblioteca, normaliza a norma 1 y guarda
  **int8** (64 × 10 000 canciones = 640 KB). Ofrece coseno, media ponderada, **k-means esférico ponderado** (k por
  silueta simplificada, O(n·k)) y **MMR**. Los datos grandes cruzan como `ByteArray` (f32 little-endian), no como
  `List<Float>`.
- Perfil `release` con `opt-level = "z"`, LTO, `panic = "abort"` y `strip`: ~1,7 MB por ABI. Se empaquetan solo
  **arm64-v8a** (teléfono) y **x86_64** (emulador); `-Psonora.abis=…` cambia la lista y la app filtra las mismas
  ABIs para que nunca se instale donde falta el motor.
- Gradle: plugin de convención `sonora.android.rust` (cargo-ndk para cada ABI, librería de escritorio para las
  pruebas JVM con JNA, y enlaces Kotlin con `uniffi-bindgen` en modo librería). Reglas R8 para JNA y los enlaces.

### Formatos que Symphonia no trae (Opus)
Si Symphonia responde "códec no soportado", Kotlin decodifica la ventana central con **MediaCodec** y Rust analiza
ese PCM (`analyze_pcm`). Cubre `.opus` locales y descargas webm/opus de YouTube sin sumar bytes al APK.

### Archivos de MediaStore: descriptor, no ruta
Reabrir `/proc/self/fd/N` falla con "Permission denied" en el almacenamiento FUSE de Android. Kotlin abre el
`content://` con el `ContentResolver` y entrega el descriptor (`detachFd`); Rust lo toma y lo cierra.

### Análisis en segundo plano
`AnalysisWorker` (WorkManager) analiza en tandas lo que está en el teléfono (locales y descargas) sin
características de la versión actual. Periódico **cargando y en reposo** (plan) y una pasada al abrir la app.
Los fallos se recuerdan por versión (permanentes para formatos imposibles); "Analizar ahora" en Tus datos los
reintenta.

### Recomendador: `:engine:recommender` (Kotlin)
- **Señales** con los pesos del plan (Me gusta +3, lista/descarga +2, repetir +1.5, completa +1, parcial +0.3,
  salto tardío −0.5, salto temprano −1.5, No me gusta −3) y decaimiento `w = s · 2^(−Δt/30 días)`.
- **Grupos de gusto**: k-means (3–8) sobre lo que tiene peso positivo, con al menos ~4 canciones por grupo; cada
  grupo se nombra con sus dos artistas más pesados. **Sesión**: media móvil exponencial de las últimas 10 canciones
  sin pausas de más de 30 min.
- **Candidatas**: toda la biblioteca analizada; en línea, búsquedas por los artistas top y semillas, tendencias de
  tus géneros y un **10 % de exploración** con géneros vecinos. Las búsquedas solo envían un nombre de artista o un
  género, nunca el historial. Sin red solo se usa lo del teléfono.
- **Ranking**: `0.45·sim_largo + 0.30·sim_sesión + 0.10·popularidad + 0.15·novedad − penalizaciones` (sonó en
  48 h; más de 2 seguidas del mismo artista; "No me gusta" se excluye). Las canciones en línea sin análisis usan
  afinidad por artista y género. **MMR** (λ = 0.7) para que la lista no sean canciones casi iguales.
- **Bandido (Thompson sampling)** con cuatro juegos de pesos (base, sesión, descubrimiento, familiar). Las
  canciones de listas del recomendador viajan marcadas en el id de la cola (`track:42#r-…`) para que el registro
  de escuchas sepa su origen; no saltarla antes de la mitad premia al brazo que la eligió.
- **Radio**: parecidas a la semilla y orden greedy que premia tempo dentro de ±8 % (también doble/mitad) y
  tonalidad compatible en la **rueda Camelot**.
- **Estados de ánimo** (Energía, Relax, Concentración, Fiesta) por rangos de energía y tempo; si la biblioteca no
  alcanza, tendencias de un género afín (nunca la lista general de Audius cuando el género no existe allí).

### Arranque en frío y privacidad
Sin perfil, Inicio invita a elegir 3–5 artistas y géneros; cuentan como un "Me gusta" fresco. "Tus datos" muestra
escuchas, Me gusta, grupos, artistas que más pesan, semillas y el progreso del análisis; permite pausar el
historial (no se registra nada ni aprende el bandido), cambiar gustos y borrar historial y perfil (las listas,
descargas y Me gusta se quedan). El menú ⋮ explica por qué se recomendó cada canción.

### Base de datos v4 y clave cruda de SQLCipher
Tablas nuevas (`track_features` con embedding en float16, `analysis_failures`, `taste_clusters`, `taste_seeds`,
`bandit_arms`, `served_recommendations`) con migración automática 3 → 4.
Al medir el arranque se vio que SQLCipher repetía **PBKDF2 (256 000 iteraciones) por cada conexión** del grupo de
lectura: varios segundos en Inicio. Como la clave ya son 256 bits aleatorios protegidos por el Keystore, la base usa
ahora una **clave cruda** (`x'…'`, sin derivación). Las bases existentes se migran una vez con `PRAGMA rekey`
(transaccional); si falla, se sigue con la clave anterior y se reintenta.

## Consecuencias
- El APK release pasa de ~11,5 a ~13,5 MB (motor nativo + JNA, dos ABIs).
- Las pruebas del recomendador usan un `FakeVectorEngine` en Kotlin; las del motor llaman al Rust real compilado
  para la máquina (JNA). CI instala Rust, cargo-ndk y el NDK, y corre `clippy -D warnings` y `cargo test`.
- Pendiente: Last.fm como fuente de candidatas (necesita clave del usuario).

## Correcciones posteriores (2026-10-27)
- **Normalización a −14 LUFS** (plan): sin etiqueta ReplayGain se usa la sonoridad que midió el motor; las
  etiquetas (referencia −18 LUFS) se llevan a la misma meta para que no haya saltos entre canciones.
- **"Posible conversión desde MP3"** en el indicador de calidad y en su hoja (corte medido, MP3 128 / 320-AAC /
  remuestreado). Al probarlo con un WAV real de 16 bits apareció un error: el piso de ruido de cuantización contaba
  como contenido hasta Nyquist. El corte ahora exige superar ese piso (si está > 40 dB bajo el nivel medio);
  `ANALYSIS_VERSION` = 2 para que todo se vuelva a analizar solo.
- **Canciones en línea analizadas la primera vez que suenan** (plan): con red sin límite de datos, el trabajo baja
  ~45 s del comienzo del stream (pedido de rango, ≤ 4 MB), Rust lo analiza sin saltar al centro
  (`analyze_partial_file`) y el archivo se borra. Entran al perfil y, con red, como candidatas.
- **Artistas similares** con MusicBrainz (nombre → MBID, ≤ 1 consulta/s) y ListenBrainz (escuchas de su
  comunidad), sin clave; motivo propio "Se parece a X, que escuchas".
- **Perfil por franja horaria**: sin sesión en curso se usa lo que sueles oír a esta hora (madrugada, mañana, tarde,
  noche) si hay al menos 5 escuchas analizadas en esa franja.
- Lo que llega a la biblioteca con la app abierta se analiza sin esperar a la carga; el contador "X de N" solo
  cuenta canciones del teléfono.
