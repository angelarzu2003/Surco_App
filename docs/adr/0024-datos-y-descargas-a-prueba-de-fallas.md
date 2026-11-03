# ADR 0024: una falla pasajera no borra datos ni corta descargas

Estado: aceptada (versión 1.8.0).

## Problema

- **Datos.** `PassphraseVault` trataba igual "el Keystore no respondió" y "la clave ya no existe": en ambos generaba
  una clave nueva y `DatabaseModule` borraba la base, con listas e historial. Los ajustes tenían la misma causa:
  `ReplaceFileCorruptionHandler` los restablecía.
- **Descargas.** `DownloadWorker` daba por terminado un archivo con una respuesta 206 corta y nunca comprobaba el
  tamaño final; el tamaño anunciado por la fuente, que puede ser aproximado, también podía cortarlo antes de tiempo.
  Una falla de red repetía toda la descarga. `VideoDownloadWorker` tenía los mismos defectos, y además un 200 a mitad
  de camino agregaba el archivo completo a lo ya escrito.

## Decisión

- **Se abre el Keystore antes de tocar nada** (`openWithKeystore`, con dos reintentos breves). Si no responde, se lanza
  `KeystoreUnavailableException` y no cambia ningún archivo. La app puede cerrarse, pero al volver a abrir lee lo mismo:
  se prefiere fallar a perder datos.
- **Solo un descifrado fallido con el juego de claves ya abierto cuenta como clave perdida**, porque ese descifrado es
  local y determinista. Aun así, la clave y la base se apartan con el sufijo `.lost` (la última vez) en vez de borrarse.
  `.lost` queda en carpetas excluidas de los respaldos.
- **`RangedTransfer` (core:domain) es la única lógica de descarga por bloques**, compartida por audio y video: el total
  lo dice el servidor (`Content-Range` o `Content-Length`), un bloque corto no termina si falta algo, una falla de red
  sigue desde el último byte escrito y al final se comprueba el tamaño. El tamaño anunciado por la fuente solo se usa
  si el servidor no da ninguno, con 10 % de margen.
- **El destino solo avanza**: como el cifrado es en orden, seguir desde el último byte vale también para archivos
  cifrados. Si falló el destino (no la red), no se continúa.

## También corregido

Al probar en un emulador con Android 14, la 1.7.1 se cerraba al abrir si tenía el permiso de música: esa imagen rechaza
la columna `bits_per_sample` con `IllegalArgumentException`. El escaneo ahora repite la consulta sin las columnas
opcionales de calidad.

## Límites

- La falla del Keystore se simula en la JVM: en emulador solo se probó el arranque normal, y nada en un teléfono real.
- Quien llame debe aceptar que `KeystoreUnavailableException` llegue hasta arriba: hoy la app se cierra y reintenta al
  volver a abrirla, sin pantalla propia para ese caso.
- Si la clave maestra se perdió de verdad, Tink no puede abrir el juego de claves y la app sigue sin arrancar hasta
  borrar sus datos, igual que antes de este cambio (por lectura de `AndroidKeysetManager`). No se tocó porque distinguir
  ese caso exige un teléfono donde reproducirlo.
- No hay aviso en pantalla cuando una base queda apartada.
