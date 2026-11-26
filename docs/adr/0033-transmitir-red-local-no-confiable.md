# ADR 0033: transmitir (DLNA) trata la red local como no confiable

Estado: aceptada (versión 2.0.25, experimental).

## Contexto

Transmitir a la Xbox o a una TV (2.0.11–2.0.12) habla con aparatos de la red local por HTTP sin cifrar y les sirve
la canción desde un servidor dentro del teléfono. Una revisión de seguridad
(`MEJORAS-SEGURIDAD-Y-RENDIMIENTO.md`, S1–S3) encontró que todo lo que llega de la red se tomaba como confiable:

- **S1:** una dirección mal escrita, un `Content-Length` negativo o enorme, o una respuesta SOAP de más de 1 MB
  lanzaban excepciones que nadie atrapaba (`URISyntaxException`, `NegativeArraySizeException`,
  `IllegalArgumentException`), y la app se cerraba al abrir "Transmitir" o a mitad de una canción.
- **S2:** el servidor de la canción escuchaba en todas las redes (Wi-Fi, datos móviles, VPN) y abría un hilo por
  conexión sin límite.
- **S3:** la app se conectaba a cualquier `LOCATION` que anunciara un aparato, y luego a la `controlURL` que dijera su
  XML, sin comprobar que fueran de la red local ni del aparato que respondió: uno malicioso podía mandar al teléfono a
  cualquier host y puerto y recibir la URL secreta de la canción. Además, la lectura del XML usaba expresiones
  regulares perezosas sobre hasta 1 MB, y una respuesta hecha para eso dejaba la búsqueda colgada para siempre.

## Decisión

- **Todo dato inválido de la red es `IOException`** (`LanHttp.parseUri`, tamaños fuera de 0..tope, más de 64
  cabeceras, tope total también en respuestas por trozos). No se agregó un `catch (Exception)` general: se convierte
  en el borde, que es lo que el paquete `cast` ya sabe manejar.
- **El servidor de la canción** (`CastServer.start(bind)`) escucha solo en la IP del teléfono con la que se llegó al
  aparato (IPv4: DLNA lo es en la práctica y la URL publicada no lleva corchetes). Un hilo acepta y un grupo fijo de 8
  atiende, sin cola: la conexión que sobra se cierra. La ruta secreta se compara en tiempo constante.
- **Direcciones de confianza** (`Ssdp.trustedLocation`): HTTP, IP literal (sin DNS), privada o de enlace local, nunca
  loopback, comodín ni multidifusión, y la misma IP que mandó la respuesta. La última usada (guardada, sin remitente)
  solo necesita ser una IP privada. Como mucho 32 aparatos por búsqueda.
- **Servicios del mismo aparato:** la `controlURL` resuelta tiene que tener el mismo host que la `LOCATION` (el puerto
  puede cambiar); si no, el servicio se trata como inexistente. Un `URLBase` hacia otro host se ignora.
- **La descripción** tiene un tope de 256 KB (el resto del paquete, 1 MB).
- **XML en tiempo lineal:** `tag` y `blocks` buscan el siguiente cierre y, hacia atrás sin pasar de lo ya leído, su
  apertura. Aceptan lo mismo que antes (prefijo opcional y atributos). No se cambió a un analizador estricto: las
  descripciones reales vienen mal formadas a menudo y el enfoque tolerante funciona con la Xbox del dueño.

## Consecuencias

- Un aparato que anuncie una `LOCATION` en otra IP que la suya (algunos con varias interfaces) deja de aparecer. Si
  pasa en la verificación con aparatos reales, la regla se relaja a "IP privada en la misma subred /24 que el
  remitente", se documenta aquí y se agrega la prueba. La condición de IP privada no se quita.
- Transmitir con el teléfono en una red IPv6 pura no funciona (antes tampoco: la URL publicada no lo soportaba).
- Pruebas en `engine/playback/src/test/.../cast/DlnaTest.kt`: respuestas mal formadas, tope de clientes, dirección de
  escucha, direcciones de confianza, `controlURL` hacia otro host y XML hostil (menos de 1 s con 256 KB).
- **Pendiente:** la verificación manual con la Xbox o TV del dueño (buscar, conectar a la última usada, transmitir
  canción local, descargada y en línea, adelantar, cambiar de canción y 5 minutos con la pantalla apagada).

## Notas de la prueba con la Xbox del dueño (26/11/2026, Surco Exp 2.0.29)

Lo que reportó el dueño, con foto de la TV:
- La Xbox **sí aparece** en la búsqueda y **sí recibe** la canción: se abre la app **Media Player** de la Xbox (en las
  consolas actuales, Play To lo recibe esa app, no la vieja "Películas y TV"). La fuente aparece como
  `playtoreceiversource:`.
- Detecta la **duración** (4:00) pero se queda en **0:00 con el botón de reproducir**, como en pausa. No suena.
- En otro intento, la Xbox mostró un aviso de que no se puede usar esa fuente de Play To y que se use otra configuración
  de "source service" admitida (texto exacto pendiente).
- El título de la canción no se ve: en vez del nombre sale `playtoreceiversource:` y no hay portada.

Causa probable y cambio (2.0.30):
- Surco mandaba `SetAVTransportURI` y enseguida `Play`. Media Player abre la canción unos instantes después, y un Play
  que llega antes se pierde. Ahora `CastPlayer.startWhenLoaded` espera a que deje `TRANSITIONING` e insiste con Play
  cada 0,75 s, durante unos 9 s como mucho, hasta que reporte `PLAYING`. Un `PAUSED_PLAYBACK` antes de haber sonado ya
  no se toma como "el usuario pausó", sino como "se cargó en pausa": se le vuelve a dar Play.
- El DIDL lleva ahora `duration` en el `res`.
- El título que no aparece no se resolvió. Media Player parece no leer el DIDL, o leer las etiquetas del archivo: el
  M4A de YouTube no trae etiquetas. Queda pendiente.

Alternativa si Play To sigue fallando (investigado, sin documentación oficial de Microsoft):
- Las guías actuales dicen que las Xbox reciben DLNA con la app **Media Player** (o VLC para Xbox) de la Microsoft
  Store. Pero el camino que más se usa es el inverso: el teléfono funciona como **servidor de medios** (DLNA DMS) y,
  en la Xbox, Media Player lo ve en su lista de servidores y reproduce desde ahí.
- Plan: "Compartir con la Xbox" en Surco, un servidor DLNA con carpetas "Sonando ahora", "Me gusta", "Descargadas" y
  "Listas". Se navega desde la Xbox y el control queda en el control de la Xbox, no en el teléfono. Solo se hace si la
  2.0.30 sigue sin sonar.
