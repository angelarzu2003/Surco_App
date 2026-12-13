# ADR 0008 — Fase 3: audio de alta calidad, opciones de calidad y letras

**Estado:** aceptada · 2026-10-25

## Contexto
La Fase 3 del plan cubre "Audio de alta calidad y codecs Bluetooth", el "Indicador de calidad al reproducir",
"Buscar canción y opciones de calidad" y el extra "Letras y karaoke". Al implementarla aparecieron límites de la
plataforma que cambian cómo se hace cada parte.

## Decisiones

### Perfiles de calidad
Ajustes → Calidad de audio tiene un perfil para escuchar en línea y otro para descargar (Máxima, Alta, Equilibrada,
Ahorro, Automática). `CandidateSelector` elige entre los formatos que entregó el plan que respondió; "Automática"
usa Alta con Wi-Fi y Equilibrada con datos móviles (`NetworkStatus.isMetered`).

### Codec Bluetooth: se muestran los soportados, no el activo
Android no deja a una app normal leer el codec negociado (`getCodecStatus` es de sistema). Lo público, desde
Android 15 y con el permiso `BLUETOOTH_CONNECT`, es `BluetoothA2dp.getSupportedCodecTypes()`: los codecs que
soporta el teléfono. La hoja de calidad los lista y explica cómo activar LDAC/LHDC en Opciones de desarrollador,
como prevé el plan para cuando "el sistema no lo expone". El permiso se pide solo al tocar ese botón.

### Ecualizador y normalización con `DynamicsProcessing`
En Media3 1.11, `DefaultAudioSink` aplica los `AudioProcessor` propios solo en la ruta de 16-bit: con salida en
coma flotante (la que conserva 24-bit) los salta, y sin ella convierte todo a 16-bit antes de procesar. Por eso:
- El reproductor usa salida en coma flotante (`setEnableAudioFloatOutput(true)`): los archivos Hi-Res ya no se
  recortan a 16-bit.
- El ecualizador de 10 bandas, el limitador y la ganancia de normalización van en un efecto
  `DynamicsProcessing` (Android 9+) sobre la sesión de audio: el sistema lo aplica en coma flotante sobre la
  salida, para todo formato, sin bajar la resolución del archivo. La cola del crossfade comparte la sesión.
- La normalización lee ReplayGain (`REPLAYGAIN_TRACK_GAIN` en Vorbis/FLAC e ID3 TXXX; `R128_TRACK_GAIN` en Opus),
  acotada a −15…+6 dB. Sin etiquetas no se toca el volumen; el análisis LUFS llega con el motor Rust.

### Bit-perfect por USB (Android 14+)
`BitPerfectController` pide un `AudioMixerAttributes` con `MIXER_BEHAVIOR_BIT_PERFECT` a la frecuencia de la
canción cuando hay un DAC USB, y lo libera al desconectarlo. Mientras está activo el ecualizador y la
normalización se pausan (el modo bit-perfect no admite efectos). Requiere el permiso normal
`MODIFY_AUDIO_SETTINGS`. No se pudo probar sin un DAC físico.

### Indicador de calidad real
Para canciones en línea el indicador usa el formato que entregó la cadena (`StreamResolver.lastServed`), no solo
lo que reporta el decodificador, que en Opus/WebM no trae bitrate. Tocarlo abre una hoja con formato, resolución,
tamaño, fuente (y plan de YouTube), salida de audio y, si el archivo es con pérdida, "Buscar mejor versión".

### Opciones de calidad ("Buscar mejor versión")
`QualityOptionsFinder` busca la misma canción (título, artista y duración ±3 s con `TrackMatcher`) en la biblioteca
y en las fuentes activas, resuelve sus formatos (uno por códec) y los ordena de mejor a peor. FLAC se consulta
por separado con el botón «Buscar en FLAC», para no retrasar la carga inicial de las demás calidades. Si se encuentra,
se agrega a las opciones; si no, la pantalla lo indica. El peso sale de la fuente, de un `HEAD` (`Content-Length`) o
se estima (≈). DESCARGAR guarda esa versión y la baja en ese formato.
No se usa MusicBrainz para elegir la versión: los catálogos ya devuelven candidatos y el título muestra si es
"en vivo" o "remaster".

### Letras
LRCLIB (`/api/get` exacto y `/api/search` de respaldo), guardadas en Room (base v3, migración automática) para
verlas sin red; si no hay letra se recuerda 7 días. El parser LRC entiende varias marcas por línea, `[offset]`
y marcas por palabra para el karaoke. Las letras de archivos `.lrc` junto al audio quedan fuera: el permiso
"Música y audio" no da acceso a archivos que no son audio.

## Consecuencias
La salida en coma flotante desactiva el cambio de velocidad por software de Media3 (`Sonic`); cuando llegue la
función de velocidad 0.5×–2× habrá que usar los parámetros de reproducción del `AudioTrack`. El codec Bluetooth
activo no se puede mostrar en ningún teléfono con Android actual.
