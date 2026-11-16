# Surco: mejoras de seguridad y rendimiento

Guía de implementación para un agente de código. Cada mejora dice qué está mal, dónde, cómo arreglarlo bien, qué
trampas evitar y cómo comprobar que quedó.

- Base analizada: rama `surco-2.0` / `experimental/ui`, commit `69cc84b` (versión 2.0.24, versionCode 224).
- Fecha del análisis: 16 de noviembre de 2026.
- El análisis fue por lectura de código. Nada de esto se compiló ni se probó en un teléfono. Donde dice
  "confirmado" es porque el comportamiento se deduce sin duda del código; donde dice "medir" es porque la ganancia
  es una hipótesis razonable que hay que demostrar con números antes de darla por buena.

---

## 0. Cómo usar esta guía

1. Lee las secciones 1 y 2 completas antes de tocar nada.
2. Haz una mejora a la vez, en el orden de la sección 2. Un commit por mejora.
3. Antes de editar, abre los archivos que cita la mejora y confirma que el código sigue como se describe (los
   nombres de funciones son la referencia; los números de línea cambian). Si ya no coincide, detente y adapta el
   plan a lo que hay: no apliques la receta a ciegas.
4. Cada mejora termina cuando se cumple su "Criterio de terminado", no antes.
5. Reporta con honestidad: si no pudiste compilar o correr una prueba, dilo tal cual. Nunca escribas "verificado"
   sobre algo que no ejecutaste.

---

## 1. Contexto mínimo del proyecto

### Qué es

App de música para Android (Kotlin, Compose, Hilt, Room con SQLCipher, Media3, OkHttp, motor nativo en Rust).
Se llama Surco desde la 2.0; el paquete sigue siendo `dev.angel.sonora` (no se cambia nunca).

Módulos: `app`, `core/{domain,data,database,security,ui,testing}`,
`engine/{playback,streaming,youtube,video,audio-analysis,recommender}`, `feature/*`, `baselineprofile`, `build-logic`.
Las `feature/*` solo dependen de `core:domain` y `core:ui`.

### Dónde se trabaja

- Rama de trabajo: `experimental/ui` (variante `experimental`, paquete `dev.angel.sonora.experimental`, "Surco Exp").
- La estable (`main`, `mejoras-1-8`) no se toca.
- Lee `SEGUIMIENTO-EXPERIMENTAL.md` (raíz) antes de empezar: cuenta qué se hizo en cada versión y por qué.

### Puerta de calidad (obligatoria después de cada mejora)

```
gradlew ktlintCheck detekt testDebugUnitTest lintDebug
gradlew :app:assembleExperimental
```

Para ir rápido mientras trabajas, corre solo el módulo tocado, por ejemplo:

```
gradlew :engine:playback:testDebugUnitTest --tests "*DlnaTest*"
```

En Windows usa `--max-workers=2` si Robolectric falla al cargar su biblioteca nativa (es del entorno, no del código).

Si el entorno no tiene el SDK de Android (pasa en sesiones en la nube: `dl.google.com` bloqueado), no se puede
compilar. En ese caso: revisa imports, firmas y textos a mano con mucho cuidado, dilo explícitamente en el reporte y
deja la compilación como pendiente para quien tenga Android Studio.

### Convenciones que hay que respetar

- Comentarios y documentación en español, explicando el porqué (no el qué). Mira cualquier archivo existente.
- Nombres de pruebas en inglés con comillas invertidas: ``fun `a malformed location does not crash the search`()``.
- Textos de interfaz siempre en los dos idiomas: `core/ui/src/main/res/values/strings.xml` (español) y
  `values-en/strings.xml` (inglés).
- Constantes con nombre (Detekt marca MagicNumber). Máximo 15 funciones por clase, ReturnCount 3, ThrowsCount 2.
- Las excepciones genéricas solo se atrapan con `@Suppress("TooGenericExceptionCaught")` y un comentario que diga
  por qué (así lo hace el resto del código). Prefiere convertir el error en `IOException` en el borde.
- Imports ordenados (ktlint). `gradlew ktlintFormat` arregla el estilo.

### Reglas que no se rompen

1. No cambies versiones en `gradle/libs.versions.toml` ni el wrapper de Gradle.
2. No apagues la verificación de dependencias (`gradle/verification-metadata.xml`). Ninguna mejora de esta guía
   necesita una dependencia nueva; si crees que sí, detente y pregunta.
3. No agregues `@Suppress`, baselines ni `ignoreFailures` para que pase. Arregla la causa.
4. Secretos (`keystore.properties`, `secrets.properties`, `.jks`, tokens) nunca en código, commits ni chat.
5. No toques `applicationId`, el cifrado (Tink, SQLCipher, Keystore) ni `core/security`.
6. No ejecutes `connectedAndroidTest` ni `adb uninstall` en un teléfono con datos reales sin permiso del dueño.

### Lecciones ya aprendidas (no las repitas)

- No lances los planes de streaming en paralelo. Se probó en la 1.9.0 y se revirtió en la 1.9.3: ganaban los
  planes B o C, cuyas direcciones YouTube rechaza con 403. `StreamChain` prueba un plan a la vez a propósito.
- No pongas un User-Agent fijo en la fábrica de `DefaultHttpDataSource`: Media3 lo aplica después de las cabeceras
  de cada petición y pisa el que exige cada URL de YouTube (causó los 403 de la 1.9.0).
