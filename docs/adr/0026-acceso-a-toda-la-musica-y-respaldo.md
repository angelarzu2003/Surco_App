# ADR 0026: acceso a toda la música, respaldo y aviso de actualización

Estado: aceptada (versión 1.8.1). Cambia parte de ADR 0023.

## Decisión

- **Acceso a toda la música al entrar.** Reemplaza el flujo de ADR 0023 (elegir carpetas con el selector) porque el dueño
  prefiere ver todo sin elegir. Se pide `READ_MEDIA_AUDIO` una sola vez al entrar (`FirstRun`). Carpetas y Canciones
  salen de lo que ve MediaStore: todas las carpetas con **música**. El permiso no da acceso a otros archivos. Quien lo
  niegue encuentra en Biblioteca → Carpetas cómo darlo, o elegir una sola carpeta como antes.
- **Respaldo.** "Guardar respaldo" escribe `Descargas/Sonora/sonora-respaldo.json` por MediaStore, sin permisos desde
  Android 10; antes, la opción de elegir dónde guardar. Sobrevive a desinstalar la app. Incluye Me gusta y listas, no
  historial, ajustes ni descargas.
- **Recuperar una sola vez.** Con la app vacía, tras el permiso se ofrece elegir el respaldo. Las canciones del teléfono
  se enlazan por título, artista y duración, así que la música se lee antes de importar. Quien ya tiene Me gusta o listas
  no ve la oferta.
- **El respaldo no se busca solo.** Android no deja a una instalación nueva leer un archivo que no es música sin
  `MANAGE_EXTERNAL_STORAGE`, que da acceso a todo el almacenamiento: se abre el selector cerca de la carpeta y el usuario lo toca.
- **Una copia de hasta 1.8.0 no lleva `"app"`** porque se omitían los valores por defecto. Se valida por `"likes"` o
  `"playlists"`; validar por `"app"` rechazaría todo respaldo de la 1.7.1.
- **Aviso de actualización en un cuadro** con las notas del Release y scroll interno de altura limitada (`UpdateDialog`),
  una vez por versión; después sigue en Ajustes. Solo aplica desde 1.8.1: las versiones anteriores siguen con su aviso breve.

## Límites

- Si el teléfono ya la tenía de antes, la versión 1.7.1 no recibe "Guardar respaldo": usa su "Exportar Me gusta y listas".
- Un respaldo solo enlaza una canción del teléfono si sigue ahí con el mismo título, artista y duración (±3 s).
- Si también hay un aviso de actualización al iniciar desde cero, los dos cuadros pueden coincidir.
