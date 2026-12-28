# ADR 0015: versión experimental de la interfaz

## Contexto
El usuario pidió seis mejoras de interfaz (carga con esqueletos, jerarquía visual, consistencia, accesibilidad,
estados de interfaz y de interacción) como una versión experimental que pueda probar en su teléfono y abandonar sin
perder la estable.

## Decisión
- **Rama `experimental/ui`** y **tipo de compilación `experimental`**: igual que release, pero con
  `applicationIdSuffix = ".experimental"`. En el teléfono es otra app, "Sonora Exp" (ícono sobre morado), que se instala
  junto a la estable. Volver atrás = desinstalarla. Tiene su propia biblioteca (escanea de nuevo; los Me gusta y listas
  de la estable no se comparten). `main` sigue siendo la versión estable.
- **Estados de interacción** (`glass/InteractionStates.kt`): los controles de vidrio no usan el "ripple" de Material;
  ahora muestran foco (contorno de 2 dp en el acento, para teclado y control por botones), puntero encima (velo leve) y
  deshabilitado (38 %, sin respuesta) además del "presionado" que ya tenían. `LiquidButton` acepta `enabled`.
- **Consistencia** (`component/SonoraComponents.kt`): `PrimaryButton` (vidrio con el acento, una acción principal por
  pantalla), `SecondaryButton`, `SonoraDialog`, `SonoraSheet` y `SonoraTextField`, con las esquinas del vidrio y el
  fondo elevado del tema (Claro, Oscuro, Rosa, "Tu color"). Las pantallas ya no usan `AlertDialog`,
  `ModalBottomSheet`, `OutlinedTextField`, `Button` ni `FilledTonalButton` de Material directamente.
- **Hojas que dejaban de responder** (27/12/2026): con Material3 1.5.0, si una hoja cambia de alto mientras termina de
  acomodarse, `SheetState.isAnimationRunning` se queda en `true` para siempre (`updateAnchors` anota un destino que nadie
  borra) y cada toque se toma como el inicio de un arrastre. Pasaba siempre en el menú ⋮ abierto del todo: al llegar
  arriba se le sumaba el alto de la barra de estado. `SonoraSheet` ahora termina debajo de esa barra y, si queda «en
  movimiento» sin moverse, la suelta. Lo cuida `SonoraSheetTest`. No se arregla actualizando: es la última versión estable.
- **Accesibilidad**:
  - Botón redondo de vidrio con área táctil de 48 dp (el vidrio sigue midiendo 44).
  - Fila de canción con estado para TalkBack ("Sonando ahora", "No disponible sin conexión") y "Más opciones" como
    acción de la fila.
  - Me gusta / No me gusta como interruptores ("activado").
  - Con letra al 200 %: las filas de "Para ti" crecen (hasta 1.7×) y las etiquetas de la barra inferior se limitan a
    1.3× para no cortarse.
- **Esqueletos** (`component/Skeleton.kt`): bloques con la forma del contenido que laten suave (quietos con "Quitar
  animaciones"), anunciados una vez como "Cargando", que aparecen solo si la carga pasa de 150 ms. Reemplazan a las
  ruedas en Inicio, Explorar, Biblioteca, álbum/artista, listas, Mix, letras, opciones de calidad, búsqueda en línea,
  resumen y diagnóstico. Las portadas laten mientras se descargan; la nota musical queda para "sin portada". Las
  ruedas que miden una tarea (descargas, escaneo, búsqueda de carátulas, mini reproductor) se quedan.
- **Estados de interfaz**: la búsqueda en línea, sin red o con un catálogo caído, ofrece "Reintentar" (Explorar ya lo
  tenía). Los demás estados vacíos, errores de reproducción y avisos con "Deshacer" ya existían.
- **Jerarquía**: 17 textos recortados (Ajustes, estados vacíos, permisos, avisos); los diálogos de confirmación
  conservan su detalle. Un botón principal por pantalla.

## Capturas en los 4 temas
- Roborazzi 1.76.0 en `:core:ui` (`ComponentScreenshotTest`): una galería de los componentes compartidos (botones en sus
  estados, chips, botón de ícono, campo de texto, filas de canción, esqueleto y estado vacío) en Oscuro, Claro, Rosa y
  "Tu color". Las de referencia están en `core/ui/src/test/screenshots`.
- `gradlew :core:ui:recordRoborazziDebug` las vuelve a guardar; `verifyRoborazziDebug` falla si algo cambió de aspecto.
- La prueba pone "Quitar animaciones" (escala 0): sin eso, el latido infinito del esqueleto deja la captura esperando.
- Las capturas encontraron un error: el botón deshabilitado solo atenuaba el texto, no el vidrio. Ahora los estados
  de interacción van antes del vidrio y lo incluyen.

## Verificación
279 pruebas (3 de accesibilidad y estados, 4 capturas), detekt y lint limpios. En el emulador: "Sonora Exp" instalada junto
a la estable, tema oscuro, Ajustes con textos cortos y letra al 200 %.
