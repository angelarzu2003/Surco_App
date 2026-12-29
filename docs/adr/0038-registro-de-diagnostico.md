# ADR 0038: registro de diagnóstico

Estado: aceptada (versión 2.0.46, experimental; este documento se escribió el 1 de diciembre de 2026, después del
código). Cambiada dos veces por el dueño: encendido de fábrica en las dos versiones (2.0.105) y, el 27 de diciembre de
2026, sin interruptor ni sección en Ajustes ("que esté activa por defecto").

## Contexto

El 29/11 el dueño reportó que "la app se está cerrando mucho" en otro teléfono, solo con la experimental y desde la
2.0.45. No había forma de saber por qué sin ese teléfono conectado por ADB. Pidió una opción que "esté recopilando la
información de la experiencia del app" para mandarla a soporte o descargarla.

Restricciones:

- Surco no manda nada a ningún servidor (ADR de privacidad): el registro se queda en el teléfono hasta que la persona
  decide compartirlo.
- No puede llevar datos de la persona: ni canciones, ni búsquedas, ni listas, ni direcciones, ni cuentas.
- No puede crecer sin límite ni hacer esperar a la pantalla.

## Decisión

- **Interfaz** `Diagnostics` (core/domain): `event(área, mensaje)`, `text()` y `clear()`.
- **Implementación** `FileDiagnostics` (core/data):
  - Dos archivos dentro de la app (`diagnostico/registro.txt` y `registro.1.txt`). Al pasar de 1 MB, el actual se
    vuelve el anterior: nunca ocupa más de ~2 MB.
  - Se escribe en un solo hilo aparte; la pantalla no espera.
  - Cada línea pasa por `redact`: se quitan direcciones web, rutas y `content://`. Las líneas se cortan a 2 000
    caracteres.
  - `appendNow` escribe en el mismo hilo, sin Hilt, para el manejador de cierres (la app se está cerrando).
- **Qué se anota:**
  - Pantallas (`AppDiagnostics` en la navegación).
  - Reproducción (`PlaybackDiagnostics`): errores con su código, esperas de más de 2 s y por qué cambió la canción,
    sin decir cuál.
  - Transmisión, problemas (`FileProblemLog` los reenvía), poca memoria, inicio y cierres.
  - La IA de recomendaciones (área "ia", ADR 0035): por qué volvió al algoritmo actual y la comprobación interna.
  - Al abrir, las salidas de Android (`ExitReasons`, Android 11+): fallo del motor nativo, ANR con su traza y fallo al
    iniciar. Se ofrecen para avisar a soporte.
- **Siempre anota**, en la experimental y en la estable: cuando a alguien le falla algo, el registro ya tiene qué pasó sin
  tener que encenderlo y repetirlo. Quien lo había apagado también lo tiene encendido.
- **Cómo sale del teléfono:** solo con "Reportar un problema", que lo adjunta salvo que se quiten los datos técnicos, y
  deja guardar una copia en Descargas. La política de privacidad lo dice así.
- Además, cada cierre se guarda en `Surco[ Exp]/Fallos/` (los últimos 10), si la app tiene el permiso de todos los
  archivos.

## Consecuencias

- Los fallos de otros teléfonos se pueden revisar sin ADB: la persona comparte el registro.
- Escribir cuesta poco: un hilo aparte, líneas cortas y como mucho ~2 MB.
- El filtro `redact` es por patrones. Un mensaje nuevo que lleve un dato de la persona sin forma de URL o ruta pasaría.
  Regla: los mensajes del registro dicen **qué pasó**, nunca **con qué canción, búsqueda o lista**.
- `Surco/Fallos/` queda en el almacenamiento compartido, igual que la carpeta de datos (ADR 0029 y 0034). Solo lleva
  la traza del cierre, sin datos de la persona.