- El audio que entrega NewPipe se pide con POST y cuerpo `x\0`; el de los planes B y C, con GET.

### Al terminar cada mejora

- Sube la versión en `app/build.gradle.kts` (2.0.25, versionCode 225, y así sucesivamente; una versión puede
  agrupar varias mejoras pequeñas).
- Agrega una fila en la tabla de `SEGUIMIENTO-EXPERIMENTAL.md`: versión, qué cambió, archivos principales.
- Para S2, S3 y S4 escribe un ADR nuevo en `docs/adr/` (el siguiente número libre es 0033) con contexto,
  decisión y consecuencias, igual que los existentes.
- Mensaje de commit como los del historial: `2.0.25 (experimental): <qué cambió para el usuario>`.

---

## 2. Orden recomendado

Seguridad:

- S1. La app se cierra con respuestas mal formadas de un aparato DLNA. Prioridad alta, cambio pequeño.
- S2. El servidor de transmisión escucha en todas las redes y no tiene topes. Prioridad alta, cambio pequeño.
- S3. La app confía en las direcciones que anuncia cada aparato. Prioridad media, cambio mediano.
- S4. El historial queda legible para otras apps en la carpeta `Surco/`. Prioridad media, requiere decisión del dueño.
- S5. El análisis automático (CI) no corre en las ramas activas. Prioridad media, cambio pequeño.
- S6. Cualquier app instalada puede controlar la reproducción. Prioridad baja, riesgo alto de romper algo.
- S7. El script de publicación usa el token general de GitHub. Prioridad baja, cambio pequeño.
- S8. Archivos `.pyc` subidos al repositorio. Prioridad baja, trivial.
- S9. Los reportes de cierre pueden llevar URLs con firmas. Prioridad baja, cambio pequeño.

Rendimiento:

- R1. El recomendador relee toda la biblioteca y todos los análisis en cada llamada. La de mayor impacto.
- R2. El guardado automático reescribe todo cada 15 minutos aunque nada cambie. Cambio pequeño.
- R3. La preparación de YouTube corre en cada arranque del proceso, incluso en segundo plano. Cambio pequeño.
- R4. Consultas del historial sin índice adecuado. Cambio mediano (migración de base de datos).
- R5. La cola se reconstruye entera cuando no hace falta. Cambio pequeño.
- R6. El audio de música no se pide por trozos. Experimento: solo se integra si los números lo justifican.

Orden sugerido: S1, S2, S8, S9, R2, R3, R5, S3, R1, R4, S5, S7, S4 (tras la decisión), S6, R6.

---

## 3. Seguridad

Todo lo de DLNA está en `engine/playback/src/main/kotlin/dev/angel/sonora/engine/playback/cast/`
(`LanHttp.kt`, `Dlna.kt`, `CastServer.kt`, `DlnaCastController.kt`, `CastPlayer.kt`) y sus pruebas en
`engine/playback/src/test/.../cast/DlnaTest.kt`. Regla general para todo este paquete: lo que llega de la red local
es entrada no confiable; cualquier dato inválido debe terminar en `IOException`, que es lo que el resto del paquete
ya sabe manejar.

### S1. Respuestas mal formadas de un aparato cierran la app (confirmado)

**Problema.** Tres caminos lanzan una excepción que nadie atrapa:

1. `LanHttp.request` hace `URI(url)`. Con una dirección inválida (por ejemplo `http://192.168.1.9:80/desc xml`,
   con un espacio) lanza `URISyntaxException`, que no es `IOException` ni `IllegalArgumentException`.
   `DlnaCastController.describeAll` solo atrapa esas dos. La excepción sale de `scope.launch` (sin manejador) y
   la app se cae al abrir la hoja de transmitir. Lo mismo con `URI(base)` y `URI(location).host` en
   `DlnaRenderer.describe` / `service`.
2. `LanHttp.readExactly` recibe el `Content-Length` del aparato. Con un valor negativo, `require(length <= MAX_BODY)`
   pasa y `ByteArray(length)` lanza `NegativeArraySizeException`.
3. Los `require(...)` de `LanHttp` lanzan `IllegalArgumentException`. `describeAll` la atrapa, pero
   `DlnaCastController.connect` y los bucles de `CastPlayer` solo atrapan `IOException`: una respuesta SOAP de más
   de 1 MB a mitad de una transmisión cierra la app.

**Implementación.**

1. En `LanHttp`, crea una función privada que convierta el texto en `URI` y traduzca `URISyntaxException` a
   `IOException("Dirección inválida")`. Úsala en `request`. Exponla como `internal` para que `Dlna.kt` la use en
   vez de `URI(...)` directo.
2. En `LanHttp`, reemplaza cada `require(cond) { msg }` por `if (!cond) throw IOException(msg)`.
3. En `readExactly`, valida `length in 0..MAX_BODY`; fuera de rango, `IOException`.
4. En `DlnaRenderer.service`, `URI(base).resolve(control.trim())` puede lanzar `IllegalArgumentException`:
   envuélvelo y conviértelo a `IOException` también.
5. En `readHeaders`, pon un tope de cabeceras (constante `MAX_HEADERS = 64`); al pasarlo, `IOException`.
6. `readChunked` hoy no tiene tope total: acumula el tamaño y lanza `IOException` al pasar `MAX_BODY`.

