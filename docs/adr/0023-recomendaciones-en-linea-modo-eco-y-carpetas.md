# ADR 0023: recomendaciones en línea, Modo Eco y carpetas elegidas

## Contexto
El usuario pidió tres cosas, en este orden: que "tus gustos" recomiende música externa y no lo que ya tiene en el teléfono
("la descargué por algo"), quitar el lag parcial en cualquier teléfono con un Modo Eco, y pedir acceso directo a una carpeta
en lugar del permiso general de Android, con una vista de carpetas más clara (tomando como referencia SpotiFLAC).

## Decisión

### Recomendaciones
- **Lo del teléfono enseña, pero no se recomienda.** El gusto se sigue aprendiendo de todo lo que suena. Con red, "Para ti",
  "Tus mixes", "Similar a…", radio y estados de ánimo solo traen música en línea que no tengas ya, aunque venga de otra fuente con
  otro nombre (`SongIdentity`, `PhoneLibrary`). Sin red o sin respuesta de los catálogos se usa el teléfono, y Inicio lo dice.
- **Candidatas**: lo que YouTube sugiere después de tus canciones (`RelatedTracksSource`), tus artistas, sus parientes y tus
  géneros. Se fusionan por **Reciprocal Rank Fusion** (`CandidateFusion`): lo que sugieren varias consultas sube.
- **Calidad de la lista**: tope por artista, fuera recopilaciones, avances y karaokes (`Recommendable`), artistas que saltas o
  rechazas fuera, colaboraciones que cuentan para cada persona, y la sesión en curso se sigue también sin análisis de audio.
- **Rotación**: lo recomendado e ignorado baja de puesto unos días. Al abrir, Inicio muestra lo último recomendado mientras
  responden los catálogos. Cada consulta se hace una vez por actualización y con datos móviles se hacen menos.

### Rendimiento
Para todos los teléfonos:
- Sin desenfoque que mostrar (Android 11 o menos) la pantalla ya no se graba como fuente del vidrio.
- El latido de los esqueletos se lee al dibujar: una lista de portadas cargando no se recompone en cada cuadro.
- El avance de la canción se lee solo en la barra y la letra, no en todo el reproductor; el fondo sigue solo a la portada.
- Los fondos difuminados cargan una miniatura y el análisis de audio corre en un hilo de prioridad mínima.

**Modo Eco** (Ajustes → Rendimiento: Automático, Modo Eco o Todos los efectos). Automático lo activa con 4 GB de memoria o menos.
Desde el 27 de diciembre de 2026 Rendimiento también decide la frecuencia de la pantalla y ya no hay un ajuste aparte
("Fluidez de la pantalla"): Modo Eco pide 60 Hz, Automático hasta 120 Hz y Todos los efectos la más alta que tenga.
Quita vidrio, fondos difuminados, transiciones, color de la portada y visualizador, y el análisis espera a que el teléfono cargue.

### Carpetas
- **La app abre sin pedir permisos.** En Biblioteca → Carpetas se elige la carpeta con el selector del sistema (Storage Access
  Framework) y Sonora solo ve lo que hay dentro; se pueden agregar varias. El permiso de Android sigue como opción secundaria
  ("buscar en todo el teléfono"), y quien ya lo había dado no pierde nada.
- **Escaneo incremental** (`FolderLibraryReader`): se recorre el árbol y solo se leen las etiquetas de lo nuevo o modificado. Respeta
  `.nomedia`. Las portadas incrustadas se guardan reducidas, una por álbum. Las carpetas no avisan de cambios: se revisan al volver a
  la app (como máximo cada 5 minutos) y con "Buscar canciones nuevas".
- **Permiso perdido**: la carpeta se marca y se ofrece volver a elegirla; sus canciones no se borran mientras tanto.
- **El mismo archivo por otra vía** conserva id, listas e historial (`LocalTrackSync`: misma carpeta y tamaño, cambio de MediaStore
  a carpeta o al revés). No hace falta migrar la base.
- **Vista**: árbol con migas de pan, portadas y nombres legibles (`FolderTree`) en vez de rutas; se administra desde una hoja.

## Consecuencias
- Android no deja elegir la raíz del almacenamiento ni la carpeta Descargas completa (Android 11+): se elige una subcarpeta o se usa
  el permiso del teléfono. Leer etiquetas la primera vez tarda con miles de archivos; se muestra el avance.
- Recomendar en línea gasta datos: con datos móviles se hacen menos consultas.

## Verificación
Pruebas de unidad y compilación completa de `:app` con su grafo de Hilt. Falta probarlo en un teléfono: el selector de carpetas,
la lectura real de etiquetas, el aspecto de Modo Eco y la mejora de fluidez no se ejercitaron en un dispositivo.
