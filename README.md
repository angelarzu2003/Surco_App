<div align="center">

<img src="docs/img/logo.svg" alt="Logo de Surco" width="140">

# Surco

**Tu música del teléfono y la música en línea, en un solo reproductor.**

Recomendaciones calculadas en tu teléfono · Audio Hi-Res · Letras sincronizadas · Sin conexión

![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-141414?style=for-the-badge&logo=android&logoColor=F2EDE4)
![Kotlin](https://img.shields.io/badge/Kotlin-Compose-141414?style=for-the-badge&logo=kotlin&logoColor=F2EDE4)
![Rust](https://img.shields.io/badge/Rust-motor_de_audio-141414?style=for-the-badge&logo=rust&logoColor=F2EDE4)
![Idiomas](https://img.shields.io/badge/Idiomas-ES_·_EN-141414?style=for-the-badge)

[![Descargar APK](https://img.shields.io/badge/⬇_DESCARGAR_APK-Surco_2.0.89-FF5A1F?style=for-the-badge&labelColor=FF5A1F)](https://github.com/angelarzu2003/sonora-releases/releases/download/v2.0.89-instalar/Surco-2.0.89.apk)

[Novedades](https://github.com/angelarzu2003/sonora-releases/releases/latest) ·
[Capturas](#-capturas) ·
[Funcionalidades](#-funcionalidades-clave) ·
[Tecnologías](#-tecnologías) ·
[Compilar](#compilar-y-probar) ·
[Documentación](#-documentación)

</div>

---

## 📥 Descargar e instalar

| Versión | Enlace |
| --- | --- |
| **Estable 2.0.89** | [⬇ Descargar el APK](https://github.com/angelarzu2003/sonora-releases/releases/download/v2.0.89-instalar/Surco-2.0.89.apk) |
| La más reciente | [Ver novedades y enlace](https://github.com/angelarzu2003/sonora-releases/releases/latest) |
| Anteriores | [Todas las versiones](https://github.com/angelarzu2003/sonora-releases/releases) |

1. Descarga el APK en tu teléfono (Android 8.0 o superior).
2. Ábrelo y, si Android lo pide, permite instalar apps desde tu navegador.
3. Abre Surco y elige tus carpetas de música. Después, la propia app avisa cuando hay una versión nueva.

## 📱 Capturas

<table>
  <tr>
    <td align="center" width="25%"><img src="docs/img/capturas/inicio.jpg" alt="Inicio con Selecciones rápidas y mixes" width="200"><br><b>Inicio</b><br><sub>Selecciones rápidas y mixes según lo que escuchas</sub></td>
    <td align="center" width="25%"><img src="docs/img/capturas/reproductor.jpg" alt="Reproductor con la carátula en grande" width="200"><br><b>Reproductor</b><br><sub>Carátula, Me gusta, descarga, calidad, transmitir y modo coche</sub></td>
    <td align="center" width="25%"><img src="docs/img/capturas/letra.jpg" alt="Letra sincronizada" width="200"><br><b>Letras</b><br><sub>Sincronizadas, con traducción y para compartir</sub></td>
    <td align="center" width="25%"><img src="docs/img/capturas/calidad.jpg" alt="Opciones de calidad de una canción" width="200"><br><b>Opciones de calidad</b><br><sub>Cada formato con su tamaño, para escuchar o descargar</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/img/capturas/artista.jpg" alt="Página de artista" width="200"><br><b>Artistas</b><br><sub>Foto, álbumes y canciones del artista oficial</sub></td>
    <td align="center"><img src="docs/img/capturas/explorar.jpg" alt="Explorar por géneros y ánimos" width="200"><br><b>Explorar</b><br><sub>Géneros, ánimos y tendencias</sub></td>
    <td align="center"><img src="docs/img/capturas/ecualizador.jpg" alt="Ecualizador de 10 bandas" width="200"><br><b>Ecualizador</b><br><sub>10 bandas, preamplificación y preajustes</sub></td>
    <td align="center"><img src="docs/img/capturas/ia.jpg" alt="Elección del algoritmo de recomendación" width="200"><br><b>IA en el teléfono</b><br><sub>Recomendaciones sin que tu historial salga del teléfono</sub></td>
  </tr>
</table>

## 🎧 Sobre el proyecto

**Surco** es una app de música para Android. Reúne la música guardada en el teléfono y la música en
línea, y aprende de lo que escuchas sin sacar tu historial del teléfono para calcular las recomendaciones.

| Ficha | |
| --- | --- |
| **Plataforma** | Android 8.0 o superior (minSdk 26, targetSdk 37) |
| **Lenguajes** | Kotlin (app) y Rust (análisis de audio) |
| **Interfaz** | Jetpack Compose, en español e inglés |
| **Arquitectura** | Modular: `core`, `engine`, `feature` y `app` ([decisiones](docs/adr)) |
| **Ramas** | `surco-2.0` (estable) y `experimental/ui` (pruebas, se instala aparte como "Surco Exp") |

> [!NOTE]
> El paquete conserva el nombre `dev.angel.sonora` para no perder las actualizaciones ni los datos de quien ya la tiene.

## ✨ Funcionalidades clave

| | |
| --- | --- |
| 📚 **Biblioteca local** | Canciones, álbumes, artistas, géneros, carpetas y listas propias, con búsqueda instantánea. |
| 🌐 **Música en línea** | YouTube, Audius y Jamendo. Si una vía falla, pasa a la siguiente, incluso a mitad de una canción. |
| 📴 **Sin conexión** | Lo descargado aparece en la biblioteca y suena sin red; se maneja en Biblioteca → Descargas. |
| 🔊 **Sonido** | Hi-Res, ecualizador de 10 bandas, volumen parejo, crossfade y Automix por tempo y tonalidad. |
| 🧭 **Recomendaciones** | Inicio personalizado, mixes, radio y estados de ánimo según lo que escuchas. |
| 🤖 **IA opcional** | Modelo ligero (~645 MB) o completo (~1.29 GB) que corre en el teléfono y ordena las recomendaciones y propone música nueva. |
| 🚫 **Filtro de música hecha con IA** | Deja fuera de las recomendaciones las canciones y artistas identificados como tales. |
| 🎤 **Letras** | Sincronizadas, con karaoke y traducción. |
| 🎬 **Videos** | De YouTube, en su pestaña: recomendaciones según lo que buscas, el video en chiquito mientras ves otra cosa, salto de patrocinios y descarga. |
| 📺 **Transmisión** | A TV y Xbox por la red local (DLNA), además de Android Auto y modo coche. |
| 🗂️ **Orden** | Carátulas, etiquetas y nombres de canciones que se pueden corregir. |
| 🏆 **Tu resumen** | Del mes o del año, para compartir como imagen. |

## 🧱 Tecnologías

```mermaid
flowchart LR
    APP[app] --> FEATURE[feature: pantallas]
    APP --> ENGINE[engine: reproducción, streaming, IA]
    FEATURE --> CORE[core: dominio, datos, seguridad, UI]
    ENGINE --> CORE
    ENGINE --> RUST[Motor en Rust]
```

| Área | Herramientas |
| --- | --- |
| **Interfaz** | Jetpack Compose, Material 3, Coil |
| **Reproducción** | Media3 (ExoPlayer y sesión multimedia) |
| **Datos** | Room con SQLCipher, DataStore, Tink y Android Keystore |
| **Inyección y tareas** | Hilt, WorkManager, corrutinas |
| **Red** | OkHttp, NewPipe Extractor |
| **Análisis de audio** | Rust (Symphonia, RealFFT) enlazado con UniFFI |
| **IA** | LiteRT |
| **Calidad** | JUnit, Robolectric, ktlint, Detekt, Android Lint, Clippy y GitHub Actions |

## 🔒 Privacidad y seguridad

- La base de datos y los ajustes se guardan **cifrados**. Las descargas se pueden cifrar también.
- Cada versión se **firma** y la app comprueba su firma al arrancar.
- Claves y contraseñas se quedan **fuera del repositorio**.

> [!IMPORTANT]
> La carpeta Surco, que conserva tus datos al reinstalar, **no va cifrada**. Su historial se puede dejar fuera desde
> Ajustes ([ADR 0034](docs/adr/0034-historial-fuera-de-la-carpeta-surco.md)).

## 📖 Documentación

| Documento | Para qué |
| --- | --- |
| [Guía completa](docs/guia-completa.md) | Retomar el proyecto en otra PC, firmar y publicar |
| [Decisiones de arquitectura](docs/adr) | Por qué se hizo cada cosa |
| [Rendimiento](docs/rendimiento.md) | Arranque y fluidez de cada versión |
| [Módulos](#módulos) | Qué contiene cada parte del código |
| [Todas las funciones](#qué-hace-hoy) | El detalle, por tema |

---

## Compilar y probar

Requisitos: Android Studio (trae el JDK), el SDK de Android 37 y, para el motor nativo, Rust estable con los
targets de Android, [cargo-ndk](https://github.com/bbqsrc/cargo-ndk) y el NDK que fija `gradle/libs.versions.toml`.
`local.properties` apunta al SDK; Gradle compila el crate y genera los enlaces solo.

```powershell
rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk
sdkmanager "ndk;30.0.16248370"
```

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
.\gradlew.bat :app:assembleDebug          # APK en app/build/outputs/apk/debug
.\gradlew.bat testDebugUnitTest           # pruebas unitarias, Robolectric (SQLite real) y Compose
.\gradlew.bat ktlintCheck detekt          # estilo y malos patrones (ktlintFormat corrige el estilo)
.\gradlew.bat :app:lintDebug              # Android Lint en todos los módulos, con revisiones de seguridad
.\gradlew.bat :core:database:connectedDebugAndroidTest   # con un teléfono o emulador conectado
cd engine\audio-analysis\rust; cargo test --release; cargo clippy --all-targets   # motor nativo
```

Por defecto se empaquetan las ABIs arm64-v8a (teléfono) y x86_64 (emulador); `-Psonora.abis=arm64-v8a` deja solo
una.

### Abrir en Android Studio

1. **File → Open** y elige esta carpeta (la que tiene `settings.gradle.kts`). Android Studio crea `local.properties`
   con la ruta del SDK y sincroniza Gradle.
2. Instala el NDK que pide `gradle/libs.versions.toml` (**SDK Manager → SDK Tools → NDK**) y, en la misma PC, Rust con
   los targets de Android y cargo-ndk (comandos de arriba). Gradle busca `cargo` en el PATH o en `~/.cargo/bin`.
3. Ejecuta la configuración `app` (variante `debug`). Para la versión de producción: **Build → Generate Signed App
   Bundle / APK** o, con `keystore.properties`, `assembleRelease` (ver abajo).

### Versión firmada

Copia `keystore.properties.example` como `keystore.properties` (no se sube a git) con la ruta y contraseñas de tu
llave. `.\gradlew.bat :app:assembleRelease` deja `app/build/outputs/apk/release/app-release.apk` firmado, y la huella
de esa llave activa la verificación de firma y el bloqueo del motor (ADR 0011). Guarda una copia de la llave fuera de
la PC: sin ella no se puede actualizar la app instalada.

### Publicar una versión

Las versiones salen en [sonora-releases](https://github.com/angelarzu2003/sonora-releases) (ADR 0027). Todo esto lo
hace `tools/publicar.sh notas.md` desde Git Bash (`ROLLOUT=10` y `MINIMA=1.8.7` delante agregan las marcas del paso
4). Comprueba la firma y el motor antes de subir nada.

Token: define `SURCO_PUBLISH_TOKEN` con un token detallado ("fine-grained") limitado al repositorio
`angelarzu2003/sonora-releases` y con permiso "Contents: Read and write"
(`SURCO_PUBLISH_TOKEN=github_pat_... tools/publicar.sh notas.md`). Sin ella, el script usa las credenciales de
`git push`, que sirven para todos tus repositorios. El token nunca se imprime ni se guarda.

A mano:

1. Sube `versionCode` y `versionName` en `app/build.gradle.kts` y compila el release con la clave de siempre (huella
   `20546b8c…31d8`). Otra clave haría que Android rechace la actualización.
2. Crea el pre-release `vX.Y.Z-instalar` con el APK adjunto.
3. Crea el Release `vX.Y.Z` **sin APK adjunto**. La primera línea de sus notas es
   `**Descargar:** [Sonora-X.Y.Z.apk](enlace al APK del paso 2)`. Lo que va antes de `<!-- solo-pagina -->` aparece en el
   cuadro de novedades de la app, y lo que va después, solo en la página.
   Cambia también la versión y el enlace "Descargar APK" al inicio de este README.
4. Opcional, después de `<!-- solo-pagina -->`:
   - `<!-- rollout: 10 -->` la muestra solo a un 10 % de los teléfonos (cada teléfono tiene un número fijo del 0 al 99).
     Si llegan reportes de cierres, se corrige antes de que les llegue a todos. Para abrirla a más teléfonos, edita el
     número en las notas; no hace falta otra versión.
   - `<!-- minima: 1.8.7 -->` vuelve obligatoria la actualización para quien tenga una versión anterior: el cuadro no
     se puede cerrar, y la versión le llega aunque haya publicación gradual. Es para fallos graves o de seguridad.

Ambas marcas funcionan desde la 1.8.7. Las versiones anteriores las ignoran y ven el Release de inmediato.

### Claves incluidas

`secrets.properties` (no se sube a git; ver `secrets.properties.example`) lleva las claves que se compilan dentro de la
app: `acoustIdClientKey` (la clave de **aplicación** de AcoustID para "Corregir etiquetas", no la de usuario).
Sin ese archivo la app compila igual y pide la clave en Ajustes → Fuentes en línea.

Las dependencias se verifican con SHA-256 (`gradle/verification-metadata.xml`). Al cambiar una versión en
`gradle/libs.versions.toml`, regenera los checksums con `.\gradlew.bat --write-verification-metadata sha256 help`
seguido de las tareas que la usan (o las del CI). Si cambia **AGP** en Windows, agrega también a mano la suma de
`aapt2-<versión>-linux.jar`: Gradle solo anota el archivo del sistema donde corre, y el CI es Linux. Google la publica en
`https://dl.google.com/dl/android/maven2/com/android/tools/build/aapt2/<versión>/aapt2-<versión>-linux.jar.sha256`.

## Módulos

| Módulo | Qué contiene |
| --- | --- |
| `:core:domain` | Modelos, interfaces de repositorios, configuración tipada y lógica pura (posición fraccional, calidad de audio). Sin Android. |
| `:core:security` | Cifrado con Tink (AES-256-GCM) y clave maestra en el Android Keystore. |
| `:core:database` | Room cifrado con SQLCipher: canciones (+ índice FTS4), listas, escuchas y "Me gusta". |
| `:core:data` | Escáner de MediaStore, repositorios, ajustes cifrados, portadas de listas. |
| `:core:ui` | Tema, textos compartidos (es/en), componentes compartidos y acciones de canción. |
| `:core:testing` | Dobles de prueba (repositorios y reproductor falsos) para las pruebas de ViewModels. |
| `:engine:playback` | Servicio Media3 en segundo plano (notificación, bloqueo, audífonos, Android Auto), controlador, crossfade, caché de streaming y recuperación a mitad de canción. |
| `:engine:streaming` | Proveedores Audius, Jamendo, catálogo FLAC propio y buscador FLAC web, yt-dlp (Plan B) y Piped (Plan C), cadena de respaldo con puntaje y descargas. |
| `:engine:youtube` | Plan A con NewPipe Extractor (GPLv3), aislado: quitarlo deja la cadena con B, C y D. |
| `:engine:audio-analysis` | Motor en Rust (`rust/`, Symphonia + RealFFT, enlazado con UniFFI): tempo, tonalidad, LUFS, energía, corte espectral, embedding e índice de vectores; trabajo de análisis en segundo plano. |
| `:engine:video` | Motor de la función de videos: reproductor compartido, fuentes y calidades, SponsorBlock, servicio de solo audio con la pantalla apagada y descargas (ver ADR 0028). |
| `:engine:recommender` | Señales con decaimiento, grupos de gusto, sesión, candidatas, ranking con MMR y bandido, radio y estados de ánimo. |
| `:feature:*` | Inicio, Explorar, Biblioteca, Descargas, Búsqueda, Listas, Reproductor, Ajustes y Videos. Solo dependen del dominio y la UI común (Videos, además, de su motor). Cada una lleva sus propios textos (es/en); en `:core:ui` quedan los compartidos. |
| `:app` | Actividad, permisos, navegación, inyección de dependencias, actualizaciones (ADR 0022 y 0027) y reporte de cierres (ADR 0028). |
| `build-logic` | Plugins de convención de Gradle y firma del release (`keystore.properties`). |
| `:baselineprofile` | Genera el Baseline Profile y mide el arranque con Macrobenchmark. Ver [tools/baseline-profile.md](tools/baseline-profile.md). |
| `tools/ytdlp-service` | Servicio yt-dlp para tu PC (Plan B), publicado por Tailscale con HTTPS. Ver su [README](tools/ytdlp-service/README.md). |

## Diseño

Minimalista de "vidrio líquido" (ver [ADR 0006](docs/adr/0006-diseno-vidrio-liquido.md)), con
[Backdrop](https://github.com/Kyant0/AndroidLiquidGlass): navegación y mini reproductor flotantes que difuminan y
refractan el contenido de detrás, botones circulares de vidrio, fondo negro limpio con la portada de lo que suena
fundida arriba. Temas oscuro, claro y **Rosa** (12 combinaciones pastel o tu propio tono con una rueda de color),
español e inglés (idioma por app en Android 13+).

## Qué hace hoy

- Escanea la música del teléfono, se actualiza sola y permite elegir qué carpetas forman la biblioteca.
- Biblioteca por listas, canciones, álbumes, artistas, géneros y carpetas; orden A–Z, recientes y más escuchadas; vista lista o cuadrícula; selección múltiple.
- Búsqueda instantánea sin acentos, con filtros; lo que es del artista buscado va primero (también en línea, antes que
  los covers que solo lo mencionan).
- Listas: crear, editar, portada propia, eliminar con Deshacer, reordenar arrastrando, quitar deslizando, aviso de duplicados.
- Reproductor: mini reproductor con gestos, pantalla completa con color de la portada, indicador de calidad, Me gusta / No me gusta, aleatorio, repetir, cola reordenable.
- Sin pausas entre canciones o con **crossfade de 0 a 12 s** (curvas de potencia constante).
- Segundo plano con notificación y Android Auto.
- Registra cada escucha (cuánto, cómo terminó, salida de audio y si vino del recomendador).
- Base de datos y ajustes cifrados; nada cifrado entra en los respaldos.

<details>
<summary><b>Streaming</b></summary>

Decisión: [ADR 0007](docs/adr/0007-streaming-y-cadena-de-respaldo.md)

- **Explorar**: géneros y ánimos, y tendencias de Audius y Jamendo.
- **Búsqueda en línea** en la misma pantalla: resultados de tu biblioteca, Audius, Jamendo y YouTube, agrupados por fuente.
- **YouTube con la cadena A–D**: A NewPipe (en la app), B yt-dlp en tu PC, C Piped, D la misma canción en otra fuente.
  Cada plan tiene 3 s (10 s la primera vez), interruptor tras 3 fallos (15 min) y puntaje de las últimas 24 h que
  reordena la cadena. Si el audio falla a mitad de canción, se retoma en el mismo segundo con el siguiente plan.
- **Caché** LRU de 512 MB–2 GB y resolución por adelantado de las 2 siguientes canciones.
- **Descargas** en bloques, en el almacenamiento privado, con "solo con Wi-Fi"; aparecen en la biblioteca y suenan sin red.
- **Diagnóstico**: éxitos, fallos, latencia p95 y puntaje de cada plan.
- Claves y direcciones (client_id de Jamendo, servicio yt-dlp, Piped) se escriben en Ajustes y se guardan cifradas.
- **Sin conexión**: lo que no está en el teléfono se atenúa y avisa; modo "Solo descargadas" para no usar datos.
  Solo URLs HTTPS de los dominios de cada proveedor; descargas verificadas por tipo y tamaño.

</details>

<details>
<summary><b>Audio de alta calidad y letras</b></summary>

Decisión: [ADR 0008](docs/adr/0008-audio-hi-res-letras-y-calidad.md)

- **Perfiles de calidad** para streaming y descargas: Máxima (Hi-Res), Alta, Equilibrada, Ahorro y Automática.
- **Indicador de calidad real** también para lo que suena en línea; al tocarlo, detalle de formato, fuente, salida
  de audio y codecs Bluetooth del teléfono, con ayuda para activar LDAC/LHDC.
- **Buscar mejor versión**: la misma canción en tu biblioteca y en cada fuente, con todas las calidades que ofrece
  cada una (en YouTube: Opus 160/70/50 y AAC 128/48 kbps), sin repetidos, de mayor a menor, con DESCARGAR y su peso.
- **Ecualizador de 10 bandas** con presets, preamplificación y limitador, y **normalización ReplayGain**, aplicados
  en coma flotante sin bajar la resolución; el Hi-Res ya no se recorta a 16-bit.
- **Bit-perfect por USB** en Android 14+ con DAC externo.
- **Letras sincronizadas** (LRCLIB) con la línea actual resaltada, karaoke palabra por palabra y tocar para saltar;
  se guardan para verlas sin red.
- Filtro **"Solo Hi-Res"** en la biblioteca.

</details>

<details>
<summary><b>Recomendaciones</b></summary>

Decisión: [ADR 0009](docs/adr/0009-recomendador-y-motor-rust.md)

- **Análisis de audio en el teléfono** (Rust): tempo, tonalidad, sonoridad BS.1770, energía, brillo, corte espectral
  y un embedding de 64 dimensiones; Opus y otros formatos van por el decodificador de Android. Corre cargando y en
  reposo, y "Analizar ahora" en Tus datos.
- **Inicio**: Para ti, Tus mixes (uno por grupo de gusto), Similar a…, Descubrimientos y estados de ánimo
  (Energía, Relax, Concentración, Fiesta).
- **Iniciar radio** desde el menú ⋮ de cualquier canción, con transiciones de tempo y tonalidad (rueda Camelot).
- Ranking del plan con MMR y **bandido (Thompson sampling)** que aprende de lo que saltas en las recomendaciones.
- **Artistas similares** (MusicBrainz + ListenBrainz, sin clave), perfil por **franja horaria** y canciones en
  línea analizadas la primera vez que suenan (un trozo del stream, solo con red sin límite de datos).
- **Normalización a −14 LUFS** también para archivos sin etiquetas y aviso de **"posible conversión desde MP3"**.
- **Arranque en frío**: elegir artistas y géneros. **Tus datos**: qué sabe la app de ti, por qué recomendó cada
  canción, pausar o borrar el historial. Todo se calcula y guarda en el teléfono.

</details>

<details>
<summary><b>Automix</b></summary>

Decisión: [ADR 0010](docs/adr/0010-automix.md)

- El motor detecta en cada canción el primer pulso con sonido, dónde empieza su final y el pulso para mezclar.
- Mezcla en ese pulso, la siguiente entra sin silencio y con el **tempo igualado** (±8 %, sin cambiar el tono) y
  luego vuelve a su velocidad. **"Ordenar para mezclar"** en la cola por tonalidad (Camelot), tempo y energía.
- Se activa en Ajustes → Reproducción.

</details>

<details>
<summary><b>Seguridad y resumen</b></summary>

Decisión: [ADR 0011](docs/adr/0011-seguridad-y-resumen.md)

- Revisión contra OWASP MASVS L1: firma verificada al arrancar (y el motor Rust se bloquea si no coincide), detección
  de root e inyección que apaga las funciones con credenciales, clave maestra en StrongBox si existe, pinning del
  servicio yt-dlp por confianza en el primer uso, y `cargo audit`/`cargo deny` en CI. Ajustes → Diagnóstico muestra
  el estado.
- **Descargas cifradas** opcionales (Tink, AES-GCM en segmentos de 1 MB): se descifran al vuelo al reproducir.
- **Tu resumen** del mes o del año: minutos, top 5 de artistas, canciones y géneros, BPM promedio, hora favorita y
  descubrimiento, en una tarjeta que se comparte como imagen.
- Versión de producción: `.\gradlew.bat :app:assembleRelease -Psonora.certSha256=AB:CD:…` (huella de tu llave).

</details>

<details>
<summary><b>Versión 1.0</b></summary>

Decisión: [ADR 0012](docs/adr/0012-v1-cierre.md)

- **Tema Rosa**: chicle y lavanda, matcha, fresa con crema, lavanda, durazno, menta, algodón de azúcar, limonada,
  cereza, coral, caramelo, nube, o **Tu color** (rueda de tonos e intensidad). Textos siempre legibles.
- **Búsqueda** con historial (cifrado, respeta "pausar historial") y sugerencias de YouTube Music al escribir.
- **Listas**: importar y exportar en M3U y CSV (también CSV de Exportify para Spotify).
- **Descargas**: límite de almacenamiento, reserva de espacio libre y aviso cuando queda poco.
- **Ahorro de batería** opcional (audio offload) y Baseline Profile para un arranque más rápido; Inicio muestra primero
  lo del teléfono y completa con internet.
- Licencias de código abierto (desde la 3.0.2 van dentro de la app, en `app/src/main/assets/licencias-de-terceros.txt`);
  firma automática con `keystore.properties`.

</details>

<details>
<summary><b>Extras</b></summary>

Decisión: [ADR 0013](docs/adr/0013-extras-visualizador-coche-huella.md)

- **Visualizador**: barras que siguen la música sobre la portada (pide el permiso de audio solo al encenderlo).
- **Modo coche**: pantalla negra con botones gigantes, deslizar para cambiar de canción y atajos (Para ti, Radio,
  Aleatorio). **Android Auto** con Para ti, mixes, recientes, Me gusta, descargas, listas, búsqueda y voz.
- **Corregir etiquetas** con huella acústica (Chromaprint en Rust + AcoustID): reconoce la canción por su sonido y
  escribe título, artista y álbum en el archivo (Opus incluido, con el decodificador de Android). La clave de
  AcoustID viene incluida desde `secrets.properties`; en Ajustes se puede poner otra.

</details>

<details>
<summary><b>Ajustes 1.1</b></summary>

Decisión: [ADR 0014](docs/adr/0014-busqueda-navegacion-caratulas-modo-tecnico.md)

- **Buscar carátulas** (Ajustes → Biblioteca, para todas; o ⋮ → Buscar carátula, para una):
  - Busca por el nombre en Deezer o iTunes. Si falta el artista, lo toma del nombre del archivo ("Artista - Canción").
  - Descarga solo la imagen (~500 px), la guarda en el teléfono y la liga a la canción, así que se ve sin red.
  - Las que no aparecen quedan con la de Surco en vez de una foto cualquiera de su carpeta.
- **Eliminar del teléfono** (⋮, o varias a la vez con la selección de Biblioteca): borra el archivo, con la
  confirmación de Android.
- **Reordenar manteniendo pulsada la canción** en tus listas, en "Me gusta" (orden propio; las nuevas van arriba) y en
  la cola.
- **Modo técnico** (Ajustes → Avanzado): sin él, Ajustes muestra solo lo de todos los días.
- Cada pestaña abre siempre su pantalla principal; transiciones entre pantallas y cápsulas que se deslizan entre
  chips (Biblioteca, Búsqueda, Inicio, Ecualizador).

</details>

## Calidad

Más de 700 pruebas automáticas (Kotlin: dominio, base de datos real y sus migraciones, ajustes cifrados, cadena de
respaldo, contratos de cada API (incluido Deezer), pinning, descargas cifradas, resumen, listas M3U/CSV, espacio de
descargas, historial de búsqueda, relevancia de la búsqueda, carátulas (Deezer/iTunes y su guardado), AcoustID, árbol de Android Auto, espectro del visualizador, recomendador, ViewModels, pantallas y el motor nativo llamado desde la JVM; Rust: sonoridad BS.1770, tempo, tonalidad, corte espectral, estructura para Automix, huella acústica, etiquetas, k-means, MMR y decodificación), ktlint,
Detekt, Clippy y Android Lint sin hallazgos, y CI en GitHub Actions (`.github/workflows/ci.yml`) con gitleaks y
osv-scanner, `cargo audit` y `cargo deny`; escaneo MobSF documentado en [docs/security](docs/security/mobsf-1.0.0.md). Arranque en frío medido con Macrobenchmark: la mitad del
tiempo con el Baseline Profile (ver ADR 0012). Arranque y fluidez de cada versión, y cómo medirlos, en
[docs/rendimiento.md](docs/rendimiento.md).
Decisiones de arquitectura en [`docs/adr`](docs/adr).