No agregues un `catch (Exception)` general en `describeAll` para tapar el problema: convierte en el borde.

**Pruebas nuevas** (en `DlnaTest.kt`, con el mismo estilo que las existentes; hay un `FakeRenderer` que puedes
tomar de modelo para levantar un `ServerSocket` local que responda lo que quieras):

- Una dirección con espacio y una con corchete suelto (`http://[bad/desc.xml`) lanzan `IOException`, no otra cosa.
- Un servidor que responde `Content-Length: -1` produce `IOException`.
- Un servidor que responde `Content-Length: 99999999` produce `IOException`.
- Un servidor que manda 200 cabeceras produce `IOException`.
- Una respuesta `chunked` de más de 1 MB produce `IOException`.

**Criterio de terminado.** Las cinco pruebas pasan, las tres existentes siguen pasando, y en el paquete `cast` no
queda ningún `URI(` directo ni ningún `require(` sobre datos de la red.

### S2. El servidor de transmisión escucha en todas las redes y no tiene topes

**Problema.** `CastServer.start()` hace `ServerSocket(0)`: escucha en todas las interfaces (Wi-Fi, datos móviles,
VPN). Además usa `Executors.newCachedThreadPool()` sin límite: cualquier aparato de la red puede abrir cientos de
conexiones, y cada una ocupa un hilo hasta 15 segundos antes de que se revise la ruta secreta.

**Implementación.**

1. Cambia la firma a `start(bind: InetAddress)` y abre con `ServerSocket(0, BACKLOG, bind)`.
2. En `DlnaCastController.connect` ya existe `host`: es la dirección local del teléfono con la que se alcanzó al
   aparato (viene de `LanHttp.Response.localAddress`). Pásala: `InetAddress.getByName(host)`. Es una IP literal,
   así que no hace consulta DNS. Si no es `Inet4Address`, trata el caso como `CastError.DEVICE_FAILED` (DLNA es
   IPv4 en la práctica y la URL que se publica no pone corchetes para IPv6).
3. Separa el bucle de `accept` de los trabajadores: un hilo dedicado para aceptar, y para atender un
   `ThreadPoolExecutor` con máximo fijo (constante `MAX_CLIENTS = 8`), cola `SynchronousQueue` y, al rechazar,
   cerrar el socket del cliente. Un aparato real usa 1 o 2 conexiones a la vez.
4. Compara la ruta secreta con `MessageDigest.isEqual` (tiempo constante), como ya hace `UpdateIntentToken`.

**Trampas.**

- `DlnaTest` llama `server.start()` sin argumentos: actualízalo a `start(InetAddress.getLoopbackAddress())`.
- `stop()` debe cerrar el `ServerSocket` antes de apagar los ejecutores, y funcionar aunque `start` haya fallado.
- No cambies `publish(host, ...)`: el aparato necesita la misma IP a la que se ató el servidor.

**Pruebas nuevas.**

- Tras `start(loopback)`, el socket queda atado a loopback (expón una propiedad `internal` con la dirección local).
- Con `MAX_CLIENTS` conexiones abiertas y ociosas, una conexión más se cierra de inmediato, y al liberarse una
  el servidor vuelve a atender.
- La prueba existente de rangos sigue pasando.

**Verificación manual** (teléfono real en Wi-Fi, con la Xbox o TV del dueño): transmitir una canción local, una
descargada y una en línea; adelantar; cambiar de canción; apagar la pantalla 5 minutos. Todo debe seguir igual que
antes.

**Criterio de terminado.** Pruebas en verde y la verificación manual sin regresiones.

### S3. La app confía en las direcciones que anuncia cada aparato

**Problema.** `Ssdp.discover` acepta cualquier `LOCATION` que empiece con `http://`. La app se conecta a esa
dirección, y luego a la `controlURL` que diga el XML, sin comprobar que sean de la red local ni del aparato que
respondió. Un aparato malicioso en el Wi-Fi puede hacer que el teléfono se conecte a cualquier host y puerto, y que
le mande por SOAP la URL secreta de la canción. Además, `DlnaRenderer.tag` y `blocks` usan expresiones regulares
perezosas (`(.*?)` con DOT_MATCHES_ALL) sobre hasta 1 MB de texto no confiable: una respuesta diseñada para eso deja
la búsqueda colgada (tiempo cuadrático), y como `search()` no arranca otra mientras la anterior siga activa, la
hoja se queda buscando para siempre.

**Implementación.**

1. Dirección de origen. Cambia `Ssdp.discover` para que devuelva cada `LOCATION` junto con la dirección del
   paquete que la trajo (`packet.address`). Acepta una `LOCATION` solo si:
   - su host es una IP literal (no un nombre),
   - esa IP es privada o de enlace local (`isSiteLocalAddress` o `isLinkLocalAddress`; nunca loopback, comodín ni
     multidifusión),
   - y coincide con la dirección del paquete.
   Pon la comprobación en una función pura (`internal fun trustedLocation(location: String, sender: InetAddress?): Boolean`)
   para probarla sin red.
2. Dirección recordada. `LAST_LOCATION` (preferencias) no tiene paquete de origen: valida solo "IP literal privada".
3. Servicios. En `DlnaRenderer.service`, tras resolver la `controlURL` contra la base, exige que el host resultante
   sea el mismo que el de `LOCATION` (el puerto puede cambiar). Si `URLBase` apunta a otro host, ignóralo y usa
   `LOCATION` como base. Un servicio que no cumple se trata como inexistente.
