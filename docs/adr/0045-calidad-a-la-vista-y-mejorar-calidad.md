# ADR 0045: la calidad a la vista, los audífonos a su máximo y «Mejorar calidad»

Estado: hecho en la 3.0.2 (25 de diciembre de 2026). Lo de los códecs falta probarlo en un teléfono con audífonos LDAC.

## Contexto

La calidad de lo que suena solo se veía en una hoja escondida, y decía cómo era el archivo, no lo que llega a los oídos.
Con audífonos Bluetooth lo decide el códec, que Android elige solo y casi nunca en su máximo. Además, mucha música del
teléfono está en MP3 de 128 kbps, y «Opciones de calidad» solo busca una mejor canción por canción.

## Decisión

### La calidad a la vista

1. Debajo de la línea de reproducción va una etiqueta con el nivel (Hi-Res, Sin pérdida, Alta, Estándar, Baja). Al tocarla
   sale el camino: canción → teléfono → salida.
2. `AudioPath` (`core/domain`) arma ese camino con lo que de verdad se sabe: el formato del archivo, lo que recibe Android
   y el códec en uso. Lo que no se sabe no se pinta, y se señala cuál de los tres pasos es el que limita.
   Los kbps son siempre el promedio (lo que pesa entre lo que dura): algunos servidores anuncian el máximo, y el mismo
   archivo salía con 147 en la lista y con 129 ya descargado.

### Los audífonos a su máximo

3. Android deja leer y pedir el códec A2DP con `getCodecStatus` y `setCodecConfigPreference`, que no son API pública. Se
   llaman por reflexión y hacen falta `BLUETOOTH_CONNECT` y estar vinculado con esos audífonos (`CompanionDeviceManager`,
   una sola vez, con el diálogo de Android). Si algún teléfono no los trae, la app se comporta como siempre.
4. La preferencia dura hasta que se desconectan, así que se pide una vez en cada conexión (`CodecAsks`): solo LDAC o aptX
   HD, a la frecuencia más alta que admitan los dos. Cada cambio corta el sonido un segundo: si Android no hace caso no se
   insiste, y si el usuario lo cambia por su cuenta se respeta.
5. En Ajustes → Tus audífonos se elige: máxima (LDAC a 990 kbps), sin cortes (LDAC que se adapta a la señal) o lo que
   decida Android.

### «Mejorar calidad»

6. Recorre toda la música del teléfono de una en una, empezando por la que peor suena, y guarda lo que encuentra de cada
   canción (tabla `quality_checks`, base 16). Se puede cortar en cualquier momento y sigue donde iba.
7. Es un trabajo de WorkManager en primer plano (`dataSync`) y respeta «Descargar solo con Wi-Fi». Va despacio a propósito:
   a quien no inicia sesión YouTube le admite unas 300 canciones por hora y, si se pasan, bloquea la conexión un rato y deja
   de sonar la música en línea. Con 10 s de pausa (1 s para las que ya están en Alta, por las que no se pregunta en YouTube)
   salen unas 260 por hora. Con 3 canciones seguidas a medias, descansa 10 minutos en vez de insistir.
8. `findBetter` es una búsqueda aparte de «Opciones de calidad»: solo ofrece versiones de la misma grabación y de un nivel
   superior. **La búsqueda en FLAC (ADR 0036) queda fuera**: es una página de terceros protegida contra robots, y cientos de
   preguntas seguidas harían que dejara de contestar para todo. Sigue disponible canción por canción.
   Una respuesta puede quedar **a medias** (`BetterVersions.complete`): si el plan bueno falló, lo que dé el de respaldo se
   ofrece, pero se vuelve a preguntar más tarde, hasta 3 veces. Con una en Alta ya no se insiste.
9. Nada cambia hasta que el usuario elige. Llegan todas palomeadas y en la calidad más alta que se encontró.
10. Cuando una descarga termina, sus listas, su Me gusta y su historial pasan a la versión nueva. **El archivo de antes nunca
    se borra solo**: sale aparte, con un botón para borrarlo.
11. Las descargas que se recuperan de la carpeta de Surco no siempre saben su formato: antes de contar o buscar, se lee de su
    propio archivo (`MissingFormats`).

### Menos Ajustes

12. Se quitan «Letras» (el orden de las fuentes: siempre se usan todas) y la pantalla de licencias. Las licencias GPL,
    Apache, MPL, MIT y BSD obligan a entregar sus avisos: van en `app/src/main/assets/licencias-de-terceros.txt` y el aviso
    de privacidad las menciona. Al agregar una biblioteca hay que sumarla ahí.

## Consecuencias

- Con música comercial, lo normal es llegar a Alta (Opus de 160 kbps); sin pérdida, solo si alguna fuente libre la tiene.
- Las listas no se rompen: quien tenía la canción vieja ve la nueva en el mismo lugar.
- La reflexión de los códecs puede dejar de funcionar en un Android futuro. Falla en silencio y queda anotada en el
  registro de diagnóstico, sin el nombre ni la dirección de los audífonos.

## Relacionado

ADR 0008 (audio Hi-Res y calidad), 0024 (descargas a prueba de fallas), 0036 (FLAC primero), 0038 (registro de diagnóstico).
