# ADR 0010 — Fase 5: Automix tipo DJ

**Estado:** aceptada · 2026-10-28

## Contexto
El extra "Automix tipo DJ" del plan (Fase 5): el motor Rust detecta intro y outro de cada pista (energía + pulsos) y
elige el punto de mezcla; el tempo se iguala con `PlaybackParameters` de Media3 (Sonic: cambia la velocidad sin
cambiar el tono, máximo ±8 %); la cola se ordena por tonalidad compatible en la rueda Camelot; la mezcla es un
crossfade de potencia constante; y se activa con una opción local (feature flag).

## Decisiones

### Estructura en el motor Rust (`structure.rs`)
- El análisis recorre la pista **entera** una sola vez: guarda la ventana central (como antes) y una envolvente RMS
  cada 10 ms, sin guardar audio. La sonoridad (LUFS) ahora también es de la canción completa. Pistas de más de
  15 min (sesiones, podcasts) siguen saltando al centro: no se mezclan con Automix.
- Comienzo del sonido sobre la energía sin suavizar (el promedio de 1 s lo veía medio segundo antes); final cuando
  el nivel cae 3 dB bajo el típico; ataques como subidas de energía alineadas a su paso (sin sesgo de 10 ms).
- La fase del pulso se busca **cerca de cada punto de mezcla** (no se extrapola desde el centro: un error de tempo de
  0.5 % se convierte en un segundo de desfase en 3 minutos).
- Resultado por canción: `mix_in` (primer pulso con sonido), `mix_out` (pulso donde empezar a irse: al empezar el
  final, o con lugar para todo el fundido si la canción termina de golpe; nunca antes de la mitad) y el fundido
  sugerido (16 pulsos, 6–16 s). Guardado en `track_features` (base de datos v5, columnas opcionales);
  `ANALYSIS_VERSION` = 3 para que todo se vuelva a analizar solo.

### Reproducción (`AutomixPolicy` + `Crossfader`)
- El plan se calcula al cambiar la canción actual o la siguiente (la cola se puede reordenar). La mezcla empieza en
  `mix_out` de la que se va; la siguiente entra en su `mix_in` (sin el silencio inicial) con la velocidad que iguala
  el tempo si basta con ±8 % (también contra doble o mitad); al terminar el fundido vuelve a su velocidad en 8 s.
- Sin análisis de la que se va, Automix funde igual al final (el fundido de Ajustes o 6 s).
- Se reutiliza el crossfade existente (reproductor auxiliar para la cola de la que se va, misma sesión de audio y
  curvas de potencia constante) en vez de un `AudioProcessor`: con salida en coma flotante Media3 salta los
  procesadores propios (ADR 0008).
- La velocidad elegida por el usuario se respeta: el ajuste de tempo se multiplica sobre ella.

### Cola y opción
- "Ordenar para mezclar" en la cola (solo con Automix): desde la canción actual, cada paso elige la que mejor encaja
  por tonalidad (Camelot), tempo (±8 %) y energía; las que no tienen análisis van al final.
- Interruptor en Ajustes → Reproducción, apagado por defecto.

## Verificación
Dos canciones generadas (120 BPM La menor y 124 BPM Do mayor con 1.5 s de silencio inicial): el motor mide 120.1 y
123.8 BPM, entradas en 0 ms y 1500 ms y salidas sobre la rejilla de pulsos. En el emulador:
`Automix en 61005 ms: entra en 1500 ms, fundido 7996 ms, velocidad 0.9698`, y la velocidad vuelve a 1.0.

## Consecuencias
- El análisis tarda más por canción (decodifica la pista completa), pero sigue en segundo plano y cargando.
- Las canciones en línea analizadas con una muestra parcial no tienen puntos de mezcla: entran con fundido simple.
