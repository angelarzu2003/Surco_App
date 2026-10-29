# ADR 0003 — Alcance de la Fase 1 y diferencias con el plan

**Estado:** aceptada · 2026-10-23 · actualizada 2026-10-24

| Tema | Plan | Fase 1 | Motivo |
| --- | --- | --- | --- |
| Calidad del archivo | Symphonia en el motor Rust | Columnas de MediaStore (bits y frecuencia desde Android 14) + `Format` de Media3 | El motor Rust llega con el recomendador; falta instalar el NDK. |
| Escaneo | WorkManager | `ContentObserver` + corrutina | Leer MediaStore tarda poco; WorkManager queda para el análisis de audio. |
| Barra inferior | Inicio · Explorar · Biblioteca · Descargas | Inicio · Biblioteca | Explorar y Descargas necesitan fuentes en línea. |
| Crossfade | `AudioProcessor` (con Automix) | Segundo ExoPlayer para la cola de la canción saliente | Ver ADR 0005. Automix (Fase 5) puede reemplazarlo. |
| Detekt | 1.x | 2.0.0-alpha.6 | Detekt 1.23 no analiza Kotlin 2.4. Revisar al salir la 2.0 estable. |
| Fuentes de YouTube (planes A–D) | Módulo propio | Fase de streaming | Se implementan como describe el plan, en su propio módulo. |