4. Topes. Como mucho `MAX_DEVICES = 32` direcciones por búsqueda. Para la descripción del aparato usa un tope de
   cuerpo menor (constante `MAX_DESCRIPTION = 256 * 1024`): agrega un parámetro `maxBody` a `LanHttp.request`.
5. Lectura de XML en tiempo lineal. Reescribe `tag` y `blocks` sin expresiones regulares perezosas. Algoritmo:
   - busca primero la etiqueta de cierre (`</nombre>` o `</prefijo:nombre>`) con `indexOf` desde la posición actual;
     si no hay cierre, termina;
   - busca hacia atrás (`lastIndexOf`, sin pasar de la posición actual) la apertura correspondiente
     (`<nombre` o `<prefijo:nombre` seguida de `>` o espacio);
   - el contenido es lo que queda entre el `>` de la apertura y el cierre;
   - para `blocks`, repite desde el final del cierre.
   Debe aceptar exactamente lo mismo que hoy: prefijo de espacio de nombres opcional y atributos en la apertura.

**Trampas.**

- No cambies a un analizador XML estricto: las descripciones de aparatos reales vienen mal formadas a menudo y el
  enfoque tolerante actual funciona con la Xbox del dueño.
- La regla "LOCATION igual al remitente" puede ocultar algún aparato raro con varias interfaces. Si en la
  verificación manual desaparece un aparato que antes salía, relaja esa única condición a "IP privada en la misma
  subred /24 que el remitente", documenta el caso en el ADR y agrega la prueba. No quites la condición de IP privada.
- `describe` devuelve `Pair<DlnaRenderer, String>?`: conserva esa forma, la usa `connect`.

**Pruebas nuevas.**

- `trustedLocation`: acepta `http://192.168.1.20:2869/x` con remitente `192.168.1.20`; rechaza remitente distinto,
  host con nombre (`http://xbox.local/x`), IP pública (`http://8.8.8.8/x`), loopback y esquemas que no sean http.
- Una descripción cuya `controlURL` es absoluta hacia otro host hace que `describe` devuelva `null`.
- `tag` y `blocks` devuelven lo mismo que antes con el XML de `FakeRenderer` (la prueba existente ya lo cubre) y
  con etiquetas con prefijo y con atributos.
- Entrada adversaria: 256 KB de `<service ` repetido sin cierre termina en menos de 1 segundo
  (`assertTimeout` o medir con `System.nanoTime()` y un margen amplio).

**Verificación manual.** La misma de S2, más: "Buscar" encuentra la Xbox/TV; conectar a la última usada funciona
sin búsqueda (camino de `LAST_LOCATION`).

**Criterio de terminado.** Pruebas en verde, verificación manual sin perder aparatos, ADR 0033 escrito.

### S4. El historial queda legible para otras apps (requiere decisión del dueño)

**Problema.** `core/data/.../backup/SonoraDataFolder.kt` escribe `Surco/datos/surco-datos.json` en el
almacenamiento compartido, sin cifrar: Me gusta, listas, gustos y las últimas 5 000 escuchas con fecha y hora.
Cualquier app con permiso de archivos puede leerlo. La restauración valida bien lo que lee, así que el riesgo es de
privacidad, no de ejecución. Es una decisión de diseño documentada (ADR 0029: "que sirvan sin la app"); lo que
falta es que el usuario lo sepa y pueda elegir.

**Antes de implementar, pregunta al dueño cuál quiere:**

- Opción A (recomendada, pequeña): aviso claro + interruptor para dejar fuera el historial.
- Opción B (grande): cifrar el archivo con una contraseña que elige el usuario. No la implementes sin su visto
  bueno: cambia el flujo de reinstalación (hay que pedir la contraseña) y, si la olvida, los datos se pierden.

**Implementación de la opción A.**

1. Ajuste nuevo `historyInDataFolder: Boolean = true` (el valor por defecto conserva el comportamiento actual).
   Toca: `AppSettings` (dominio), `StoredSettings` y `toDomain()` (`core/data/.../settings/`),
   `SettingsRepository` con su implementación y `FakeSettingsRepository` (`core/testing`).
2. En `SonoraDataFolder.snapshot()`, con el ajuste apagado, escribe `tracks` e `history` vacíos.
3. Al apagar el ajuste: guarda de inmediato y borra las copias de `datos/anteriores/` (todavía contienen el
   historial). Si no, apagar el interruptor no quita nada de lo ya escrito.
4. Interruptor en Ajustes → Tus datos → Carpeta (`feature/settings/.../DataFolderViewModel.kt`,
   `DataFolderSection`), junto al de descargas, con un texto de apoyo que diga sin rodeos que otras apps con acceso a
   archivos pueden leer esa carpeta.
5. El mismo aviso en el cuadro del primer arranque donde se pide el permiso de archivos
   (`app/.../ui/RestoreOffer.kt`).
6. Textos en español e inglés.

**Trampas.**

- `restoreHistory` ya no hace nada si el archivo viene sin historial: no hay que tocar la restauración.
- No cambies el formato (v2) ni el nombre del archivo: instalaciones anteriores deben poder leerlo.

