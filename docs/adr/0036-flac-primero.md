# ADR 0036: FLAC primero con fuentes abiertas

Estado: aceptada (versión 2.0.63, experimental).

- **Jamendo** viene con su client_id (de `secrets.properties`, fuera de git) y se escucha en FLAC; con datos o ahorro, MP3.
- **Internet Archive**: sellos, conciertos y música con licencia Creative Commons. Los conciertos no aparecían porque su
  tipo es `etree`, no `audio`. Se ignoran los archivos privados y "Flac FingerPrint" (texto). Los `stream_only` no se
  marcan descargables. Límite conocido: la licencia la declara quien sube el disco.
- **FLAC solo como opción** (desde la 2.0.71): la app no cambia sola a FLAC al reproducir ni al descargar. Aparece en
  "Opciones de calidad" y se descarga si se elige. Antes lo buscaba por su cuenta; el dueño pidió quitarlo.
- Privacidad: el título y el artista se consultan en Jamendo e Internet Archive; apagar la fuente en Ajustes lo evita.
- Medido: Jamendo 11 de 12 pistas en FLAC real, pero 0 de 100 canciones de la biblioteca del dueño; Archive 1 de 45.
  La música comercial sin pérdida requiere archivos propios, compras o un servicio con acceso oficial.
