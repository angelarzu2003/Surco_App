# ADR 0020: 1.5.0, SponsorBlock, audio original y arreglos de los videos

## Contexto
Después de probar los videos (ADR 0019) en su teléfono, el usuario reportó tres cosas: la pantalla completa se
quitaba sola, un video en español se oía en inglés y "atrás" lo sacaba de la app. Además pidió saltar los
patrocinios y que el doblaje automático de YouTube fuera opcional.

## Decisión
- **Pantalla completa**: `PlayerView.setFullscreenButtonState` también llama al oyente del botón. Al entrar a pantalla
  completa, la vista nueva recibía "pantalla completa = sí", el oyente lo tomaba como un toque y volvía a vertical. El
  oyente ahora solo actúa si el estado pedido es distinto del actual. Probado con el giro automático apagado.
- **Atrás**: `VideoActivity` vive en la misma tarea que Sonora (sin `taskAffinity` propia, `singleTop`) y se abre con
  `FLAG_ACTIVITY_REORDER_TO_FRONT` (nunca dos pantallas de videos apiladas). Atrás regresa paso a paso: pantalla
  completa → video → búsqueda → Sonora. En la app, las subpantallas vuelven a la anterior, las pestañas a Inicio, y
  solo Inicio sale de la app.
- **Audio original por defecto**: YouTube agrega doblajes (a veces automáticos, con voz artificial) como pistas
  aparte, y el doblaje al inglés solía tener más calidad, así que ganaba. Ahora se agrupa por pista
  (`audioTrackId`), la original va primero y es la que suena. La hoja de calidad muestra la sección "Audio" cuando
  hay más de una pista: la original, después el doblaje al idioma del teléfono y luego el resto, con su nombre en
  el idioma del teléfono. Cambiar de pista sigue desde el mismo segundo.
- **SponsorBlock** (`SponsorBlockSegments`, Ajustes → Avanzado → "Saltar patrocinios", encendido por defecto): salta
  patrocinios, autopromoción y "suscríbete". No se mandan las intros ni los finales. Por privacidad se consulta por
  los 4 primeros caracteres del SHA-256 del id. Llegan los tramos de ~80 videos y aquí se elige el nuestro.
  `SponsorSkipper` pone un mensaje del reproductor al inicio de cada tramo. No se borra al usarse: si regresas, se
  vuelve a saltar. Se vuelve a poner al cambiar de calidad. Los tramos se marcan en la barra de tiempo y al saltar
  se avisa unos segundos ("Patrocinio saltado").

## Consecuencias
- Sin red o con SponsorBlock caído, el video se ve completo (lista vacía, sin error).
- Probado en la variante `benchmark` (R8): pantalla completa con giro bloqueado, la cadena de atrás, pistas de
  audio en un video de MrBeast (original + doblajes) y cambio a un doblaje. La API de SponsorBlock respondió en el
  formato que espera el lector.