**Pruebas nuevas** (en `SonoraDataFolderTest.kt`): con el ajuste apagado el archivo no contiene escuchas; al
apagarlo se vacía `anteriores/`; con el ajuste encendido todo sigue como hoy.

**Criterio de terminado.** Pruebas en verde, los dos avisos visibles en ambos idiomas, ADR actualizado.

### S5. El análisis automático no corre en las ramas activas

**Problema.** `.github/workflows/ci.yml` solo se dispara con `push` a `main` y en pull requests. `main` está en la
1.7.1 y todo el trabajo va a `experimental/ui`: gitleaks, osv-scanner, lint y las pruebas no están revisando el
código real. Además, las acciones van fijadas por etiqueta (`actions/checkout@v7`), que el autor puede mover.

**Implementación.**

1. En `on.push.branches` agrega `experimental/ui` y `surco-2.0`.
2. Fija cada acción por commit, dejando la etiqueta como comentario: `uses: actions/checkout@<sha> # v7`.
   Obtén cada SHA de verdad, no lo inventes:
   `git ls-remote https://github.com/<dueño>/<repo> "refs/tags/<etiqueta>*"`; si la etiqueta es anotada, usa la
   línea que termina en `^{}`.
3. Opcional: `.github/dependabot.yml` con `package-ecosystem: github-actions` (semanal) para que las fijaciones no
   se queden viejas.

**Trampas.** El trabajo `build` compila `assembleRelease` sin `keystore.properties`; ya funcionaba así en `main`,
no agregues secretos al flujo. No cambies los permisos (`contents: read`).

**Verificación.** Tras subir, el flujo aparece corriendo para `experimental/ui` en la pestaña Actions. Si falla
alguna revisión (es probable: nunca corrió sobre este código), arregla la causa en commits aparte; no la desactives.

**Criterio de terminado.** Una corrida completa en verde sobre `experimental/ui`.

### S6. Cualquier app instalada puede controlar la reproducción (baja prioridad, riesgo alto)

**Problema.** `PlaybackService.LibraryCallback.onConnect` (en `engine/playback`) acepta a cualquier app con los
permisos por defecto de Media3: puede pausar, saltar o cambiar la cola por id. No puede meter direcciones de audio
(`fromOutside` las quita) ni explorar la biblioteca (`canBrowse`). El reproductor de videos ya lo limita con
`engine/video/.../VideoControllers.kt`.

**Implementación.** Aplica al servicio de música la misma regla que `VideoControllers.allows`: se acepta la propia
app, los controladores de confianza (`controller.isTrusted`), las apps de sistema, el controlador de la plataforma
(`android.media.session.MediaController`) y los paquetes de `TRUSTED_BROWSERS` (Android Auto y el asistente). El
resto se rechaza con `MediaSession.ConnectionResult.reject()`. `engine:video` y `engine:playback` no dependen uno
del otro: copia la lógica (es corta) con su prueba, o muévela a un módulo que ambos ya usen; no crees una
dependencia nueva entre ellos.

**Por qué va al final.** Si la regla queda demasiado estricta se rompen cosas que el usuario nota de inmediato.
No la des por buena sin esta verificación manual completa en un teléfono real:

- controles de la notificación y de la pantalla de bloqueo,
- botones de audífonos con cable y Bluetooth (reproducir, pausar, siguiente),
- el widget de la app y los dos mosaicos de ajustes rápidos,
- Android Auto (o el simulador DHU): explorar, reproducir, buscar por voz,
- el asistente: "pon <artista> en Surco",
- un reloj o pulsera si el dueño usa uno.

Si cualquiera falla y no encuentras cómo permitirlo sin abrir la puerta a todos, revierte y deja la mejora
documentada como descartada.

**Criterio de terminado.** Prueba unitaria de la regla (como `VideoControllersTest`) y toda la lista manual bien.

### S7. El script de publicación usa el token general de GitHub

**Problema.** `tools/publicar.sh` toma el token con `git credential fill`: es el mismo de `git push`, con permiso
sobre todos los repositorios del dueño, y solo necesita subir un archivo a `sonora-releases`.

**Implementación.** Si existe la variable `SURCO_PUBLISH_TOKEN`, úsala; si no, sigue con `git credential fill` y
muestra un aviso de una línea recomendando crear un token de acceso detallado ("fine-grained") limitado al
repositorio `angelarzu2003/sonora-releases` con permiso de Contenido: lectura y escritura. Nunca imprimas el
token. Documenta la variable en la cabecera del script y en el README.

**Verificación.** `bash -n tools/publicar.sh` sin errores; con la variable definida el script no llama a
`git credential`. No publiques una versión real para probarlo.

### S8. Archivos `.pyc` en el repositorio

`tools/__pycache__/*.pyc` está subido. Quítalo del índice (`git rm -r --cached tools/__pycache__`) y agrega
`__pycache__/` y `*.pyc` a `.gitignore`. Verificación: `git ls-files | grep -i pyc` no devuelve nada.

### S9. Los reportes de cierre pueden llevar URLs con firmas

**Problema.** `app/.../crash/CrashReports.kt` guarda la traza completa del error. El mensaje de una excepción
de red puede incluir la URL de audio con sus parámetros de firma, o rutas de archivos con nombres de carpetas del
usuario. El archivo se adjunta después al correo de "Reportar un problema".

**Implementación.** En `CrashReports.format`, antes de recortar a `MAX_STACK_CHARS`, pasa la traza por una función
pura `redact(text)` que:

