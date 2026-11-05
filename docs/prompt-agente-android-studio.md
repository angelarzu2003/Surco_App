# Prompt para el agente de Android Studio

> **Histórico (versión 1.0.0).** Las versiones, la clave de firma y el proceso de publicación cambiaron desde entonces
> (ADR 0027 y 0028). Para el estado actual usa [guia-completa.md](guia-completa.md).

Copia todo lo que está debajo de la línea y pégalo en el agente.

---

Eres el agente de este proyecto en Android Studio. Vas a terminar lo que falta de **Sonora**, una app de música para
Android que ya está hecha y probada. Tu trabajo es **cerrar, firmar, compilar y verificar**, no rediseñar. Lee todo antes
de tocar nada.

## 0. Reglas que no se rompen

1. **No cambies versiones** de AGP, Gradle, Kotlin, Compose, Hilt, Room, Media3 ni de nada en
   `gradle/libs.versions.toml` o `gradle/wrapper/gradle-wrapper.properties`. Todo está alineado y verificado. Si una
   advertencia sugiere actualizar algo, ignórala. Si Android Studio ofrece "Upgrade Gradle wrapper" o el *AGP Upgrade
   Assistant*, responde **no**. `gradle-wrapper.properties` debe quedar en `gradle-9.6.0-bin.zip` con
   `distributionSha256Sum=bbaeb2fe…` (la suma oficial): si la ves cambiada o sin esa línea, avisa al usuario.
2. **No apagues la verificación de dependencias** (`gradle/verification-metadata.xml`): nada de
   `--dependency-verification=off` ni de borrar el archivo. Si agregas una dependencia (solo en la sección 6), regenera
   las sumas con `.\gradlew.bat --write-verification-metadata sha256 help <tareas que la usan>` y revisa el diff.
3. **No bajes la calidad para que compile.** No agregues `@Suppress`, baselines de detekt/lint, `abortOnError = false`,
   `isMinifyEnabled = false` ni `ignoreFailures`. Si algo falla, arregla la causa.
4. **Secretos.** Nunca escribas contraseñas, claves de API ni rutas de llaves en código Kotlin, en `build.gradle.kts`, en
   el chat ni en commits. Solo van en `keystore.properties` y `secrets.properties` (ambos en `.gitignore`). No muestres su
   contenido. Las contraseñas de la llave las escribe **el usuario**, no tú.
5. **No cambies** `applicationId` (`dev.angel.sonora`), `versionCode`/`versionName` (100 / 1.0.0), el cifrado (Tink,
   SQLCipher, Keystore), la verificación de integridad (`core/security`) ni el bloqueo del motor Rust por variante.
6. **No ejecutes `connectedCheck` ni `connectedAndroidTest` de `:app`** en un teléfono con datos reales: al terminar
   desinstalan la app y borran su biblioteca, ajustes y descargas.
7. **No hagas `adb uninstall dev.angel.sonora`** sin avisar al usuario y esperar su "sí": borra todos sus datos.
8. Si dudas entre dos caminos, **pregunta**. Al terminar cada sección, di qué hiciste y qué salió en la verificación.
9. Habla con el usuario **en español**.

## 1. Qué es el proyecto (contexto)

- Ruta: `F:\App_Musica` (Windows 11). Abre esta carpeta, la que tiene `settings.gradle.kts`.
- Herramientas: AGP 9.4.1, Gradle 9.6, Kotlin 2.4.21 (integrado en AGP), Compose (BOM 2026.09.00), Hilt, Room +
  SQLCipher, DataStore cifrado con Tink, Media3 1.11.1, OkHttp. minSdk 26, ABIs `arm64-v8a` (teléfono) y `x86_64`
  (emulador).
- Módulos: `app`, `core/{domain,data,database,security,ui,testing}`, `engine/{playback,streaming,youtube,
  audio-analysis,recommender}`, `feature/{home,library,search,player,settings,...}`, `baselineprofile`, `build-logic`
  (plugins de convención y firma).
