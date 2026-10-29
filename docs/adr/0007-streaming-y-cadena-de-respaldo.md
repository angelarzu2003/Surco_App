# ADR 0007 — Streaming, proveedores y cadena de respaldo A–D

**Estado:** aceptada · 2026-10-24

## Contexto
La fase de streaming agrega música en línea: Audius y Jamendo (catálogos abiertos con API) y YouTube con la cadena
de respaldo A–D con autorreparación descrita en el plan. La app es de uso personal y no se publica.

## Decisión

### Capas y módulos
- `:core:domain` define los contratos: `SourceProvider` (buscar, tendencias, resolver audio), `RemoteTrack`,
  `StreamCandidate`, `StreamResolver`, `OnlineCatalog`, `DownloadRepository` y `ProviderHealthRepository`.
- `:engine:streaming` implementa los proveedores Audius, Jamendo, yt-dlp (Plan B) y Piped (Plan C), la cadena con
  interruptores y puntaje, el catálogo en línea y las descargas (WorkManager). Usa OkHttp + kotlinx.serialization
  directamente en vez de Retrofit: son pocos endpoints y así no hay reflexión ni otra dependencia.
- `:engine:youtube` aísla NewPipe Extractor (Plan A, GPLv3), como pide el plan: quitar ese módulo deja la app
  funcionando con el resto de los planes.
- `:core:data` guarda en Room las pistas en línea que el usuario toca, las descargas y los eventos de salud.
- `:engine:playback` reproduce las pistas en línea con un `ResolvingDataSource` y una caché `SimpleCache`.

### Pistas en línea en la base
Una pista en línea se guarda en `tracks` (con `source` = audius/jamendo/youtube y su id en `sourceId`) solo cuando
el usuario la reproduce, le da "Me gusta", la agrega a una lista o la descarga. Su `uri` es estable:
`sonora://<fuente>/<id>`; la URL real del audio se resuelve al reproducir porque caduca. Así funcionan sin cambios
las listas, la cola, el historial, "Me gusta" y Android Auto.

La biblioteca (canciones, álbumes, artistas, géneros, carpetas, búsqueda local) muestra solo archivos locales y
descargas; lo escuchado en línea aparece en "Volver a escuchar", en "Me gusta" y en las listas.

### Cadena de resolución
1. **Plan 0**: descarga completa en el teléfono o, si la red falla, lo que haya en la caché.
2. **Proveedores de la fuente**: Audius o Jamendo para sus pistas; para YouTube, NewPipe (A), yt-dlp (B) y
   Piped (C), ordenados por puntaje (`0.6·éxito_24h + 0.3·(1 − latencia_norm) + 0.1·calidad_norm`).
3. **Plan D (respaldo)**: la misma canción en otra fuente (biblioteca local, Audius, Jamendo), aceptada solo si
   título y artista coinciden y la duración difiere ≤ 3 s.

Cada intento tiene 3 s de límite. El primer intento de cada plan en el proceso tiene 10 s: en la prueba real,
NewPipe en frío (descarga y analiza el reproductor de YouTube con Rhino) superaba los 3 s y la cadena lo descartaba
sin motivo. Las descargas usan 20 s por plan porque nadie está esperando a que suene. Tres fallos seguidos abren el interruptor del proveedor 15 min; después pasa una
sola petición de prueba. Los eventos se guardan 24 h en `provider_events` para el puntaje y la pantalla Diagnóstico.
La URL resuelta se guarda en memoria con su caducidad y se renueva antes; la canción actual y las 2 siguientes se
resuelven por adelantado. Si el audio falla a mitad de canción (403/410 o corte), se invalida esa URL, el proveedor
suma un fallo y el reproductor se vuelve a preparar en el mismo segundo con el siguiente plan.

Todos los números viven en `StreamingConfig` y `ResilienceConfig`.

### Configuración y secretos
Nada va en el código ni en el APK: el `client_id` de Jamendo, la URL y el token del servicio yt-dlp y la instancia
de Piped se escriben en Ajustes y se guardan cifrados (Tink). Sin `client_id`, Jamendo se apaga solo. El servicio
yt-dlp (`tools/ytdlp-service`) se publica por Tailscale con HTTPS (`tailscale serve`), así se mantiene
`cleartextTrafficPermitted="false"`.

### Descargas
WorkManager, en el almacenamiento privado de la app, con nombres generados desde la fuente y el id (nunca el
título). Opción "solo con Wi-Fi" activada por defecto. Jamendo descarga su archivo oficial (FLAC si lo ofrece)
cuando la licencia lo permite.

## Consecuencias
Las pistas en línea dependen de servicios de terceros que cambian; la cadena y el Diagnóstico lo hacen visible y
reparable sin tocar el código. NewPipe Extractor se actualiza seguido: cambiar su versión es una línea en el
catálogo de versiones. La caché y las descargas ocupan espacio: el tamaño de la caché se elige en Ajustes.
