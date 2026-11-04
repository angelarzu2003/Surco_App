# ADR 0028: estabilidad, rendimiento medido y módulos más chicos

Estado: aceptada (versión 1.8.7).

## Contexto

Antes de la 1.8.7, si la app se cerraba en un teléfono, solo se sabía si el dueño lo contaba. Toda versión llegaba a
todos los teléfonos a la vez y no había forma de obligar a actualizar ante un fallo grave. El rendimiento se había
medido una sola vez (arranque, ADR 0012) y nunca la fluidez. La función de videos mezclaba pantallas, reproductor,
servicio y descargas en un mismo módulo, y `:core:ui` tenía los textos de todas las pantallas.

## Decisión

### Estabilidad

- **Reporte de cierres sin terceros** (`app/crash`). Si la app se cierra por un error de Kotlin o Java, guarda
  versión, modelo, Android y el error en `files/crash/last.txt`. Al abrirla otra vez, pregunta si se quiere compartir el
  reporte (por la hoja de compartir de Android) o descartarlo. Nada sale del teléfono sin ese toque. No lleva canciones,
  listas ni rutas. Un cierre del motor nativo no se registra, porque Android no da oportunidad de guardarlo.
- **Publicación gradual**: `<!-- rollout: N -->` en las notas del Release. Cada teléfono elige al azar, una sola vez, un
  número del 0 al 99, y ve la versión si su número es menor que N.
- **Versión mínima**: `<!-- minima: X.Y.Z -->`. Si la versión instalada es más vieja, el cuadro de actualización no se
  puede cerrar y la versión le llega aunque haya publicación gradual.
- Las dos marcas van después de `<!-- solo-pagina -->`, así que no aparecen en el cuadro de novedades. Las versiones
  anteriores a la 1.8.7 no las leen.

### Rendimiento

- `ScrollBenchmark` (Macrobenchmark, `FrameTimingMetric`) mide la fluidez en Inicio y en Canciones, con "Todos los
  efectos" y con Modo Eco. `StartupBenchmark` mide el arranque en frío con y sin Baseline Profile.
- El Baseline Profile se volvió a generar con el recorrido actual. Ahora cierra la primera ejecución y llega a
  Canciones.
- Resultados: ver [docs/rendimiento.md](../rendimiento.md).

### Mantenimiento

- **`:engine:video`**: reproductor compartido, fuentes y calidades, SponsorBlock, servicio de solo audio, controles
  permitidos y descargas. **`:feature:video`** se queda con las pantallas. El servicio abre la pantalla mediante
  `VideoScreenEntry`, una interfaz del motor que implementa la feature, para que el motor no dependa de las pantallas.
  La función no cambia: mismas fuentes, calidades, PiP, audio con la pantalla apagada y descargas.
- **Textos por módulo**: los que usa una sola pantalla (431) pasaron a su `:feature:*`. En `:core:ui` quedan los
  compartidos. Con clases R no transitivas, un texto ya no se puede usar desde un módulo que no lo declara.

## Consecuencias

- Una descarga de video en curso al instalar la 1.8.7 se pierde, porque cambió el nombre de la clase del trabajo, y
  hay que iniciarla otra vez. Las descargas ya terminadas no se ven afectadas.
- Para publicar de a poco, primero se publica con `rollout: 10`. Si no llegan reportes, se edita la nota a 50 y luego
  a 100.