- **Motor nativo en Rust** en `engine/audio-analysis/rust` (Symphonia, Chromaprint, lofty, UniFFI). Gradle lo compila
  solo con `cargo ndk` (tareas `cargoBuildAndroid<Variante>`). Requiere en la misma PC: `cargo` en el PATH o en
  `%USERPROFILE%\.cargo\bin`, los targets `aarch64-linux-android` y `x86_64-linux-android`, `cargo-ndk`, y el NDK de la
  versión de `gradle/libs.versions.toml` (hoy `30.0.16248370`; SDK Manager → SDK Tools → NDK (Side by side), con
  "Show Package Details"). Si falta algo, instálalo con
  `rustup target add aarch64-linux-android x86_64-linux-android` y `cargo install cargo-ndk`; no toques el código Rust.
- JDK: usa el de Android Studio. En la terminal de Android Studio (PowerShell):
  `$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'`.
- Documentación: `README.md` (cómo compilar), `docs/adr/0001…0013` (decisiones), `tools/baseline-profile.md`,
  `docs/security/mobsf-1.0.0.md`. Léelos si necesitas contexto antes de cambiar algo.
- Archivos fuera de git, ya presentes en la PC:
  - `secrets.properties`: claves de AcoustID y Last.fm que se compilan dentro de la app. **No lo borres ni lo edites.**
  - `local.properties`: ruta del SDK, la crea Android Studio.
- Basura que se puede borrar: `hs_err_pid*.log` y `replay_pid*.log` en la raíz (logs de un fallo viejo de la JVM).

## 2. La verificación completa ("puerta de calidad")

Ejecuta esto en la terminal de Android Studio desde `F:\App_Musica` al empezar (para saber de dónde partes) y **después
de cada cambio**:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat ktlintCheck detekt testDebugUnitTest :app:lintDebug :app:assembleDebug :app:assembleRelease --max-workers=2
```

Debe terminar en `BUILD SUCCESSFUL` con **233 pruebas de Kotlin y 0 fallos**. Notas:
- `--max-workers=2` es a propósito. Con más procesos, en Windows, Robolectric a veces falla con "Unable to load
  Robolectric native runtime library". Si ves ese error, es del entorno: repite con `--max-workers=2` y no cambies código.
- La primera vez tarda (compila Rust para dos ABIs): 8–12 minutos es normal.
- Si ktlint marca estilo, usa `.\gradlew.bat ktlintFormat` y vuelve a verificar.
- Reglas de detekt que suelen saltar: máximo 15 funciones por clase (TooManyFunctions), un archivo por declaración
  pública con el mismo nombre (MatchingDeclarationName), MagicNumber (usa constantes con nombre), ThrowsCount 2,
  ReturnCount 3. Arréglalas moviendo código, no suprimiéndolas.

Motor Rust (desde `engine\audio-analysis\rust`):

```powershell
cargo test --release
cargo clippy --release --all-targets -- -D warnings
cargo deny check
```

Deben pasar 23 pruebas sin advertencias. `cargo deny` tiene dos excepciones razonadas en `deny.toml`
(RUSTSEC-2026-0374 basic-toml, RUSTSEC-2024-0436 paste): no agregues otras sin explicarlas.

Si `Gradle sync` dice "Dependency verification failed" por un archivo **que no es** `*-sources.jar`, `*-javadoc.jar` ni
`gradle-*-src.zip`, detente y avisa al usuario. No regeneres sumas a ciegas: puede ser un archivo alterado.

## 3. Firma de la app (lo principal)

Hoy `keystore.properties` no existe, así que `assembleRelease` sale **sin firmar** y Android no lo instala. El proyecto
ya está preparado: `build-logic/convention/src/main/kotlin/dev/angel/sonora/buildlogic/ReleaseSigning.kt` lee
`keystore.properties` y, si existe, firma el release y mete la huella SHA-256 del certificado en
`BuildConfig.RELEASE_CERT_SHA256`. Con esa huella, la app detecta si alguien la vuelve a firmar con otra llave y apaga
sus credenciales (ADR 0011). **No cambies ese mecanismo; solo úsalo.**

### 3.1 Crear la llave (la hace el usuario; tú lo guías)

1. Pide al usuario que abra **Build → Generate Signed App Bundle or APK… → APK → Next → Create new…** y llene:
   - **Key store path:** fuera del proyecto, p. ej. `C:\Users\<usuario>\sonora-release.jks`. Nunca dentro de
     `F:\App_Musica`.
   - **Password:** fuerte, que el usuario anote.
   - **Alias:** `sonora`.
   - **Key password:** puede ser la misma.
   - **Validity (years):** 30.
   - **Certificate:** al menos *First and Last Name*.
2. Que pulse **OK** y luego **Cancel** en el asistente: la llave ya queda creada. La firma la hará Gradle en el paso 3.2
   para que también se incluya la huella.
3. Alternativa por terminal (solo si el usuario la prefiere; **él** teclea las contraseñas cuando se las pida):
   ```powershell
   & 'C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe' -J-Duser.language=en -genkeypair -v `
     -keystore "$env:USERPROFILE\sonora-release.jks" -alias sonora -keyalg RSA -keysize 4096 -validity 10950
   ```
   `-J-Duser.language=en` es necesario: con el idioma del sistema en español, keytool de esta JBR puede fallar.

