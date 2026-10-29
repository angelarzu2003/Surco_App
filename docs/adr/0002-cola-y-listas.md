# ADR 0002 — Listas con posición fraccional y cola con Media3

**Estado:** aceptada · 2026-10-23

## Decisión
- Cada fila de lista guarda una posición `REAL`. Mover una canción escribe solo esa fila (punto medio entre sus vecinas). Si dos vecinas quedan a menos de `1e-9`, la lista se renumera **en la misma transacción** (el plan sugería un trabajo en segundo plano; hacerlo en línea es más simple y pasa muy rara vez).
- La cola vive en el `MediaSession` de Media3. Cada elemento lleva un id `track:<id>#<uuid>` para que la misma canción pueda estar dos veces. El URI también va en `requestMetadata`, porque Media3 lo descarta al pasar del controlador a la sesión.
- Aleatorio propio: se barajan las canciones que vienen después de la actual y se puede volver al orden original. Así la cola que ve el usuario es la que realmente va a sonar.

## Consecuencias
Reordenar es una sola escritura y la cola visible coincide con la reproducción.
