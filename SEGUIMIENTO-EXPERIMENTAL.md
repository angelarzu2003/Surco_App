# Seguimiento de Sonora Exp (rama `experimental/ui`)

Estado al 5 de noviembre de 2026. Sirve para seguir el trabajo en otra PC o en la nube sin repetir nada.

## Lo esencial

- **Solo se trabaja en la experimental**: paquete `dev.angel.sonora.experimental`, nombre "Sonora Exp", versión
  `1.9.8-exp` (versionCode 198). La estable (`dev.angel.sonora`, 1.9.2, ramas `main` y `mejoras-1-8`) **no se toca**.
- Todo se sube a **`experimental/ui`**. La rama `sonora-exp` es una copia vieja de lo mismo y se puede borrar.
- La 1.9.8 todavía **no se publicó** en Releases.
- **Secretos**: `keystore.properties`, `secrets.properties`, el `.jks` y las llaves nunca van a git ni a chats ni a
  enlaces. Se copian a mano a la raíz del proyecto desde `CLAVE-SONORA` (la huella de la firma es `20546b8c…31d8`).

## Compilar

```
git switch experimental/ui
# copiar keystore.properties y secrets.properties a la raíz
gradlew :app:assembleExperimental
```

El APK queda en `app/build/outputs/apk/experimental/app-experimental.apk`. Hay que revisar que la firma tenga la huella
`20546b8c…` (`apksigner verify --print-certs`).

Revisión completa: `gradlew ktlintCheck detekt testDebugUnitTest lintDebug`.

## Qué se hizo, versión por versión (encima de la 1.9.2, `eff06db`)

| Versión | Cambio | Archivos principales |
|---|---|---|
| 1.9.3 | Las canciones en línea de Inicio no sonaban: los planes se lanzaban en paralelo y ganaban el B o el C, cuyas direcciones YouTube rechaza (403). Ahora se prueba un plan a la vez, y un plan cuyo audio falló no se le vuelve a pedir a esa canción durante 30 min. | `engine/streaming/.../chain/StreamChain.kt` |
| 1.9.4 | Deslizar la portada a la izquierda pasa a la siguiente y a la derecha a la anterior (antes iba al revés y repetía la canción). | `feature/player/.../FullPlayer.kt` |
| 1.9.5 | Se recuperó el camino rápido de audio de la 1.9.2 (cliente visionOS de NewPipe) y se precargan las primeras canciones de cada sección de Inicio. Las canciones empiezan a sonar en ~1 s en vez de 2 a 6 s. | `NewPipeProvider.kt`, `StreamingMediaSource.kt`, `feature/home/.../HomeViewModel.kt` |
| 1.9.6 | El widget de la experimental se llama "Sonora Exp" para distinguirlo del de la estable. | `app/src/experimental/res/values*/experimental.xml` |
| 1.9.7 | La cola ("A continuación") sube desde abajo siguiendo al dedo: se ve toda la animación, se puede detener o regresar a medio camino, y al soltar se abre o se cierra según la velocidad y la posición. Se cierra arrastrando hacia abajo, tocando arriba de ella o con "atrás". | `feature/player/.../QueuePanel.kt` (nuevo), `QueueList.kt` (antes `QueueSheet.kt`), `FullPlayer.kt` |
| 1.9.8 | **Arreglos urgentes** (ver abajo). | ver abajo |
| Calidad | ktlint, Detekt, la prueba del recomendador y Lint (ver abajo). | ver abajo |

### 1.9.8: arreglos urgentes

1. **La app se cerraba al actualizar desde la 1.9.1 de la otra PC.** Esa versión dejó la base en la versión 11, con un
   esquema que esta línea no conoce.
   - La base pasa a la versión **12**, que es igual a la 10 (mismo `identityHash`). La 11 se salta.
   - `ForeignSchemaMigration` (11 → actual) reconstruye cada tabla con su forma actual y copia las columnas que tengan en
     común. Las tablas que solo existían en la otra rama se dejan como están.
   - Archivos: `core/database/.../ForeignSchemaMigration.kt`, `SonoraDatabase.kt` (`VERSION = 12`),
     `di/DatabaseModule.kt`, `schemas/.../12.json`, y la prueba en `MigrationTest.kt`.
2. **Permiso de notificaciones.** Se pide la primera vez que suena algo (Android 13+). Sin él, algunos fabricantes como
   Vivo esconden los controles al salir de la app.
   - Archivos: `app/.../ui/NotificationPermission.kt`, `SonoraAppUi.kt` y `AndroidManifest.xml`.
3. **Audio comprobado en los planes B y C.** Antes de entregar la dirección se pide el primer byte. Si YouTube la
   rechaza, el plan cuenta como fallido y la cadena pasa al siguiente.
   - El plan A (NewPipe) **no** se comprueba: sus direcciones visionOS se piden con POST, y un GET normal recibe 403
     aunque se reproduzcan bien.
   - Archivos: `chain/StreamProbe.kt` (nuevo), `StreamChain.kt`, `di/StreamingModule.kt` y `StreamChainTest.kt`.

