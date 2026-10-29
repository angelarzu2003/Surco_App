# ADR 0006 — Diseño minimalista de "vidrio líquido"

**Estado:** aceptada · 2026-10-24 (revisada el mismo día: Haze → Backdrop)

## Contexto
Se pidió un rediseño minimalista con el estilo de vidrio líquido de OriginOS (vivo) y Liquid Glass (Apple):
controles translúcidos que difuminan y **refractan** lo que pasa por detrás, elementos flotantes y mucho aire.
La primera versión usaba Haze (solo desenfoque) y un fondo con manchas de color; en oscuro se veía turbio.

## Decisión
- **Vidrio líquido con [Backdrop](https://github.com/Kyant0/AndroidLiquidGlass) 2.0.1** (`io.github.kyant0:backdrop`).
  Además del desenfoque añade vibrancia, refracción en los bordes (lente, Android 13+), reflejo especular y sombra,
  que es lo que distingue el "vidrio líquido" del vidrio esmerilado. Desenfoque y vibrancia necesitan Android 12+;
  sin `LocalBackdrop` o en Android 11 se dibuja un tinte casi opaco.
- **Vidrio solo en controles y navegación**, como recomiendan las guías de Liquid Glass: barra de navegación,
  mini reproductor, botones circulares de las barras superiores, campo de búsqueda, chip activo y la cápsula de
  controles del reproductor. Listas y tarjetas no llevan vidrio (las tarjetas son un velo de 5 % con borde fino).
  `GlassWeight.Bar` lleva más desenfoque, refracción y velo (70 %) para que el texto se lea sobre cualquier portada;
  `GlassWeight.Control` es más transparente.
- **Dos capas de origen, sin ciclos.** Un elemento no puede refractar la capa de la que forma parte (el
  RenderThread entra en recursión infinita y la app se cae). Por eso:
  - `backgroundBackdrop` registra solo el fondo ambiental; el vidrio dentro de las pantallas lo lee.
  - `backdrop` registra fondo + pantallas; lo leen la barra de navegación y el mini reproductor, que flotan fuera.
  - El reproductor completo tiene su propia capa (su fondo) para su cápsula y botones.
- **Fondo limpio.** Negro profundo (`#0A0A0F`) en oscuro. Si algo suena, su portada muy difuminada ocupa la parte
  de arriba y se funde con el fondo, como Apple Music; sin manchas de color.
- **Minimalismo.** Barras superiores sin fondo, pestaña activa como burbuja que se desliza, chips inactivos como
  texto simple, sliders de pista fina con un punto que crece al arrastrar (`MinimalSlider`), insignias de calidad
  delineadas, títulos semibold y el acento solo en lo importante. Los controles crecen un poco al tocarlos (resorte).

## Consecuencias
Desenfoque y refracción en tiempo real cuestan algo de GPU solo donde hay vidrio. Los controles dentro de las
pantallas refractan el fondo, no el contenido que pasa debajo (las barras superiores no se desplazan, así que casi no
se nota). En Android 11 o anterior el aspecto es un tinte translúcido sin desenfoque. Los valores (desenfoque,
refracción, velos, sombras) viven en `GlassWeight`, `GlassDefaults` y `Dimens`.
