# ADR 0005 — Crossfade con un reproductor auxiliar

**Estado:** aceptada · 2026-10-24

## Contexto
Media3 reproduce las canciones una tras otra en un solo ExoPlayer; no puede sonar el final de una y el
principio de la siguiente a la vez. La sesión, la notificación y Android Auto ven un solo reproductor.

## Decisión
`Crossfader` vigila el reproductor principal. Cuando faltan N segundos (`CrossfadePolicy`), pasa el resto de la
canción actual a un ExoPlayer auxiliar (sin foco de audio) que baja con `cos(t·π/2)`, mientras el principal salta
a la siguiente y sube con `sin(t·π/2)`: la energía total se mantiene constante. Si el usuario pausa o cambia de
canción a mitad del fundido, el auxiliar se pausa o se detiene. El cambio cuenta como escucha completa.

No se mezcla si: está apagado (0 s, reproducción sin pausas), está en pausa, es la última canción, se repite la
misma, o la canción dura menos del doble del fundido.

## Consecuencias
La cola y la notificación siguen funcionando igual. Durante el fundido hay dos decodificadores activos (más batería
solo esos segundos).
