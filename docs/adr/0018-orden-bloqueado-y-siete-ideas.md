# ADR 0018: 1.3.0, orden bloqueado y siete mejoras

## Contexto
El usuario pidió poder bloquear el reordenamiento por arrastre (se movían canciones sin querer al desplazarse), pero
sin perder la posibilidad de cambiar el orden. Después aprobó siete ideas para la estable: listas importadas al día,
editar el nombre a mano, canciones repetidas, copia automática, widget, ajustes rápidos y aviso de versión nueva.

## Decisión
- **Bloquear el orden** (Ajustes → Biblioteca, `reorderLocked`, empieza desbloqueado). Se lee en toda la app con
  `LocalReorderLocked`. Bloqueado: en listas, Me gusta y la cola desaparece el asa y no se arrastra; mantener presionada
  la canción abre su menú, que trae primero "Mover al principio / arriba / abajo / al final" (`moveActions()`, solo las
  que aplican) y "Quitar". En la cola el asa se cambia por ⋮ con "Reproducir siguiente", mover y quitar. El menú ⋮ de
  canción ahora se desplaza y pone primero las acciones del lugar donde se abrió.
- **Listas importadas al día**: la lista guarda su enlace (`PlaylistEntity.sourceUrl`, BD 9, migración automática).
  "Actualizar desde el enlace" en su menú y `PlaylistSyncWorker` cada 7 días agregan solo las canciones nuevas; no se
  quita nada (el usuario pudo haber borrado o reordenado a propósito). Las importadas antes de 1.3.0 no tienen enlace.
- **Editar datos…** (menú ⋮): título, artista y álbum a mano (`TrackEditor` → `ArtworkOverrideEntity.userEdited`).
  Sobrevive al reescaneo y "Buscar carátulas" ya no lo pisa (solo cambia la portada).
- **Repetidas**: `Duplicates.find` agrupa por título y artista normalizados (sin acentos ni mayúsculas) y duración
  ±2 s (una versión en vivo no es copia); la de mejor calidad queda primero. Ajustes → "Canciones repetidas" permite
  borrar las copias del teléfono; en una lista, "Quitar repetidas" quita las entradas duplicadas.
- **Copia automática** (Tus datos): carpeta elegida con el selector del sistema (permiso persistente);
  `AutoBackupWorker` semanal escribe `sonora-respaldo-<fecha>.json` (el mismo formato de Exportar) y conserva 4.
- **Widget** (`PlayerWidget`, RemoteViews): portada a 192 px, título, artista y anterior / reproducir / siguiente.
  `PlayerWidgetUpdater` escucha al reproductor solo si hay algún widget puesto.
- **Ajustes rápidos**: "Sonora" (reproducir / pausar; sin cola abre la app) y "Temporizador" (15 → 30 → 60 → apagado).
- **Aviso de versión nueva**: `GitHubUpdateNotice` pregunta una vez por arranque por el último Release del repositorio.
  Como es privado, necesita un token *fine-grained* de solo lectura en `secrets.properties` (`githubToken`); sin él,
  o sin Releases publicados, no avisa nada. Muestra un aviso con "Ver" y una tarjeta arriba de Ajustes.

## Consecuencias
- El token de GitHub queda dentro del APK: debe ser de solo lectura y solo de este repositorio.
- Probado en la variante `benchmark` (R8): bloqueo, menús de mover, quitar repetidas y canciones repetidas.