Se probó en el emulador (API 33), instalada encima de la 1.9.7:
- abre sin cerrarse;
- pide el permiso al sonar y, al aceptarlo, salen los controles en la notificación.

### Calidad del código

- **ktlint (0 avisos).** Formato en `TrackMenuSheet.kt`, `CollectionScreen.kt`, `PlaylistDetailScreen.kt`,
  `DefaultOnlineCatalog.kt` y `RefreshRate.kt`.
- **Detekt (0 avisos en el código).**
  - `PlaybackService.onCreate` se partió: la creación del reproductor está en `buildPlayer()`.
  - La condición del aleatorio pasó a `repeatsAnOrder()`.
  - Las constantes de `PlayerSheetState.kt` tienen nombre. Ese archivo se llamaba `PlayerSheet.kt`.
  - `@Suppress("TooManyFunctions")` justificado en `TrackActionsViewModel` y `TrackActions`, como en `PlayerViewModel`.
- **DefaultRecommenderTest.** Espera a que Inicio se rehaga en segundo plano tras "Dinos qué te gusta"; así funciona
  desde la 1.9.0.
- **Lint (0 errores).**
  - `PlaylistFiles.kt`: importar listas `.m3u` cerraba la app en Android 8 a 12, porque `URLDecoder.decode` con
    `Charset` solo existe desde Android 13. Un `%` suelto en el nombre del archivo ya no rompe la importación.
  - Fuera una comprobación de versión que siempre era cierta (`GitHubUpdateNotice.kt`).
  - Se agregó `@ChecksSdkIntAtLeast` en `FileLibraryBackup.kt`.

## Pendiente

### Lo que hay que traer de `respaldo-experimental-local` (está en la otra PC, no en GitHub)

Primero, en la PC que la tiene: `git push origin respaldo-experimental-local`. Luego hay que traer cada punto y
acomodarlo a la 1.9.8:

- **Carpeta Sonora.** Los datos sobreviven a desinstalar, con el cuadro "Usar datos de usuario guardados" y la opción de
  guardar las descargas ahí.
- **Búsqueda completa.**
  - Álbumes y artistas de YouTube Music en sus pestañas.
  - Pantalla del álbum con Guardar y Descargar.
  - Listas que contienen la canción.
  - Sin audios cortos.
- **Inicio.**
  - "Selecciones rápidas" en columnas de 4 que se deslizan.
  - "Acceso rápido" en cuadrícula 3×3 con fijados.
- **Reproductor.**
  - Línea de avance sin círculo.
  - Título y artista chicos.
  - Botón "Letra" con texto y la rayita abajo.
- **Dentro de la cola nueva de la 1.9.7.**
  - "Reproduciendo de…".
  - Guardar y "Descargar lo que falta".
  - Filtros Todo / Conocida / Por descubrir.
- **Recomendaciones más limpias.**
  - Sin entrevistas, reacciones ni programas de TV.
  - En Acceso rápido, sin canales que solo subieron un video.
  - Los gustos de "Dinos qué te gusta" guardados en la carpeta Sonora.

**Cuidado con la base de datos al unir.** La rama de respaldo usa la versión 11 para sus tablas nuevas, pero aquí la
11 se saltó.
- Sus cambios entran como **versión 13**: hay que subir `SonoraDatabase.VERSION` y agregar `AutoMigration(12, 13)`.
- `ForeignSchemaMigration` lleva una base 11 directamente a la versión actual, así que los teléfonos con la 1.9.1
  conservarán también las tablas y columnas de la otra rama que esta línea ya tenga.
- `sonoraMigrations()` no se toca: la migración 10 → 12 se queda en 12.

### Opcional (Lint)

- 82 textos deberían usar plurales. Hay que cambiar cada llamada a `pluralStringResource`.
- Hay librerías con versión nueva. Hay que probar bien antes de subirlas.
- Hay 5 textos sin usar. No se borraron porque probablemente regresan con la rama de respaldo.
- El aviso `ExportedService` del video es un falso positivo: los servicios de sesión multimedia deben ser exportados.

### Por probar en el teléfono (Vivo)

- Que salgan los controles en la notificación al salir de la app, ya con el permiso. Si no salen, hay que guiar al
  usuario a "Consumo en segundo plano → Permitir".
- Que la cola suba fluida con el dedo. En el emulador se comprobó la posición, pero no se vio la animación.
- Lo que no se ha probado:
  - videos;
  - Android Auto;
  - el widget;
  - el modo coche;
  - "Descargar mix (50)".

## Notas del entorno

En la PC donde se hizo esto (Windows, sin Rust ni NDK) fallan 7 de 451 pruebas, y no es por el código:

- **5 de `NativeEngineTest`.** No hay motor nativo para Windows.
- **2 de `EncryptedSettingsTest`.** Windows no deja renombrar el archivo temporal de DataStore.

Detekt marca 2 líneas largas en `RustTasks.kt` solo ahí, por el parche local que esa PC aplica para compilar sin Rust.
En Linux, WSL o la nube no deberían aparecer.
