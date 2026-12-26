# Códigos de error de Surco

Glosario de los códigos que salen en el registro de diagnóstico y en el paquete de "Reportar un problema". Sirve para
dos cosas: entender un reporte de un vistazo y encontrar fallos que en la pantalla no se notan, porque la app los
resolvió sola.

## Cómo se leen

`LET-01·R02` son dos partes:

- **Antes del punto, qué falló.** Las letras dicen de qué parte de la app es (`LET` = letras) y el número, qué cosa.
- **Después del punto, por qué.** `R02` siempre es "la respuesta tardó demasiado", falle lo que falle.

Entonces `LET-01·R02` es: *una fuente de letras no respondió, porque tardó demasiado*.

## Qué mirar primero

1. Los marcados con **grave**.
2. Cualquiera que termine en **R20**: es una falla del código de Surco, no de la red ni del teléfono.
3. **R05** o **R10** repetidos en lo mismo: un servicio de fuera cambió y hay que adaptar la app.
4. Los que se repiten mucho en poco tiempo.

No preocupan **R01** y **R02** sueltos (sin internet o red lenta) ni **R19** (la canción se borró de donde estaba).

## Por qué falló

| Código | Qué quiere decir | Qué hacer |
| --- | --- | --- |
| `R00` | No hubo error: es algo que se midió o se revisó | Ver el detalle |
| `R01` | Sin internet, o no se encontró el servidor | Revisar la red y probar otra vez |
| `R02` | La respuesta tardó demasiado | Red lenta o servicio saturado: probar más tarde |
| `R03` | La conexión se rechazó o se cortó a la mitad | Probar otra vez o con otra red |
| `R04` | No se pudo hacer la conexión segura | Revisar la fecha del teléfono y si la red filtra páginas |
| `R05` | El servicio no dejó entrar (401 o 403) | Esperar un rato; si sigue otro día, cambió el servicio: avisar |
| `R06` | Ya no existe lo que se pidió (404 o 410) | Suele ser contenido borrado |
| `R07` | Demasiadas peticiones seguidas (429) | Esperar unos minutos |
| `R08` | El servicio está fallando (500 o más) | Esperar: no es la app |
| `R09` | El servicio contestó otra cosa | Avisar si se repite |
| `R10` | Los datos llegaron con una forma que la app no conoce | Si se repite, cambió el servicio: avisar |
| `R11` | No queda espacio en el teléfono | Liberar espacio |
| `R12` | El archivo ya no está | Se movió o se borró fuera de la app |
| `R13` | No se pudo leer o escribir un archivo | Revisar la memoria SD y el espacio |
| `R14` | Falló la base de datos | Avisar: puede ser grave |
| `R15` | Falta un permiso | Darlo en los ajustes de Android |
| `R16` | No alcanzó la memoria del teléfono | Cerrar otras apps; avisar si se repite |
| `R17` | Una llave o una firma no coincide | Avisar si se repite |
| `R18` | Ninguna fuente tiene la canción | Probar otra versión de la canción |
| `R19` | La canción está borrada o bloqueada en el país | Probar otra versión de la canción |
| `R20` | Falla del código de Surco | Avisar siempre: hay que corregirla |
| `R99` | Otra razón | Ver el detalle |

## Qué falló

### APP · La app en general

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `APP-01` **grave** | La app se cerró por un error | Surco se cierra de golpe y al abrirla ofrece avisar |
| `APP-02` **grave** | Android la cerró por congelarse | No responde y Android la cierra |
| `APP-03` **grave** | Se cayó el motor nativo (audio o base de datos) | Surco se cierra de golpe |
| `APP-04` | Android la cerró porque faltaba memoria | Al volver, la app empieza de nuevo |
| `APP-05` **grave** | El teléfono la cerró con la música sonando | La música se corta con la pantalla apagada |
| `APP-06` | La pantalla se quedó quieta más de 0.7 segundos | Un tirón al tocar o deslizar |
| `APP-07` **grave** | Falló una tarea de fondo que nadie esperaba que fallara | Nada: antes esto cerraba la app |

