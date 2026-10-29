# ADR 0013 — Extras: visualizador, modo coche y huella acústica

**Estado:** aceptada · 2026-10-28

## Contexto
Tres de los extras "para más adelante" del plan: visualizador de audio en el reproductor, modo coche con botones
grandes y Android Auto completo, y corregir etiquetas de archivos mal nombrados con huella acústica
(AcoustID / Chromaprint).

## Decisiones

### Visualizador
- `android.media.audiofx.Visualizer` sobre la sesión de audio del reproductor (la publica `AudioSessionHolder`): FFT
  del sonido que ya suena, 20 veces por segundo. No se usa un `AudioProcessor` propio porque con salida en coma
  flotante Media3 los salta (ADR 0008).
- Android exige `RECORD_AUDIO` para leer una sesión de audio. Se pide solo al encender el visualizador, con una
  explicación previa ("Sonora no usa el micrófono ni graba nada"). Sin permiso, el resto de la app no cambia.
- 28 bandas en escala logarítmica (40 Hz–16 kHz), en dB con un piso de ruido para que se vea el ritmo; las barras suben
  al instante y bajan suave. Van sobre la parte baja de la portada con un velo, y se recuerdan entre sesiones.

### Modo coche
- Pantalla propia desde el reproductor (botón con forma de auto): fondo negro, textos de 30 sp, botones de 88–128 dp,
  deslizar a los lados cambia de canción y la pantalla no se apaga. Tres atajos: Para ti, Radio de lo que suena y
  Aleatorio de la biblioteca.
- Android Auto: el árbol (`AutoBrowseTree`) ahora tiene Para ti, Tus mixes, Volver a escuchar, Me gusta, Descargas,
  Listas y Canciones; carpetas en cuadrícula y canciones en lista. Tocar una canción pone toda su carpeta desde ahí (la
  carpeta viaja en el id: `track:42#in-recent`), y lo recomendado cuenta como recomendación.
- Búsqueda y voz ("pon … en Sonora"): primero la biblioteca y, si no hay nada, los catálogos en línea.

### Huella acústica ("Corregir etiquetas")
- Motor Rust: `rusty-chromaprint` (el algoritmo de Chromaprint, el de AcoustID, en Rust puro) sobre los primeros
  120 s decodificados con Symphonia, comprimido y en base64 para URL como `fpcalc`; `lofty` escribe título, artista y
  álbum sin tocar el audio. Ambos con licencia MIT/Apache. `paste` (macro de compilación de lofty, sin mantenimiento)
  queda como excepción razonada en `deny.toml`: no va en el APK.
- AcoustID `/v2/lookup` por POST con una clave de **aplicación** (las de usuario, que AcoustID muestra primero, se
  rechazan con el código 4). Sonora trae la suya desde `secrets.properties` (fuera de git, `BuildConfig`): una clave de
  aplicación va dentro del APK por diseño, como la de Picard. La que el usuario escriba en Ajustes tiene prioridad
  (cifrada y apagada en dispositivos no confiables). Solo viajan la huella y la duración. Hasta 5 coincidencias, de mayor
  a menor puntaje, prefiriendo el álbum de estudio.
- Opus (que Symphonia no trae): igual que el análisis (ADR 0009), MediaCodec decodifica los primeros 120 s y Rust saca
  la huella del PCM (`fingerprint_pcm`, idéntica a la del archivo en la prueba). Si nada lo lee, se dice en palabras
  claras en vez del error del decodificador.
- En el menú ⋮ de cada canción del teléfono. Al aplicar, Android 11+ pregunta si Sonora puede modificar ese archivo
  (`MediaStore.createWriteRequest`); después se reescanea la biblioteca. Una clave rechazada se explica en lugar de
  mostrar el código HTTP.

## Verificación
Pruebas nuevas: bandas del espectro (un tono de 1 kHz enciende su banda), árbol de Android Auto (carpetas, cola de
carpeta, búsqueda local y en línea), contrato de AcoustID (orden, artistas con "feat.", álbum, clave inválida, error
del servidor), huella estable y etiquetas escritas (en Rust y llamadas desde Kotlin).

En el emulador: visualizador con permiso y barras moviéndose con la música; modo coche (deslizar cambió de canción,
Radio armó una cola de 14); "Corregir etiquetas" sin clave lo explica, y con una clave de prueba la huella se calculó en
el teléfono y AcoustID respondió "clave inválida", lo que confirma la cadena completa. Con la clave de Sonora incluida, un `.opus` pasó por MediaCodec → Rust → AcoustID
y la respuesta fue válida ("no reconoce esta canción": es un tono de prueba). Android Auto no se puede abrir en
el emulador: queda cubierto por las pruebas y se confirma en un auto o con la app Desktop Head Unit.

## Consecuencias
- La librería nativa crece por lofty y Chromaprint (APK release de ~13,7 a ~16,7 MB con dos ABIs).
- El permiso de grabar audio aparece en la ficha de la app aunque solo se pida al encender el visualizador.
