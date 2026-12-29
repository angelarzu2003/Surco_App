# ADR 0029: carpeta Sonora, datos que sobreviven a desinstalar

Estado: aceptada (versión 1.9.0, sin publicar).

## Contexto

Todo lo del usuario (Me gusta, listas, historial, ajustes y descargas) vivía dentro de la app. Al desinstalarla, o al
pasar de la estable a otra instalación, se perdía. El respaldo manual de ADR 0026 lo arreglaba a medias: había que
acordarse de guardarlo y, al reinstalar, buscar el archivo a mano, porque Android no deja que una instalación nueva lo
encuentre por su cuenta. El dueño pidió una carpeta propia que sobreviva y, al reinstalar, un cuadro "Usar datos de
usuario guardados".

## Decisión

- **Permiso "Acceso a todos los archivos"** (`MANAGE_EXTERNAL_STORAGE`, Android 11+). En Android 8–10 se usa el permiso
  de almacenamiento (`WRITE_EXTERNAL_STORAGE` hasta la 29, con `requestLegacyExternalStorage`). Es la única forma de que
  una instalación nueva lea lo que escribió la anterior. Sin el permiso, todo funciona como en la 1.8.7.
- **Carpeta** `Sonora/` en la raíz del almacenamiento (`Sonora Exp/` en la variante experimental, para no mezclar):
  - `datos/sonora-datos.json`: formato v2. Lleva `likes` y `playlists` iguales al respaldo de siempre, así que "Recuperar
    respaldo" también lo lee. Además: `tracks` + `history` (las últimas 5 000 escuchas; cada escucha apunta a su canción
    por posición), `settings` (solo gustos: tema, Modo Eco, colores, mezcla, videos; nunca claves ni servidores) y
    `savedAt`.
  - `datos/anteriores/`: una copia por día; quedan 3.
  - `Descargas/`: solo si el usuario lo eligió.
- **Guardado** (`SonoraDataFolder`, en `:core:data`): 5 s después de cada cambio de Me gusta, listas o ajustes (los
  seguidos se juntan), cada 15 minutos (por el historial) y al salir de la app (`MainActivity.onStop`). Se escribe en
  un `.tmp`, se sincroniza y se renombra.
- **No se pisa lo guardado**: el guardado automático no escribe hasta que se decide qué hacer con los datos que ya
  había (`restoreOffered`). Una instalación nueva y vacía no puede borrar los datos de la anterior.
- **Primer arranque** (`FirstRunViewModel`), una vez cada cosa: permiso de archivos → permiso de música → si la app
  está vacía y hay datos guardados, el cuadro **"Usar datos de usuario guardados"** con *Usar datos existentes* / *No,
  iniciar desde 0* (si no hay datos, el respaldo manual de siempre) → "¿Dónde guardar las descargas?".
  - *Usar datos existentes*: lee la música, recupera Me gusta, listas, historial (solo si la app no tiene escuchas, para
    no duplicar) y ajustes, y vuelve a enlazar las descargas que existen en `Sonora/Descargas`.
  - *No, iniciar desde 0*: renombra `datos/` a `datos-apartados-<fecha>/`. No borra nada.
- **Descargas en la carpeta**: sin cifrar (la idea es que sirvan sin la app). El nombre sigue siendo `fuente_id`
  (`DownloadNames`, ahora en el dominio): nunca el título como ruta, y así se reconocen al reinstalar. El `.part` va en
  la misma carpeta que el archivo final, porque no se puede renombrar entre la memoria privada y la compartida.
- **Ajustes → Tus datos → Carpeta Sonora**: estado del permiso (tocar lo pide), interruptor de descargas y "Guardar
  ahora".

## Consecuencias

- Google Play restringe `MANAGE_EXTERNAL_STORAGE`. Sonora no se publica ahí: se distribuye por GitHub.
- Las descargas en la carpeta las puede leer cualquier app con acceso a archivos. Por eso se pregunta y por eso, si se
  elige la opción privada, siguen cifradas.
- Si el usuario niega el permiso al principio y lo da después en Ajustes, la carpeta empieza a guardar los datos de
  esta instalación. Si tenía datos de otra instalación, se pisan, pero la copia del día queda en `anteriores/`.
- Pruebas: `SonoraDataFolderTest` (reinstalar y recuperar, historial sin duplicar, apartar sin borrar, rotación,
  copias v1, archivo dañado, sin permiso, descargas) y `FirstRunViewModelTest` (orden de las preguntas y no escribir
  antes de decidir).

## Cambio en la 2.0.69

El dueño pidió las canciones sueltas en la carpeta, sin subcarpeta: `Surco/` (estable) y `Surco Exp/` (experimental). Van
ahí sin preguntar, salvo que se apague o se pidan cifradas. Al abrir, `DownloadMover` junta las de la memoria privada y
las de `Descargas/` y `downloads/`.
El ajuste guardado cambió de nombre (`downloadsInFolder`): lo respondido antes no cuenta. Las dos versiones pueden estar
instaladas a la vez: cada una usa solo su carpeta y el escáner no muestra como música del teléfono las descargas de
ninguna (salvo las que ya tengan Me gusta o estén en una lista), para que una no altere las pruebas de la otra.

## Cambio en la 3.0.2

El sonido de YouTube viene en WebM. Con la extensión `.webm`, Android lo cuenta como video aunque solo traiga sonido, y la
galería enseñaba la carpeta `Surco` llena de videos en negro (reportado en un Xiaomi con Android 13). Probado con el mismo
archivo en Android 16: `.webm` queda como video, `.weba` no se reconoce y `.mka`, `.opus` y `.ogg` quedan como música.

- Se guarda como `.mka` (`DownloadNames.saved`). WebM es Matroska: por dentro es el mismo archivo.
- Las que ya estaban se renombran al abrir la app (`gatherDownloads`): primero el archivo y después el registro, buscando
  por nombre, como con las subcarpetas. Luego se le avisa al teléfono para que la galería se entere.
- No se usó `.nomedia`: escondería de los otros reproductores las que ya se ven como música, y la música que el usuario
  ponga en esa carpeta dejaría de salir en Surco.
- Las cifradas (`.webm.senc`) están en la memoria privada, donde la galería no entra, y conservan su nombre.