### REP · Reproducción

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `REP-01` **grave** | No se pudo reproducir una canción | Se salta la canción o sale el aviso de error |
| `REP-02` | No quedó lista por adelantado la siguiente | La siguiente tarda un poco en empezar |
| `REP-03` | No se pudo armar la radio o el mix | Suena solo la canción elegida, sin parecidas después |
| `REP-04` | El teléfono no dejó usar un efecto de sonido | El ecualizador o los graves no cambian nada |
| `REP-05` | La salida USB no aceptó el audio sin cambios | Suena, pero no en modo exacto |
| `REP-06` | Los audífonos bajaron de códec o no se pudo leer cuál usan | Suena con menos calidad por Bluetooth |
| `REP-07` | No se pudo leer el sonido para las ondas | El fondo del reproductor no se mueve con la música |
| `REP-08` | Una canción tardó 5 segundos o más en cargar | Espera larga antes de sonar o a media canción |
| `REP-09` | No se encontró la canción en otra subida ni en otra fuente | Se salta una canción que dejó de funcionar |

### LET · Letras

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `LET-01` | Una fuente de letras no respondió | Sale "sin letra" o tarda |
| `LET-02` | No se pudo traducir la letra | Aviso de que no se pudo traducir |
| `LET-03` | No se pudo pasar la letra a nuestro alfabeto | Se queda en japonés, coreano… |
| `LET-04` | No se pudo leer la letra que trae el archivo | Una canción del teléfono sale sin su letra |

### BUS · Búsqueda y páginas en línea

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `BUS-01` | Una fuente no contestó a la búsqueda | Faltan resultados |
| `BUS-02` | No llegaron las sugerencias al escribir | No salen sugerencias |
| `BUS-03` | No se pudo abrir o guardar un álbum en línea | El álbum sale con error |
| `BUS-04` | No se pudo cargar una parte de la página del artista | Faltan canciones o álbumes del artista |
| `BUS-05` | No se pudieron buscar las calidades de una canción | Salen menos opciones de calidad |
| `BUS-06` | Falló una parte de la búsqueda en línea | Solo salen canciones del teléfono |

### FUE · De dónde sale el audio

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `FUE-01` | Un plan de YouTube no entregó el audio | Tarda más: se prueba con otro plan |
| `FUE-02` | No llegó la lista de servidores públicos | Nada, mientras los otros planes sirvan |
| `FUE-03` | No se pudo leer la lista firmada de fuentes permitidas | Nada: se usa la última que sirvió |
| `FUE-04` | YouTube no dio canciones parecidas | Radios más cortas o repetidas |

### DES · Descargas

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `DES-01` | Hay descargas que fallaron | Salen en rojo en Sin conexión |
| `DES-02` | No se pudo pasar una descarga a la carpeta Surco | La canción suena, pero no se ve en el teléfono |
| `DES-03` | Falló el repaso de las descargas | Algo elegido para "Sin conexión" no se baja solo |
| `DES-04` | No se guardó la portada de una descarga | Sin internet, la canción sale sin portada |
| `DES-05` **grave** | Una descarga terminada ya no tiene su archivo | Dice "descargada", pero necesita internet |
| `DES-06` | No se pudo apartar espacio para bajar | La descarga puede quedarse a medias |

### BIB · Tu música

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `BIB-01` **grave** | No se pudo leer la música del teléfono | La Biblioteca sale vacía o incompleta |
| `BIB-02` | No se pudo leer una carpeta elegida | Faltan las canciones de esa carpeta |
| `BIB-03` | No se pudieron leer los datos de un archivo | Una canción sale con el nombre del archivo |
| `BIB-04` | No se pudo buscar o guardar una portada | Una canción sale sin portada |
| `BIB-05` | Los géneros guardados no se pudieron leer | Se vuelven a buscar solos |
| `BIB-06` | No se pudo reconocer una canción por su sonido | "Corregir datos" no encuentra nada |
| `BIB-07` | No se pudo borrar un archivo del teléfono | La canción sigue ahí |
| `BIB-08` | No se pudo guardar el nombre real de tus archivos | Las recomendaciones conocen menos tu música |
| `BIB-09` | No se pudo analizar el sonido de una canción | Esa canción cuenta menos en las mezclas |
| `BIB-10` | No se pudo anotar una canción en línea | Aviso de que no se pudo abrir la canción |
| `BIB-11` | Falló "Mejorar calidad" con una canción | Esa canción se queda con el archivo que tenía |