### 3.2 Conectar la llave al proyecto

1. Copia `keystore.properties.example` como `keystore.properties` en `F:\App_Musica`.
2. Pide al usuario que **él** escriba sus datos (usa `/` en la ruta):
   ```properties
   storeFile=C:/Users/<usuario>/sonora-release.jks
   storePassword=<su contraseña>
   keyAlias=sonora
   keyPassword=<su contraseña>
   ```
3. Confirma que git lo ignora: `git check-ignore -v keystore.properties` debe responder con una línea de `.gitignore`.
   Si no responde, **detente** y avísale.

### 3.3 Compilar y verificar la firma

```powershell
.\gradlew.bat :app:assembleRelease --max-workers=2
$apk = 'app\build\outputs\apk\release\app-release.apk'
$sdk = (Get-Content local.properties | Select-String '^sdk.dir=').ToString().Split('=')[1].Replace('\\','\').Replace('\:',':')
$bt = Get-ChildItem "$sdk\build-tools" | Sort-Object Name | Select-Object -Last 1
& "$($bt.FullName)\apksigner.bat" verify --print-certs -v $apk
Select-String -Path 'app\build\generated\source\buildConfig\release\dev\angel\sonora\BuildConfig.java' -Pattern 'RELEASE_CERT_SHA256'
```

Comprueba las tres cosas y repórtalas:
- `Verified using v2 scheme (APK Signature Scheme v2): true` (o v3).
- El `SHA-256 digest` del certificado que imprime apksigner **es igual** (sin `:` y en minúsculas) al valor de
  `RELEASE_CERT_SHA256` en `BuildConfig.java`. Si difieren o el valor está vacío, la firma no se conectó: revisa
  `keystore.properties` (ruta con `/`, alias `sonora`) y vuelve a compilar.
- El certificado **no** es `CN=Android Debug`.
- Tamaño esperado del APK: unos 17 MB.

### 3.4 Instalar el release en el teléfono

