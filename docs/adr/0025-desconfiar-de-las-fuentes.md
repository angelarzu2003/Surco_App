# ADR 0025: desconfiar de las fuentes sin romper YouTube

Estado: aceptada (versión 1.8.0).

## Problema

La lista de servidores públicos de Invidious la decide un tercero, y un solo servidor bastaba para confiar en todo su
dominio, aunque fuera compartido (`duckdns.org`, `github.io`…). Tampoco había forma de retirar una fuente sin sacar otro
APK, y lo descargado solo se juzgaba por lo que decía el servidor.

## Decisión

Regla: **una defensa nueva no puede dejar a alguien sin música**. Sin política publicada, todo funciona como antes.

1. **Contenido** (`AudioContent`): una descarga se rechaza si es claramente otra cosa (página, JSON, ejecutable) o si pesa
   tan poco que no puede ser la canción completa (menos de 8 kbps). No se exige una firma de audio conocida: hay MP3
   válidos que empiezan con basura. Rechazar baja el puntaje de ese proveedor.
2. **Consentimiento** (`ConsentedYtDlpProvider`): interruptor en Ajustes → Fuentes en línea, **encendido por defecto**.
   Se propuso apagarlo por defecto y usar a los voluntarios como último recurso; se descartó por la medición de abajo.
3. **Lista aprobada**: `approvedServers` en la política firmada reemplaza la lista de Invidious. Sin ella, se usa la de
   siempre. Una lista de internet tampoco puede apuntar a la red local (`isPublicHost`).
4. **Confianza por servidor**: en dominios compartidos se confía solo en ese servidor. Los demás conservan sus subdominios
   hermanos, que Invidious usa para entregar el audio. La lista de dominios compartidos es fija en el código, no la de
   sufijos públicos de OkHttp: no se pudo leer en las pruebas JVM y, si faltara en un teléfono, rompería el Plan B.
5. **Política firmada** (`SourcePolicy`, `tools/politica-fuentes`): retira servidores o proveedores sin sacar otro APK. Se
   firma con Ed25519, con la llave fuera del repositorio. No se acepta una versión menor a la guardada. Si falla la red o
   no hay archivo publicado, sigue la política que había.
6. **Actualizaciones** (`ApkTrust`): antes de abrir el instalador se comprueba que el APK sea esta app, más nueva y con la
   misma firma, y que venga de un Release de `sonora-releases`. Solo protege desde 1.8.0: la 1.7.1 instala con su código.

## Medición que cambió el diseño

El 1 de noviembre de 2026, en vivo desde una PC, con `jsoup` 1.23.2 y `guava` 33.7.2:

- **Plan A:** búsqueda, sugerencias, relacionados y una descarga completa funcionan.
- **Plan B (voluntarios):** búsqueda y audio responden.
- **Plan C:** un pedido de 1 KB responde 206, pero 4 MB o sin rango dan **403**. Resuelve, pero no entrega la canción.

Por eso el orden de la cadena no cambió: poner el Plan C antes que el B haría fallar canciones que hoy suenan. La prueba
en vivo anterior del Plan C pedía 1 KB, por lo que no detectaba el problema. Falta medirlo desde la red de un teléfono.

## Límites

- La lista de servidores sigue viniendo de Invidious hasta que se publique una aprobada.
- Mientras el Plan A falle, los voluntarios siguen viendo qué se pide, salvo que se apague el interruptor.
- La comprobación de contenido cubre descargas; al reproducir en línea decide ExoPlayer.
- Los dominios compartidos son una lista fija: uno nuevo requiere otra versión, o bloquearlo con la política.