### LIS · Listas

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `LIS-01` | No se pudo poner al día una lista enlazada | No aparecen las canciones nuevas |
| `LIS-02` | No se pudo importar una lista o un respaldo de otra app | Aviso de que el archivo no sirve |
| `LIS-03` | No se pudo exportar una lista | Aviso de error al guardar |
| `LIS-04` | No se pudo guardar la portada de una lista | La lista se queda con la portada anterior |
| `LIS-05` | No se pudo leer el enlace de una lista | Aviso de que el enlace no sirve |
| `LIS-06` | No llegaron sugerencias para la lista | No salen canciones sugeridas |
| `LIS-07` | No se pudo abrir una canción compartida | Aviso de que no se encontró |

### REC · Recomendaciones

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `REC-01` | No se pudo renovar Inicio | Inicio muestra lo mismo de antes |
| `REC-02` **grave** | No se pudo seguir la cola sola | La música se detiene al acabar la cola |
| `REC-03` | No llegaron artistas parecidos | Menos música nueva |
| `REC-04` | No se pudo averiguar el género de un artista | Mezclas menos afinadas |
| `REC-05` | No se pudo armar una mezcla por idioma o ánimo | El botón no arma la mezcla |
| `REC-06` | No cargó una sección de Explorar | Sale "No se pudo cargar" con Reintentar |
| `REC-07` | No se guardaron los gustos del principio | Inicio empieza sin tus artistas |

### IAM · Recomendaciones con IA

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `IAM-01` | No se pudo abrir la llave del modelo | Se recomienda sin IA hasta volver a bajarla |
| `IAM-02` | Un archivo del modelo está dañado | Se recomienda sin IA |
| `IAM-03` | No se pudo bajar el modelo | La descarga del modelo falla |
| `IAM-04` | No se pudo consultar si hay modelos nuevos | Nada: se usa el que ya está |

### TRA · Transmitir a la tele o bocina

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `TRA-01` | El aparato no aceptó la conexión | Aviso de que no respondió |
| `TRA-02` | El aparato dejó de contestar | Se desconecta solo |
| `TRA-03` | El aparato no aceptó una canción | Se la salta o se queda callado |
| `TRA-04` | No se pudieron buscar aparatos | La lista sale vacía |
| `TRA-05` | Falló el video en el aparato | El video se detiene |
| `TRA-06` | No se pudo preparar la canción o su portada | Suena sin portada o tarda en empezar |
| `TRA-07` | No se pudo abrir la página para el navegador | La dirección no abre |

### VID · Video

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `VID-01` | No llegaron las partes que se saltan | No se saltan los anuncios del video |
| `VID-02` | No cargó un video | Aviso de error en el video |
| `VID-03` | No se encontró el siguiente video | Se queda en el mismo al terminar |
| `VID-04` | No se guardó por dónde ibas | El video empieza desde el principio |
| `VID-05` | No se pudo leer o borrar un video descargado | Falta un video en la lista |

### DAT · Tus datos y copias

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `DAT-01` **grave** | No se guardó la copia en la carpeta Surco | Nada, pero la copia queda vieja |
| `DAT-02` **grave** | No se pudo leer la copia de la carpeta Surco | No se recuperan los datos solos |
| `DAT-03` **grave** | Falló la copia automática | Nada, pero la copia queda vieja |
| `DAT-04` **grave** | No se pudo recuperar un respaldo | Aviso de que no se pudo |
| `DAT-05` | Se dejó de seguir la carpeta de datos | La copia se actualiza menos seguido |
| `DAT-06` | No se anotó una escucha | Falta una reproducción en tu historial |
| `DAT-07` **grave** | La base de datos tiene un daño | Puede faltar música, listas o Me gusta |
| `DAT-08` **grave** | El teléfono perdió la clave de tus datos | La app empieza vacía y ofrece recuperar |
| `DAT-09` **grave** | La base de datos se dañó y no abre | La app empieza vacía y ofrece recuperar |

### ACT · Actualizaciones

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `ACT-01` | No se pudo preguntar si hay versión nueva | No sale el aviso de actualizar |
| `ACT-02` | No se pudo bajar o instalar la versión nueva | Aviso de que falló la actualización |

### TEL · El teléfono

| Código | Qué pasó | Qué se nota en la app |
| --- | --- | --- |
| `TEL-01` | Queda muy poco espacio | Fallan descargas y copias |
| `TEL-02` | Android puede cortar Surco en segundo plano | La música se puede parar con la pantalla apagada |
| `TEL-03` | El teléfono no tiene con qué elegir archivos | Aviso de que no hay selector de archivos |
