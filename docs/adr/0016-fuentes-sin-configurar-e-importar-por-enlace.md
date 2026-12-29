# ADR 0016: fuentes sin configurar, Internet Archive e importar listas por enlace (1.1.5)

## Contexto
El usuario pidió que los planes B y C funcionen sin escribir una dirección, una alternativa a Jamendo (que pide un
`client_id`), que tocar la pestaña en la que ya está no haga nada, e importar listas de YouTube Music y Spotify por
enlace.

## Decisión
- **Planes B y C automáticos** (`PublicInstances`): sin dirección propia, el Plan B usa servidores públicos de
  Invidious y el C de Piped. Se toma la lista oficial de cada proyecto (api.invidious.io, piped-instances.kavin.rocks;
  6 h en memoria) más unos conocidos por si la lista no responde. Se usa primero el último que funcionó; uno que
  falla descansa 30 min y se prueban hasta 3 por petición. Invidious se pide con `local=true`: el audio pasa por el
  servidor (funciona aunque YouTube bloquee al teléfono). La política de URLs acepta ese audio solo de los dominios de
  servidores conocidos (`example.co.uk` cuenta como dominio de tres partes). Con dirección propia, todo sigue igual.
  Son servidores de voluntarios y se caen seguido (en la prueba, la mayoría de Piped no respondía): el Plan A sigue
  siendo el principal y el D el respaldo final.
- **Internet Archive** (`InternetArchiveProvider`, `TrackSource.ARCHIVE`, encendido por defecto): búsqueda avanzada de
  archive.org en sellos independientes, conciertos (etree) y música general; cada disco se abre con su API de
  metadatos y entrega sus canciones (título, artista, duración, portada, licencia). Al reproducir se ofrece FLAC,
  luego MP3 y Ogg. Sin clave. Jamendo se queda como opción.
- **Pestaña actual**: tocar la pestaña cuya pantalla principal ya se ve no hace nada; desde una subpágina suya o desde
  otra pestaña lleva a su pantalla principal.
- **Importar por enlace** (`PlaylistLinkReader` en `:engine:youtube`, `DefaultPlaylistLinkImporter` en `:core:data`):
  - YouTube y YouTube Music (`…/playlist?list=…`): NewPipe lee la lista completa (con páginas, hasta 500).
  - Spotify (`open.spotify.com/playlist/…`): su página pública para insertar trae nombre, artistas y duraciones sin
    cuenta; cada canción se busca en YouTube Music y se acepta con título, artista y duración (±6 s) o título y
    duración casi exacta.
  - Entrada: "Compartir → Sonora" (intent `SEND` de texto) o Biblioteca → Importar → "Desde un enlace". Corre en el
    alcance de la app con avance visible; al terminar: "Abrir lista" y "Descargar todas".

## Verificación
- Pruebas nuevas: servidores públicos (rotación, `local=true`, dominios), Internet Archive (búsqueda, FLAC primero),
  importador (lista creada, sin red, privada, enlace ajeno) y enlaces de YouTube Music y Spotify.
- En vivo: la lista del usuario "pato 🦆" de YouTube Music, 359 canciones leídas y 358 en la lista (una repetida);
  "Today's Top Hits" de Spotify, 49 de 50 encontradas. En el emulador: compartir el enlace creó la lista y suena.

## Corregido en 1.2.1 ("No se pudo leer la lista" en el teléfono)
En la versión final (R8) las listas de YouTube Music de más de una página fallaban: NewPipe pide las páginas
siguientes con mensajes protobuf-lite (`…youtube.protos.playlist.PlaylistProtobufContinuation`), que leen sus campos
por reflexión, y R8 los había quitado. En el emulador funcionaba porque se probó la compilación de depuración. Se
agregaron reglas en `engine/youtube/consumer-rules.pro` y se probó con la variante `benchmark` (misma reducción que la
final): la lista "pato 🦆" (358 de 359) y "Today's Top Hits" de Spotify (50 de 50), con la app abierta y cerrada.
Las funciones que dependen de reflexión se prueban desde ahora también en `benchmark` antes de entregar.

## Cambio en la 3.0.2: al paso que YouTube aguanta
Las canciones de una lista de Spotify se buscan en YouTube Music una por una, y eso iba tan rápido como contestara. Medido el
28/12/2026: sin pausa, YouTube Music rechaza las búsquedas a las 108 peticiones (51 segundos) y no vuelve a contestar en 15 a 20
minutos; a una cada 2 segundos aguantó las 200 que se hicieron. Con el límite alcanzado, lo que faltaba de la lista se quedaba fuera.

- `SearchPace`: una búsqueda cada 2 segundos, salvo las primeras 5. Con 30 de corrido no bastó: una lista real se cortó a las 70
  peticiones, a los 75 segundos. Cuenta también lo que se busque a mano mientras tanto, que nunca espera.
- El límite cambia y no se publica, así que el paso no es garantía. Si YouTube deja de contestar, la lista entra con lo encontrado, la
  app lo dice y `PlaylistSync.finishLater` vuelve por las que faltan a los 25 minutos, y cada tanto hasta tenerlas. Necesita el enlace
  guardado: no vale para las listas compartidas desde otro Surco ni para los archivos.
- Si no contesta desde el principio, dice que YouTube no contesta en ese momento; antes decía que la lista podía ser privada.
- Vale igual para "Importar de otra app" y las listas compartidas: todas buscan con `SongFinder.find`.
- Al poner al día una lista (`PlaylistLinkReader.read` con `have`) solo se buscan las canciones que no están. Antes se buscaban todas,
  cada semana y por cada lista.
- La página pública de Spotify da como mucho 100 canciones. Para una lista más larga queda el archivo ("Importar de otra app").