- Si el teléfono tiene instalada la versión **debug** (firmada con otra llave), Android rechazará la actualización con
  `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. Para pasar a release hay que desinstalar, y **eso borra los datos**. Explícaselo
  al usuario y espera su "sí" antes de desinstalar.
- `adb install -r app\build\outputs\apk\release\app-release.apk`.
- Abre la app y confirma que arranca, que reproduce una canción local y que Ajustes → Fuentes en línea muestra AcoustID
  y Last.fm como "Incluida en Sonora". Si aparecen como no incluidas, `secrets.properties` no se leyó.

### 3.5 Respaldo (díselo al usuario)

Que guarde el `.jks` y la contraseña **fuera de la PC** (USB o nube). Sin ellos no se puede actualizar la app instalada:
habría que desinstalarla y perder los datos. No subas la llave ni `keystore.properties` a ningún lado.

## 4. Pruebas en teléfono real (guía al usuario; no se pueden hacer en el emulador)

Haz una lista de verificación y ve marcando con el usuario:

1. **Arranque en frío < 1 s.** Con la variante `benchmark` sigue "Medir el arranque en frío" de
   `tools/baseline-profile.md` (instala los APK a mano con `adb install`, **no** con `connectedCheck`). Reporta
   `timeToInitialDisplayMs` con y sin perfil.
2. **Offload de audio:** Ajustes → Calidad de audio → "Ahorro de batería al escuchar". Se pausa solo si el
   ecualizador o la normalización están encendidos (la app lo dice: "En pausa…"); apágalos para probar. Reproduce con la
   pantalla apagada 5 minutos y confirma que no se corta. Si el teléfono no lo admite, no es un error.
3. **LDAC / Hi-Res por Bluetooth:** Android elige el códec, la app no puede forzarlo. Con audífonos LDAC: Opciones de
   desarrollador → Códec de audio Bluetooth → LDAC y "Optimizado para calidad de audio (990 kbps)". Reproduce un FLAC
   Hi-Res, toca la etiqueta de calidad en el reproductor y confirma que la hoja muestra el archivo y la salida
   Bluetooth. Solo verificar; no cambies código de audio.
4. **Android Auto:** con la app *Desktop Head Unit* (SDK Manager → SDK Tools → Android Auto Desktop Head Unit) o en un
   auto: revisa Para ti, Tus mixes, Volver a escuchar, Me gusta, Descargas, Listas, Canciones, la búsqueda y
   "pon … en Sonora" por voz.
5. **Corregir etiquetas** (menú ⋮ de una canción del teléfono): con una canción real debe proponer coincidencias.
   Aplicar pide permiso al sistema para modificar el archivo.
6. **Visualizador:** botón de barras en el reproductor; pide el permiso de audio una vez.

Anota lo que falle, con pasos para reproducirlo y una captura. Arregla solo lo que esté claramente roto; si el arreglo
toca audio, cifrado o seguridad, primero explícale al usuario qué cambiarías.

## 5. Regenerar el Baseline Profile (después de la firma)

Las pantallas nuevas (modo coche, corregir etiquetas, paletas) no están en el perfil. Sigue
`tools/baseline-profile.md` → "Regenerar", en un teléfono o emulador con Android 13+, instalando a mano. Después:
1. Revisa que el nuevo `app/src/main/baseline-prof.txt` tenga varias miles de líneas que empiecen con `L` o `HSPL`
   y nombres reales como `Ldev/angel/sonora/...` (no nombres ofuscados de una letra).
2. Corre la puerta de calidad de la sección 2.
3. Mide otra vez el arranque y reporta antes y después.

## 6. Opcional: solo si el usuario lo pide explícitamente

No empieces esto por tu cuenta.

- **Paging 3** en la lista de Canciones de la biblioteca (solo ayuda con bibliotecas de más de unas 20 000 canciones).
  Usa la versión de Room Paging que coincida con la de Room del catálogo, agrega el DAO con `PagingSource`, manten el
  orden y los filtros actuales (A–Z, Hi-Res), y agrega pruebas. Regenera las sumas de verificación (regla 0.2).
- **Roborazzi** (pruebas de capturas de pantalla con Robolectric) para Inicio, Reproductor, Ajustes y las paletas
  pastel en claro, oscuro y Rosa. Las imágenes de referencia van en git; documenta en el README cómo grabarlas y
  compararlas.

En ambos casos, al final: puerta de calidad verde, y una nota en `docs/adr/` con lo que se decidió.

## 7. Guardar en git (al final, con permiso del usuario)

Todavía no hay ningún commit. Cuando el usuario lo pida:
1. `git status` y revisa que **no** aparezcan `keystore.properties`, `secrets.properties`, `local.properties`, `*.jks`,
   `*.keystore`, carpetas `build/`, `.gradle/`, `target/` ni `hs_err_pid*.log`. Si aparece alguno, detente.
2. Haz un primer commit con todo el proyecto: "Sonora 1.0.0".
3. No hagas `push` a ningún remoto si el usuario no te lo pide.

## 8. Cómo reportar al final

Un resumen corto en español con:
- La puerta de calidad: número de pruebas, fallos, y si ktlint/detekt/lint/clippy/cargo deny pasaron.
- La firma: esquema verificado, huella del certificado (los primeros 8 caracteres) y si coincide con `BuildConfig`.
- Ruta y tamaño del APK firmado.
- Qué se probó en el teléfono, qué funcionó y qué no.
- Archivos que cambiaste, y por qué.
- Lo que quedó pendiente.
