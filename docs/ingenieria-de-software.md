# Ingeniería de software en Surco

Cuatro temas aplicados al proyecto: requisitos, patrones de diseño, verificación y validación, y ciclo de vida. Cada
uno se revisa contra lo agregado en las versiones 2.0.72 a 2.0.74: letras, videos descargados y suscripción de TIDAL.
Este documento es la referencia; las decisiones puntuales siguen en `docs/adr/`.

> **Actualización 2.0.76: TIDAL se retiró.** La validación en el teléfono del dueño mostró tres cosas:
> - TIDAL solo da la muestra de 30 s a apps de terceros.
> - Su SDK cierra la app al adelantar, por la diferencia de versión de Media3.
> - El requisito no coincidía con el objetivo real del dueño: escuchar sin pagar plataformas.
>
> Las referencias a TIDAL de abajo quedan como registro del análisis y de por qué se descartó.

## 1. Ingeniería de requisitos

### Cómo se obtienen

- **Elicitación:** los pedidos del dueño en conversación. Cada pedido se vuelve un requisito con su número (RF/RNF) y
  su origen.
- **Restricciones del dueño:** valen para todo el proyecto y no se negocian por versión. Por ejemplo: "no modificar la
  descarga actual", "no tocar el buscador FLAC externo", "nada que salte la protección de servicios de pago" y "firmar
  solo con la clave de Surco".
- **Análisis:** antes de prometer algo se mira si se puede hacer. Por ejemplo, se leyó el código de SpotiFLAC para ver
  de dónde sacaba la música, y la especificación y el SDK de TIDAL para ver qué permiten.
- **Validación con el dueño:** antes de construir algo dudoso se le explica qué sí y qué no se puede. Así pasó con
  SpotiFLAC (no trae proveedores) y con TIDAL (canción completa sin confirmar).

### Requisitos de 2.0.72–2.0.74 y su trazabilidad

| Id | Requisito | Dónde está | Cómo se verifica | Validado en |
|----|-----------|-----------|------------------|-------------|
| RF-1 | Compartir hasta 5 líneas de la letra como imagen con portada | `LyricsCardSheet.kt` | `LyricsCardTest` (línea inicial, tope de 5, color legible) | Emulador: hoja completa, selector de Android |
| RF-2 | Más fuentes de letras, en el orden que elija el usuario | `ChainedLyricsRepository`, `LyricsPlusProvider`, `LyricsSettings.kt` | `LyricsRepositoryTest` (5 casos de orden y fallos), `LyricsPlusProviderTest` | Emulador: reordenar; "Idol" llega por palabra desde LyricsPlus |
| RF-3 | Ver cómo se pronuncia una letra en otro alfabeto | `OnlineLyricsRomanizer`, `LyricsRomanizationViewModel` | `OnlineLyricsRomanizerTest`, `LyricsRomanizationViewModelTest` | Emulador: 群青 en japonés, sola y junto con la traducción; el botón no sale en letras en inglés |
| RF-4 | Sección "Videos descargados" fácil de encontrar | `DownloadedVideosScreen`, `MediaStoreDownloadedVideos`, Sin conexión → fila propia | `DownloadedVideosViewModelTest` | Emulador: lista, ver sin red, borrar |
| RF-5 | ✕ en la ventana flotante para quitar el video sin abrir la app | `VideoActivity` (acciones de imagen en imagen) | Manual (Android no deja probarlo con Robolectric) | Emulador: la ✕ cierra el video |
| RF-6 (retirado en 2.0.76) | Escuchar con la suscripción propia de TIDAL, en FLAC si el plan lo da | `feature/tidal` | `TidalTest` (7), `SdkTidalTest` en emulador (2) | Parcial: falta una cuenta con suscripción (ver riesgos) |
| RNF-1 | No cambiar las descargas existentes | Nada de `feature/downloads` ni de los descargadores cambió | Revisión del diff | Emulador: descarga de video igual que antes |
| RNF-2 | Surco no ve la contraseña de TIDAL | Inicio de sesión en el navegador (OAuth con PKCE) | `TidalTest`: una respuesta no pedida se ignora | Revisión de código |
| RNF-3 | La calidad que se muestra es la que llega | `qualityOf` lee lo que reporta el reproductor de TIDAL | `TidalTest` (texto de calidad) | Pendiente con cuenta real |
| RNF-4 | Ninguna fuente sin permiso ni que rompa protecciones | No se integró ningún proveedor de SpotiFLAC | Análisis del código de SpotiFLAC | Decisión del dueño |
| RNF-5 | Privacidad: cada servicio nuevo dice qué recibe | Textos de Ajustes (LyricsPlus, TIDAL) y Licencias | Revisión de textos | Emulador |

