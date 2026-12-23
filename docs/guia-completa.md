# Guía completa de Sonora

Todo lo necesario para retomar el proyecto en cualquier PC: qué es, cómo está armado, cómo se compila, se firma, se
prueba y se publica, qué archivos viven fuera de git y en qué estado quedó. Estado al 3 de noviembre de 2026.

Lectura complementaria: [README](../README.md) (funciones y comandos), [docs/adr](adr) (por qué se decidió cada
cosa, 0001 a 0028), [docs/rendimiento.md](rendimiento.md) y [tools/baseline-profile.md](../tools/baseline-profile.md).

---

## 1. Qué es

Sonora es una app de música para Android (paquete `dev.angel.sonora`, Android 8.0+ / minSdk 26, targetSdk 37) estilo
YouTube Music: biblioteca local cifrada, streaming con varias fuentes y cadena de respaldo, videos de YouTube, audio
Hi-Res, letras, recomendador propio en el teléfono (motor en Rust), Automix, Android Auto, widgets, español e inglés.
La lista completa de funciones está en el README, sección "Qué hace hoy".

| Dónde | Qué |
| --- | --- |
| `github.com/angelarzu2003/sonara-app-mussic` (privado) | Código. Rama de trabajo `mejoras-1-8` (PR #1 hacia `main`). |
| `github.com/angelarzu2003/sonora-releases` (público) | Solo APKs y notas. La app consulta aquí si hay versión nueva. También la política de fuentes (`source-policy.json`). |

### Versiones

| Versión | Qué trajo |
| --- | --- |
| 1.0.0 – 1.7.1 | Fases 1 a 7 del plan, videos completos (1.6), aviso de versión nueva (1.7). Firmadas con la **clave vieja** (`ef5c6a4f…c3bc88`). |
| 1.8.0 | Recomendaciones en línea, Modo Eco, carpetas, datos a prueba de fallas del Keystore, descargas que continúan. Todo esto llegó a los teléfonos con la 1.8.1. |
| 1.8.1 | **Clave de firma nueva** (`20546b8c…31d8`, ADR 0027). Paso manual una vez: respaldo → desinstalar → instalar. |
| 1.8.2 | Descargas de actualización con internet lento, reproductor cerrado a otras apps, Biblioteca abre en Canciones. |
| 1.8.3 | El botón Actualizar baja el APK enlazado en las notas y lo instala encima. |
| 1.8.4 – 1.8.5 | Actualizar con un toque (`PackageInstaller`, sin preguntas en Android 12+) y aviso "Sonora se actualizó". |
| **1.8.6** | Last.fm incluido (artistas parecidos). **Última publicada.** |
| 1.8.7 | En el código, **sin publicar**. Ver sección 9. |

---

## 2. Archivos que NO están en git

Ninguno de estos se sube a GitHub (ni público ni privado), ni se pega en chats o enlaces. `.gitignore` ya los excluye.

| Archivo | Para qué | Dónde va |
| --- | --- | --- |
| `sonora-release.jks` | Clave de firma de producción desde 1.8.1. **Sin ella no se puede actualizar la app instalada en ningún teléfono.** | Fuera del proyecto (p. ej. `C:\Users\<usuario>\CLAVE-SONORA\`). Copias en USB y nube privada. |
| `keystore.properties` | Ruta del `.jks`, alias `sonora` y contraseñas. Gradle firma el release con esto y mete la huella en `BuildConfig.RELEASE_CERT_SHA256` y en el motor nativo. | Raíz del proyecto. `storeFile` con `/` y la ruta real del `.jks` en esa PC. |
| `secrets.properties` | Claves que se compilan dentro de la app: `lastFmApiKey` (artistas parecidos) y `acoustIdClientKey` (Corregir etiquetas). | Raíz del proyecto. |
| `politica-fuentes.pk8` | Llave privada para firmar la política de fuentes (retirar un servidor o proveedor sin sacar APK, ADR 0024). | `%USERPROFILE%\.sonora\politica-fuentes.pk8`. |
| `firma-ml-dsa.pk8` y `firma-ml-dsa.pub` | Segunda firma, resistente a computadoras cuánticas (ADR 0044). Aún por crear. | `%USERPROFILE%\.sonora\`. |
| `huella.txt` | Huella SHA-256 de la clave de producción, para comparar. | Junto al `.jks`. |
| `local.properties` | Ruta del SDK de Android. La crea Android Studio. | Raíz del proyecto (propio de cada PC). |

Huella de producción: `20546b8c36d782935d4641b139a1e3da18115dbb9c8f116862956f361d7131d8`.

**La clave vieja (`ef5c6a4f…`) no se borra**, pero ya no se usa para firmar: un APK firmado con ella no se instala
encima de 1.8.x, y el propio botón Actualizar lo rechaza (`ApkTrust`).

---

## 3. Preparar una PC

Requisitos (las versiones están fijadas, **no actualizar** AGP, Gradle ni Kotlin aunque Android Studio lo ofrezca):

- Android Studio reciente (trae el JDK en `C:\Program Files\Android\Android Studio\jbr`).
- SDK de Android 37 y build-tools; NDK `30.0.16248370` (SDK Manager → SDK Tools → NDK Side by side, "Show Package Details").
- Rust estable con `rustup target add aarch64-linux-android x86_64-linux-android` y `cargo install cargo-ndk`.
- Git y Git Bash (para `tools/publicar.sh`). Python 3 (lo usa `publicar.sh`).
- Herramientas fijadas: AGP 9.4.1, Gradle 9.6.0 (con suma verificada en el wrapper), Kotlin 2.4.21, Compose BOM
  2026.09.00, Media3 1.11.1.

Gradle compila el motor Rust (`engine/audio-analysis/rust`) con cargo-ndk y genera los enlaces de UniFFI solo. La
primera compilación tarda 8–12 minutos.

**Si una PC no tiene NDK ni enlazador** (así se trabajó la 1.8.x en la laptop nueva): el motor se compila en WSL y
Gradle usa esos `.so` ya hechos. Los scripts y los `.so` están en la carpeta `herramientas` del paquete de migración
(ver su `LEEME`). En una PC con Rust y NDK no hace falta.

---

## 4. Compilar y verificar

Desde la raíz, en PowerShell:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:assembleDebug                         # APK de prueba
.\gradlew.bat ktlintCheck detekt testDebugUnitTest :app:lintDebug --max-workers=2   # puerta de calidad
.\gradlew.bat :app:assembleRelease                       # firmado con keystore.properties
cd engine\audio-analysis\rust; cargo test --release; cargo clippy --release --all-targets -- -D warnings; cargo deny check
```

- Resultado esperado: 434 pruebas de Kotlin y 23 de Rust, ktlint, detekt y lint sin errores.
- En Windows, `EncryptedSettingsTest` (2 pruebas) falla con "Unable to rename settings.enc.tmp": Windows no deja
  renombrar encima de un archivo abierto. En Linux (CI) pasa. No es un error de la app.
- Con más de 2 workers, Robolectric a veces falla al cargar su librería nativa en Windows: repetir con `--max-workers=2`.
- `ktlintFormat` corrige el estilo. Detekt no se silencia con `@Suppress` ni baselines: se arregla la causa.
- La verificación de dependencias (`gradle/verification-metadata.xml`) no se apaga. Al cambiar una versión:
  `.\gradlew.bat --write-verification-metadata sha256 help <tareas>` y revisar el diff.
- CI: `.github/workflows/ci.yml` (Rust, ktlint/detekt, pruebas, lint, gitleaks, osv-scanner, cargo audit/deny).

### Comprobar la firma de un APK

```powershell
python tools\comprobar_apk.py app\build\outputs\apk\release\app-release.apk <SDK>\build-tools\<versión> 20546b8c36d782935d4641b139a1e3da18115dbb9c8f116862956f361d7131d8 1.8.7 187
```

Debe decir `OK`. Si dice "firmado con otra clave" o "no lleva la huella de producción", **no se publica**:
`keystore.properties` apunta a otra clave o el motor se compiló sin ella.

---

## 5. Publicar una versión

**Regla:** cada cambio que llega a los teléfonos sale como un APK nuevo, firmado con CLAVE-SONORA y publicado en
sonora-releases.

1. Sube `versionCode` y `versionName` en `app/build.gradle.kts`.
2. Escribe las notas en un archivo (`notas.md`): solo las mejoras, en frases cortas, sin enlaces. Es lo que aparece en
   el cuadro de novedades de la app.
3. En Git Bash: `tools/publicar.sh notas.md`. El script:
   - compila el release,
   - comprueba firma, versión y huella del motor (`tools/comprobar_apk.py`) y se detiene si algo no cuadra,
   - sube el APK a un pre-release `vX.Y.Z-instalar` (borrador primero, público cuando el archivo está completo),
   - crea el Release `vX.Y.Z` como "último", **sin APK adjunto**, con `**Descargar:** [Sonora-X.Y.Z.apk](…)` en la primera
     línea, las notas, `<!-- solo-pagina -->` y los pasos para quien viene de la 1.7.1.
4. Opcional, desde la 1.8.7:
   - `ROLLOUT=10 tools/publicar.sh notas.md`: el aviso solo aparece en ~10 % de los teléfonos. Para ampliarlo, edita en
     GitHub el número de `<!-- rollout: 10 -->` en las notas.
   - `MINIMA=1.8.7 tools/publicar.sh notas.md`: quien tenga algo anterior no puede cerrar el cuadro. Solo para fallos
     graves o de seguridad.
5. Guarda una copia del APK fuera del proyecto y prueba Actualizar desde la versión anterior en un teléfono.

Por qué el Release principal no lleva APK: la 1.7.1 instala lo que venga adjunto al último Release, y Android lo
rechazaría por la clave distinta. Las 1.8.3+ toman el enlace de las notas (solo de este repositorio) y verifican la
firma antes de instalar.

El script usa las credenciales que git ya tiene guardadas (las del `git push`) y nunca imprime el token.

---

## 6. Arquitectura

Módulos de Gradle con plugins de convención (`build-logic`); las pantallas solo dependen del dominio y de la UI común.

| Módulo | Qué contiene |
| --- | --- |
| `:core:domain` | Modelos, interfaces de repositorios, configuración tipada, lógica pura. Sin Android. |
| `:core:security` | Tink (AES-256-GCM) con clave maestra en el Android Keystore; verificación de integridad y de firma. |
| `:core:database` | Room + SQLCipher: canciones (FTS4), listas, escuchas, Me gusta. Migraciones probadas. |
| `:core:data` | Escáner de MediaStore, repositorios, ajustes cifrados, respaldo. |
| `:core:ui` | Tema "vidrio líquido", componentes y textos compartidos (es/en). |
| `:core:testing` | Dobles de prueba. |
| `:engine:playback` | Servicio Media3, notificación, Android Auto, crossfade, caché, recuperación. |
| `:engine:streaming` | Audius, Jamendo, yt-dlp (Plan B), Piped (Plan C), cadena de respaldo, descargas. |
| `:engine:youtube` | Plan A con NewPipe Extractor (GPLv3), aislado. |
| `:engine:audio-analysis` | Motor Rust (Symphonia, RealFFT, Chromaprint, lofty, UniFFI): tempo, tonalidad, LUFS, huella, embeddings. |
| `:engine:recommender` | Señales, grupos de gusto, ranking con MMR y bandido, radio. |
| `:engine:video` | Desde 1.8.7: reproductor de video, fuentes, SponsorBlock, servicio de solo audio y descargas de video. |
| `:feature:*` | home, explore, library, downloads, search, playlists, player, settings, video. Cada una con sus textos. |
| `:app` | Actividad, navegación, Hilt, permisos, actualizaciones, reporte de cierres. |
| `:baselineprofile` | Generador del Baseline Profile y benchmarks de arranque y fluidez. |

Piezas que conviene conocer antes de tocar algo:

- **Cifrado y datos** (ADR 0004, 0024): base y ajustes cifrados; una falla pasajera del Keystore ya no borra datos.
  Respaldo en `Descargas/Sonora` que sobrevive a desinstalar (ADR 0026).
- **Fuentes** (ADR 0007, 0016, 0025): cadena con interruptores y puntaje; las respuestas de las fuentes se tratan como
  no confiables. YouTube y los proveedores que ya funcionan **no se modifican** sin comprobar que sigan funcionando.
- **Política de fuentes** (`tools/politica-fuentes`): JSON firmado con `politica-fuentes.pk8` y subido a sonora-releases.
- **Actualizaciones** (ADR 0022, 0027, 0028): `app/.../update/` (`GitHubUpdateNotice`, `UpdateNotes`, `ApkTrust`,
  `SelfInstaller`).
- **Firma y motor** (ADR 0011): la huella de la clave se compila en el motor Rust; con otra firma la app apaga sus
  credenciales y el motor se bloquea.

---

## 7. Calidad y pruebas

- Kotlin: dominio, base de datos real y migraciones, ajustes cifrados, cadena de respaldo, contratos de cada API,
  pinning, descargas, actualizaciones (formato de notas, rollout, mínima), reporte de cierres, ViewModels y pantallas
  Compose.
- Rust: sonoridad BS.1770, tempo, tonalidad, huella, etiquetas, k-means, MMR, decodificación.
- `connectedCheck` / `connectedAndroidTest` de `:app` desinstalan la app al terminar: **nunca** en un teléfono con datos
  reales.

---

## 8. Rendimiento

Detalle en [rendimiento.md](rendimiento.md). En resumen: en la 1.8.7 la fluidez mejora claramente (los tirones, p90,
bajan entre 23 % y 60 %). El arranque no tiene una comparación limpia: el emulador cambió de velocidad entre sesiones.

---

## 9. Estado de la 1.8.7 (sin publicar)

Está en el código (`versionCode 187`), compila, y la variante benchmark se probó en el emulador. Trae:

- **Reporte de cierres sin terceros:** si la app se cierra por un error, al abrirla de nuevo pregunta si se quiere
  compartir el reporte (versión, Android, modelo, traza). No se envía nada sin que el usuario elija a dónde.
- **Publicación gradual y versión mínima:** marcas `rollout` y `minima` en las notas (sección 5).
- **Videos en su propio motor:** `:engine:video` tiene reproductor, servicio y descargas; `:feature:video` solo las
  pantallas. Misma funcionalidad. Al actualizar se pierden las descargas de video **en curso**, porque cambió el
  nombre de su tarea de fondo; las ya terminadas se conservan.
- **Textos por módulo:** 431 textos pasaron de `:core:ui` a la pantalla que los usa; se quitaron 3 sin uso.
- **Fluidez:** Baseline Profile regenerado con más pantallas; filas de canciones sin capa gráfica extra.
- **Documentación:** README, ADR 0028, este documento y `rendimiento.md`. `tools/publicar.sh` sigue el proceso actual.

Pendiente antes de publicarla:

1. Medir el arranque 1.8.6 contra 1.8.7 en la misma sesión (ver rendimiento.md) o en un teléfono real.
2. Probar a mano los videos: reproducir, solo audio con la pantalla apagada, descargar uno completo y abrirlo.
3. Probar el reporte de cierres y el cuadro de actualización (con `minima`, el cuadro no debe cerrarse).
4. Subir el código a `mejoras-1-8` y confirmar que el CI del PR #1 pasa.
5. Publicar con `tools/publicar.sh` (recomendado: `ROLLOUT=20` la primera vez, para estrenar la publicación gradual).

---

## 10. Problemas conocidos y soluciones

| Síntoma | Causa | Qué hacer |
| --- | --- | --- |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | El APK está firmado con otra clave (debug o la vieja). | Firmar con CLAVE-SONORA. Desinstalar borra los datos: solo con respaldo. |
| La app dice que Last.fm/AcoustID no vienen incluidos | No se leyó `secrets.properties`. | Revisar que esté en la raíz con `lastFmApiKey=` y `acoustIdClientKey=`. |
| "Dependency verification failed" | Una dependencia cambió de suma. | Si no es un `-sources.jar`/`-javadoc.jar`, detenerse: puede ser un archivo alterado. |
| Falla `EncryptedSettingsTest` en Windows | Renombrar archivos abiertos en Windows. | Ignorar en Windows; en CI pasa. |
| Benchmark con `StaleObjectException` | La pantalla se recompone mientras UiAutomator la recorre. | Ya resuelto en `SonoraJourney.kt` (busca de nuevo y reintenta). |
| El emulador se cae a media medición | Emulador con poca memoria o muchas horas encendido. | Reiniciarlo antes de medir. |
| Android Studio ofrece actualizar Gradle o AGP | — | Responder que no. |