- deja de cada URL solo el esquema y el host (`https://rr1.googlevideo.com/…`),
- reemplaza las direcciones `content://…` completas por `content://<oculto>`,
- reemplaza las rutas bajo `/storage/` y `/sdcard/` por `<ruta>`.

No toques las líneas `at paquete.Clase.metodo(Archivo.kt:123)`: son lo que sirve para encontrar el fallo.

**Pruebas nuevas** (en `CrashReportsTest.kt`): una excepción cuyo mensaje trae una URL con `sig=` y `pot=` produce
un reporte que contiene el host y no contiene `sig=`; las líneas `at …` salen intactas.

---

## 4. Rendimiento

Regla para todo este capítulo: mide antes y después con el mismo método, y anota los dos números en
`SEGUIMIENTO-EXPERIMENTAL.md`. Una optimización sin número no se da por hecha. Las pruebas unitarias de este
capítulo cuentan llamadas (deterministas); los tiempos reales se miden aparte en un teléfono con la biblioteca del
dueño.

### R1. El recomendador relee todo en cada llamada (confirmado; la de mayor impacto)

**Problema.** `TasteModelLoader.load` (en `engine/recommender/.../TasteModel.kt`) se ejecuta en cada `refresh()`,
`radio()` y `mood()` de `DefaultRecommender` (vía `withModel`). Cada vez lee de la base cifrada:

- toda la biblioteca: `libraryRepository.observeTracks(TrackFilter.All).first()`,
- todos los análisis de audio con su vector: `featureStore.all()`,
- el historial de la ventana, los Me gusta, las listas, las descargas y lo ya recomendado.

El índice de vectores ya se comparte (`SharedVectorSpace`), pero los datos se vuelven a leer. Los mixes infinitos
(`app/.../ui/InfiniteMix.kt`) llaman `radio()` cada vez que quedan pocas canciones en la cola.

**Qué guardar en memoria y qué no.**

- Sí: la biblioteca y los análisis. Son lo pesado y cambian poco.
- No: historial, pesos, vector de sesión, lo ya recomendado. Son baratos y deben estar al día (el vector de
  sesión depende de lo que acabas de escuchar). Si los guardas, las recomendaciones dejan de seguir la sesión.

**Implementación.**

1. Biblioteca, invalidada por Room. Inyecta `@RecommenderScope scope: CoroutineScope` en `TasteModelLoader` y crea
   un flujo compartido:

   ```kotlin
   private val library = libraryRepository.observeTracks(TrackFilter.All)
       .shareIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = KEEP_MS, replayExpirationMillis = 0), replay = 1)
   ```

   y en `load` usa `library.first()`. Room vuelve a emitir cuando cambian las tablas de la consulta (canciones,
   Me gusta, descargas), así que el valor siempre es correcto; solo se deja de leer en cada llamada.
   `KEEP_MS` de 60 segundos: tras ese tiempo sin uso se suelta la memoria.

2. Análisis, invalidados por una marca barata. No uses un flujo de Room aquí: mientras se analiza la biblioteca
   hay una escritura por canción y cada una volvería a emitir la tabla entera.
   - En `RecommenderDao`: `SELECT COUNT(*) AS count, COALESCE(MAX(analyzedAt), 0) AS latest FROM track_features`.
   - En `TrackFeaturesStore` (dominio): `suspend fun revision(): FeaturesRevision` (data class con esos dos campos).
     Impleméntalo en `core/data` y en el doble de `core/testing/.../RecommenderFakes.kt`.
   - En `TasteModelLoader`: guarda `Pair<FeaturesRevision, List<TrackFeatures>>` protegido con un `Mutex`; en
     `load`, pide `revision()` y solo llama `featureStore.all()` si cambió.

3. `genreFill.fill(...)` se sigue aplicando en cada `load` sobre la lista guardada: su resultado depende de los
   géneros aprendidos, que cambian en cada actualización de Inicio.

**Trampas (léelas dos veces).**

- `replayExpirationMillis = 0` es obligatorio. Con el valor por defecto, cuando el flujo se detiene conserva el
  último valor para siempre, y la siguiente llamada recibiría una biblioteca vieja.
- En las pruebas (`runTest`), un `shareIn` en un ámbito que nunca termina deja la prueba colgada: usa el ámbito
  que la prueba ya inyecta al recomendador o `backgroundScope`. Mira cómo lo resuelve `DefaultRecommenderTest`.
- `TasteModel` es `AutoCloseable` y cierra su préstamo del índice de vectores: no guardes el `TasteModel` entero
  entre llamadas, solo los datos de entrada.
- La marca de análisis puede no notar un borrado y un alta simultáneos con fecha más vieja. Es inofensivo: los
  análisis se filtran por las canciones que existen, y cualquier análisis nuevo lleva fecha actual y cambia la marca.
- Memoria: 10 000 canciones analizadas son unos 5 a 7 MB retenidos mientras se usa. Aceptable; no agregues más
  capas de caché.

**Pruebas nuevas** (en `DefaultRecommenderTest.kt` o una prueba propia del cargador, con contadores en los dobles):