Las pruebas del emulador sobre lo anterior también encontraron un requisito no cumplido de la 2.0.47: "tocar el resto
de la fila reproduce". El nombre del artista tapaba el título y lo abría a él. Se corrigió en `ArtistLink.kt` y quedó
cubierto en `ComponentsTest`.

## 2. Patrones de diseño

| Patrón | Dónde | Por qué aquí |
|--------|-------|--------------|
| **Repositorio** | `LyricsRepository`, `DownloadedVideos`, `SettingsRepository` (interfaces en `core:domain`) | Las pantallas no saben si los datos vienen de Room, MediaStore o la red |
| **Cadena de responsabilidad** | `ChainedLyricsRepository`: archivo → fuentes en línea en el orden elegido; se detiene en la primera letra sincronizada | Agregar una fuente no toca a las demás |
| **Estrategia + registro por conjunto** | `OnlineLyricsProvider` con `@IntoSet` de Hilt; `LyricsRomanizer` | Cada fuente o romanizador es intercambiable y se prueba sola |
| **Adaptador** | `SdkTidal`: el único archivo que conoce el SDK de TIDAL; el resto usa `TidalAccount`, `TidalCatalog` y `TidalPlayer` | Si TIDAL cambia su SDK, se toca un archivo; las pruebas usan dobles sin red |
| **Fachada** | `TidalPlayer` esconde el reproductor, los eventos y los permisos de TIDAL detrás de 6 funciones | La pantalla no maneja estados internos de ExoPlayer ni de TIDAL |
| **Observador** | `StateFlow`/`Flow` en los ViewModel; `ContentObserver` en videos descargados | La lista se actualiza sola al terminar una descarga o borrar desde la galería |
| **MVVM / flujo de datos en un sentido** | `TidalViewModel`, `DownloadedVideosViewModel`, `LyricsRomanizationViewModel` | La interfaz solo muestra un estado; las pruebas ejercitan el ViewModel sin pantalla |
| **Inyección de dependencias** | Hilt (`TidalModule`, `DownloadedVideosModule`) | Implementaciones reales en la app y dobles en las pruebas |
| **Instancia única** | `SdkTidal` con `@Singleton`; el SDK exige un solo `TidalAuth` | Una sola sesión y un solo reproductor de TIDAL |

**Observaciones de la revisión:**

- `FullPlayer.kt` (726 líneas) y `SonoraAppUi.kt` (758) siguen creciendo. Conviene sacar la zona de letras de
  `FullPlayer` a su propio archivo en una versión futura. No se hizo ahora para no mezclar una reorganización con
  funciones nuevas.
- Cada módulo nuevo (`feature:tidal`) depende solo de `core`, como pide la convención de `build-logic`: ninguna
  funcionalidad depende de otra.

## 3. Verificación y validación

**Verificación** (¿se construyó bien?) y **validación** (¿se construyó lo que se pidió?) se hacen en capas:

1. **Estática:** ktlint, Detekt y Android Lint (incluye revisiones de seguridad). Además, en CI: gitleaks, osv-scanner y
   las huellas SHA-256 de cada dependencia en `gradle/verification-metadata.xml`. Las del SDK de TIDAL se agregaron así.
2. **Pruebas unitarias y de componentes:** JUnit, Robolectric y Compose, con unas 800 pruebas en 153 archivos. Cada
   requisito nuevo tiene al menos una (tabla de arriba).
3. **Pruebas en un Android real:** `SdkTidalTest` corre en el emulador porque el SDK necesita el almacén de claves de
   Android, que Robolectric no tiene. Comprueba que el SDK, hecho para Media3 1.5, funciona con el Media3 1.11 de
   Surco.
4. **Validación en la app:** se instala el APK firmado en el emulador y se recorre cada pedido como lo haría el dueño.
   Aquí aparecieron fallos que las pruebas no veían:
    - la hoja de la tarjeta se abría a medias y tapaba el botón;
    - la tarjeta salía casi negra;
    - en Ajustes decía "Letra de LyricsPlus" por un nombre de texto repetido;
    - tocar el título abría al artista.
