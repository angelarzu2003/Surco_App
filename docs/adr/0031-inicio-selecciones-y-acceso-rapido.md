# ADR 0031: Inicio con "Selecciones rápidas" y "Acceso rápido"

Estado: aceptada (versión 1.9.0, sin publicar).

## Contexto

El dueño pidió que Inicio se pareciera a YouTube Music:
- **Selecciones rápidas:** basadas en las recomendaciones, en columnas de 4 canciones con portada, nombre, artista y
  duración, que se deslizan a la derecha.
- **Acceso rápido**, debajo: una cuadrícula de portadas que también se desliza.

## Decisión

### Selecciones rápidas

- **Contenido:** la mezcla "Para ti" del recomendador (en línea, ADR 0023). Sin red, lo más escuchado del teléfono,
  como antes. Hasta 20 canciones.
- **Diseño:**
  - `LazyHorizontalGrid` de 4 filas;
  - cada columna ocupa el 88 % del ancho (máximo 420 dp), así que se asoma la siguiente;
  - al soltar el dedo se acomoda al inicio de una columna (`rememberSnapFlingBehavior`).
- **Cada fila:** portada, título y "artista · duración". Aquí no se muestra el nombre del catálogo, gracias al
  parámetro `showSource` de `TrackRow`.

### Acceso rápido

- **Diseño:**
  - páginas de 3×3 portadas con el nombre debajo (`HorizontalPager`);
  - puntos de página;
  - los artistas van en círculo y "Me gusta" va con un corazón;
  - lo fijado lleva una chincheta.
- **Fijar o quitar:** mantener presionado.
- **Elementos:** tus listas, álbumes y artistas que escuchas, y "Me gusta". Máximo 27.
- **Orden** (`QuickAccessRanking`, función pura del dominio):
  1. Lo fijado, en el orden en que se fijó.
  2. El resto, por uso reciente: cada escucha pesa la mitad cada 7 días. Un álbum o un artista suma sus escuchas;
     una lista, las escuchas de sus canciones.
  3. Con poco historial, se completa con las listas más nuevas.
- **Datos:**
  - una tabla nueva, `quick_access_pins` (base de datos v11, migración automática), solo con lo fijado;
  - el uso sale de `play_events` unido a `tracks`, de las últimas 8 semanas: lo más viejo ya no cambia el orden.
  
  No se cambió el reproductor para anotar desde qué lista se escuchó cada canción.
- **Cuándo se recalcula:** al fijar y al cambiar las listas o los Me gusta (`RoomQuickAccessRepository`).

## Consecuencias

- Una lista con canciones que también están en un álbum suma las mismas escuchas que el álbum. Es intencional:
  aparece la que más se usa de las dos según el peso, y lo fijado siempre gana.
- La barrita de "escuchado a medias" del video de YouTube Music no se implementó: Sonora no guarda en qué punto quedó
  una colección.
- Pruebas: `QuickAccessRankingTest`.