- Dos `radio()` seguidas leen los análisis una sola vez y la biblioteca una sola vez.
- Tras guardar un análisis nuevo (`featureStore.put`), la siguiente carga vuelve a leerlos.
- Tras marcar un Me gusta, la siguiente carga ve la canción como gustada.
- Pasado `KEEP_MS` sin uso (tiempo virtual), la siguiente carga vuelve a leer la biblioteca y obtiene el valor actual.
- Todas las pruebas existentes del recomendador siguen en verde, sin cambiar sus resultados esperados.

**Medición.** En un teléfono real con la biblioteca del dueño, mide el tiempo de `radio()` (inicio a fin) antes y
después, tres veces cada uno, con un registro temporal que no se sube. Criterio: la segunda llamada y las siguientes
deben tardar claramente menos que la primera; si la diferencia es menor al 30 %, anótalo y revisa qué otra lectura
domina antes de dar la mejora por buena.

**Criterio de terminado.** Pruebas nuevas y existentes en verde, y los números anotados en el seguimiento.

### R2. El guardado automático reescribe todo cada 15 minutos (confirmado)

**Problema.** `SonoraDataFolder.startAutoSave` tiene un bucle `while (true) { delay(PERIODIC_MS); saveQuietly() }`.
Cada 15 minutos, mientras el proceso viva (por ejemplo, horas de música con la pantalla apagada), lee las 5 000
escuchas, arma el JSON y lo escribe con `fsync`, aunque no haya cambiado nada.

**Implementación.**

1. Lleva dos datos en la clase: `playsAtLastSave: Int` (de `signals.playEventCount()`) y `dirty: Boolean`.
2. El colector de cambios (Me gusta, listas, ajustes, gustos) pone `dirty = true` antes del `debounce`.
3. Una función `needsSave()`: verdadero si `dirty` o si `signals.playEventCount() != playsAtLastSave`.
4. `saveQuietly()` sale sin hacer nada si `needsSave()` es falso. Aplica a los tres caminos: el periódico, el de
   cambios y `saveSoon()` (el de `MainActivity.onStop`).
5. En `save()`: lee el conteo y pon `dirty = false` antes de armar la foto; guarda el conteo en `playsAtLastSave`
   solo después de escribir bien. Así un cambio que llegue a mitad del guardado no se pierde: vuelve a marcar
   `dirty` y entra en el siguiente.
6. "Guardar ahora" (el botón de Ajustes) debe guardar siempre. Hoy `DataFolderViewModel.saveNow` ya llama a
   `save()` directo: déjalo así y no metas la comprobación dentro de `save()`.

**Trampas.** Borrar el historial baja el conteo: como la comparación es "distinto" y no "mayor", se guarda igual.
Marca los dos campos como `@Volatile` o protégelos con el `Mutex` que ya existe (`writing`).

**Pruebas nuevas** (en `SonoraDataFolderTest.kt`):

- Sin cambios, un segundo guardado no reescribe el archivo (compara `savedAt` dentro del JSON).
- Con una escucha nueva, sí lo reescribe.
- Un Me gusta nuevo dispara el guardado aunque no haya escuchas nuevas.
- "Guardar ahora" escribe siempre.

**Criterio de terminado.** Pruebas en verde.

### R3. La preparación de YouTube corre en cada arranque del proceso

**Problema.** `SonoraApp.onCreate` llama `streamWarmup.start()`. Android también crea el proceso para la revisión
diaria de actualización, el widget o el aviso de "recién actualizada": en esos casos la app descarga y analiza el
reproductor de YouTube (red y CPU) sin que nadie la haya abierto, incluso con datos móviles.

**Implementación.**

1. Quita `streamWarmup` de `SonoraApp` (el campo inyectado y la llamada).
2. Inyéctalo en `MainViewModel` y llama `streamWarmup.start()` dentro de `onForeground()`. `start()` ya es
   idempotente (una sola vez por proceso), así que llamarlo en cada vuelta al frente no repite el trabajo.

**Trampas.** No lo llames desde `PlaybackService.onCreate`: el controlador de la app conecta con el servicio al
crearse, también cuando el proceso arranca por el widget, y estarías donde empezaste. Quien empiece a escuchar
desde la notificación o el coche sin abrir la app tendrá la primera canción en frío, como antes de que existiera
la preparación; es el costo aceptado.

**Verificación.** `StreamWarmupTest` sigue en verde. Manual: cerrar la app del todo, abrirla con red, esperar
unos segundos y tocar una canción en línea: debe arrancar igual de rápido que en la 2.0.24 (cronométralo en las
dos versiones).

### R4. Consultas del historial sin índice adecuado (medir)

**Problema.** En `core/database/.../dao/TrackDao.kt`:

- "Escuchado recientemente" agrupa toda la tabla `play_events` por canción para sacar la fecha más reciente.
- "Más escuchadas" cuenta por canción filtrando por `fraction`.

Las dos se recalculan tras cada escucha mientras Inicio las observa. `play_events` tiene índices separados en
`trackId` y `startedAt`; ninguno cubre la consulta.

**Implementación.**

1. En `PlayEventEntity` (`core/database/.../entity/Entities.kt`) agrega `Index(value = ["trackId", "startedAt"])`.
   Puede reemplazar a `Index("trackId")` (el compuesto empieza por esa columna y sirve igual para la clave
   foránea). Si al compilar Room avisa que `trackId` "references a foreign key but it is not part of an index",
   conserva los dos.
2. Sube `SonoraDatabase.VERSION` a 14 y agrega `AutoMigration(from = 13, to = 14)`. Room genera
   `core/database/schemas/.../14.json` al compilar: súbelo al repositorio.