5. **Aceptación:** el dueño prueba en su teléfono. Va al final y se lleva en `SEGUIMIENTO-EXPERIMENTAL.md`.

**Lo que solo encontró la validación con el dueño (TIDAL):**

- **Cierre al tocar una canción.** R8, que solo actúa en el APK final, rompió el reproductor del SDK. Las pruebas
  unitarias corren sin R8.
- **Cierre al adelantar.** El SDK llama a un constructor de Media3 1.5 que en la 1.11 cambió.
- **Solo muestras de 30 s.**

Lección: una dependencia grande de terceros se valida con el APK final y en el teléfono antes de darla por buena. Y
un requisito se contrasta con el objetivo de quien lo pide, no solo con su redacción.

**Fallas conocidas del entorno.** No son del código y se anotan para no confundirlas con regresiones:

- 5 de `NativeEngineTest`: no hay motor nativo en Windows.
- 2 de `EncryptedSettingsTest`: Windows no deja renombrar el archivo temporal.
- `CrashReportsTest`: falla en grupo y pasa sola.
- `FullPlayerTest > shows the song, the real quality…`: ya fallaba con el código de la 2.0.71; está pendiente de
  revisar.

**Hallazgos de esta revisión, todavía sin cambiar:**

- Si una canción quedó recordada como "sin letra", pasa una semana antes de volver a preguntar a las fuentes en línea,
  aunque se active una fuente nueva. Propuesta: olvidar esas faltas al cambiar las fuentes en Ajustes.
- TIDAL solo suena con su pantalla abierta: no hay controles en la notificación ni en la pantalla bloqueada. Es a
  propósito hasta confirmar que TIDAL entrega la canción completa a apps de terceros.

## 4. Ciclo de vida

Surco sigue un ciclo **iterativo e incremental**, con entregas cortas y dos canales:

- **Planear:** pedido del dueño → análisis de lo que se puede hacer → requisitos y restricciones (sección 1).
  Cuando la decisión pesa, se escribe un ADR.
- **Diseñar:** dónde va cada pieza, según la arquitectura modular (ADR 0001) y los patrones de la sección 2.
- **Construir:** cambios pequeños, con un número de versión cada uno (2.0.72, 2.0.73, 2.0.74).
- **Verificar:** revisión automática (`revisar.ps1`: formato, ktlint, Detekt, pruebas) y compilación firmada
  (`compilar_exp.ps1`, que comprueba la huella de la firma y del motor).
- **Validar:** emulador y luego el teléfono del dueño.
- **Entregar:**
    - **Surco Exp** (experimental) recibe cada cambio.
    - **Surco** (estable) solo cuando el dueño lo pide.
    - Cada APK sale firmado con la clave del proyecto, en un pre-release `-instalar`.
- **Mantener:** las fallas encontradas vuelven al inicio del ciclo, como el título que abría al artista o la
  pronunciación que no se había probado.

Del modelo en V se toma la idea de que cada nivel de especificación tiene su prueba:

- requisito → validación en la app;
- diseño → pruebas de componentes y ViewModel;
- código → pruebas unitarias y análisis estático.

De los métodos ágiles se toman las iteraciones cortas y la retroalimentación continua del dueño.

## 5. Riesgos abiertos

| Riesgo | Efecto | Qué se hace |
|--------|--------|-------------|
| TIDAL podría dar solo muestras de 30 s a apps de terceros | El apartado no serviría para escuchar completo | La app lo dice en pantalla ("Solo muestra de 30 s") en vez de fingir. Se valida con una cuenta con suscripción |
| `surco://tidal-login` debe estar registrada en el portal de TIDAL | Sin eso, el inicio de sesión no regresa a la app | Paso pendiente del dueño en developer.tidal.com |
| El SDK de TIDAL se hizo para un Media3 más viejo | Podría fallar al reproducir | `SdkTidalTest` en el emulador; repetirlo al subir Media3 |
| LyricsPlus es un servicio de la comunidad | Puede caerse (uno de sus dos servidores ya da 502) | Va detrás de LRCLIB por defecto y su falla no bloquea la letra |