3. Lee `ForeignSchemaMigration.kt` antes de subir la versión: maneja bases de otra rama y puede depender del
   número de versión.

**Trampas.**

- No crees índices a mano con SQL fuera de las entidades (por ejemplo, uno sobre `title COLLATE NOCASE` para
  ordenar la biblioteca). Room compara los índices de la base con los declarados y, si sobra uno, la app no abre
  ("Migration didn't properly handle"). Si algún día hace falta ordenar por título con índice, el camino es una
  columna normalizada con índice declarado; no lo hagas sin medir primero que la lista es lenta.
- Una migración que falla deja al usuario sin biblioteca. No la subas sin la prueba de migración.

**Pruebas nuevas.**

- En `core/database/src/test/.../MigrationTest.kt`: de la versión 13 a la más nueva conserva todas las filas
  (sigue el patrón de `v10 to latest keeps the library untouched`).
- En `core/data/src/test/.../DatabaseTest.kt`: `EXPLAIN QUERY PLAN` de la consulta de "escuchado recientemente"
  menciona el índice nuevo.

**Medición.** Con el historial real del dueño (o 20 000 escuchas generadas en una prueba), tiempo de las dos
consultas antes y después. Si no mejora de forma medible, quita el índice (cuesta en cada escritura) y anótalo.

### R5. La cola se reconstruye entera cuando no hace falta

**Problema.** `MediaControllerPlaybackController` (en `engine/playback`) hace
`publish(player, rebuildQueue = events.contains(Player.EVENT_TIMELINE_CHANGED))`. Ese evento también salta cuando
el reproductor solo actualiza datos de la fuente (por ejemplo, al conocer la duración), no solo cuando cambia la
lista. Cada vez se recorre toda la cola creando objetos nuevos; con la biblioteca entera en aleatorio son miles.

**Implementación.** Implementa `onTimelineChanged(timeline, reason)` en el `Player.Listener` y guarda una bandera
solo cuando `reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED`. En `onEvents`, reconstruye la cola solo si
la bandera está puesta, y bájala. `onEvents` llega después de los avisos individuales del mismo lote, así que el
orden está garantizado. La duración de cada `QueueItem` sale de los metadatos que pone la propia app, no de la
fuente, así que no se pierde nada.

**Trampas.** La primera publicación al conectar (`onConnected`) debe seguir reconstruyendo la cola. Reordenar,
agregar y quitar llegan como `PLAYLIST_CHANGED`: compruébalo en la prueba.

**Verificación.** Pruebas del módulo en verde. Manual: la cola ("A continuación") refleja al instante agregar,
quitar, mover y activar aleatorio; con un mix infinito aparecen las canciones nuevas al final.

### R6. Audio de música por trozos (experimento; no integrar sin números)

**Hipótesis.** YouTube frena las descargas abiertas ("desde aquí hasta el final") a poco más que la velocidad de
reproducción. Los videos ya piden por trozos de 4 MB (`engine/video/.../ChunkedDataSource.kt`); la música no
(`engine/playback/.../streaming/StreamingMediaSource.kt`). Pedir la música por trozos podría acelerar el salto a una
parte no descargada y el llenado de la caché. No está medido.

**Protocolo.**

1. En un teléfono real, con una canción de YouTube de 4 minutos o más que no esté en caché, mide tres veces:
   - tiempo desde tocar un punto al 70 % de la barra hasta que vuelve a sonar,
   - segundos de audio en el búfer 10 segundos después de empezar.
2. Prueba el cambio en una rama aparte: envuelve la fábrica HTTP (`http`) con el lector por trozos, por debajo
   de `CacheDataSource`, para que las claves y los tramos de la caché no cambien. Como `engine:playback` no
   depende de `engine:video`, copia la clase para el experimento; si se integra, muévela a un módulo común.
3. Repite las mediciones.

**Criterio de decisión.** Integra solo si el salto mejora al menos un 30 % sin empeorar el arranque (que hoy ronda
1 segundo gracias a la precarga de 256 KB). Comprueba además que sigue funcionando con las URLs de NewPipe (POST),
la transmisión DLNA (`castDataSource`) y la precarga (`preloadStart`). Si no llega al 30 %, descártalo y deja los
números en el seguimiento para que nadie repita el experimento.

---

## 5. Lista de comprobación final

Antes de decir que terminaste:

- [ ] Cada mejora hecha tiene su commit, sus pruebas nuevas y su criterio de terminado cumplido.
- [ ] `gradlew ktlintCheck detekt testDebugUnitTest lintDebug` en verde, o declarado sin rodeos que no se pudo correr.
- [ ] `gradlew :app:assembleExperimental` compila.
- [ ] Ninguna dependencia nueva, ningún `@Suppress` nuevo sin comentario, ningún secreto en el diff.
- [ ] Textos nuevos en español e inglés.
- [ ] `SEGUIMIENTO-EXPERIMENTAL.md` actualizado con versión, cambio, archivos y, en rendimiento, los números.
- [ ] ADR 0033 escrito si se hicieron S2, S3 o S4.
- [ ] Reporte final al dueño, en español y en lenguaje llano: qué se hizo, qué se verificó y cómo, qué quedó sin
      verificar, y qué decisiones siguen pendientes (S4, y S6 si no pasó la lista manual).
