# Surco en iPhone: propuesta (no empezada)

Estado: **idea guardada, sin empezar** (21 de noviembre de 2026). Nada de esto se ha hecho. Antes de empezar, el dueño
tiene que contestar las 4 preguntas del final.

## 1. Cómo probar sin Mac

En Windows no hay emulador de iPhone de verdad: el Simulador de iOS solo existe en macOS (Xcode). Los "emuladores" de
Windows (iPadian y parecidos) son pieles que no corren apps de iOS, y macOS en máquina virtual va contra la licencia de
Apple y falla mucho. No se usan.

| Para qué | Cómo | Costo |
|---|---|---|
| Compilar y probar en el simulador | GitHub Actions con macOS: compila, abre el Simulador de iPhone y saca capturas para revisarlas | Repo privado: ~200 min de Mac al mes gratis (los minutos de macOS cuentan ×10), unas 15 compilaciones |
| Tocar la app desde Windows | Appetize.io: se sube la compilación del simulador y se usa en el navegador | Plan gratis con pocos minutos |
| Trabajar en serio | Mac mini M1 usado o un Mac rentado en la nube | ~$300–400 el mini, ~$30 al mes el rentado |

## 2. Cómo llega al iPhone (sin App Store)

La App Store la rechazaría por YouTube, así que se instala por fuera:

- **Gratis**: Apple ID normal + SideStore/AltStore desde Windows. Caduca cada 7 días (hay que volver a firmar) y
  máximo 3 apps.
- **Apple Developer ($99 al año)**: TestFlight, cada versión dura 90 días y se instala como cualquier app. Hace falta
  también para pedir CarPlay.

## 3. Lo que iOS no deja

- No hay MediaStore: no se puede leer la música del teléfono como en Android. La música entra por la app Archivos,
  "Compartir a Surco" o copiándola desde Windows con la app "Dispositivos Apple". De Apple Music solo sirven canciones
  sin DRM.
- El trabajo en segundo plano es limitado: la sincronización semanal y la búsqueda de carátulas no están garantizadas.
  La música en segundo plano y los controles de la pantalla de bloqueo sí funcionan.
- No hay visualizador del sistema, audio offload ni LDAC. Los widgets se hacen aparte en Swift (WidgetKit).

## 4. Cómo construirla: Kotlin Multiplatform + Compose Multiplatform

| Parte | Hoy | En iPhone |
|---|---|---|
| `core/domain` (52 archivos), `engine/recommender` (16) | Casi sin Android | Se reutiliza |
| Motor Rust (`engine/audio-analysis`: análisis, Chromaprint, etiquetas) | UniFFI, que también genera Swift | Se reutiliza tal cual (`aarch64-apple-ios`) |
| Interfaz (`core/ui`, `feature/*`) | Compose | En su mayoría con Compose Multiplatform. Hilt → Koin; Navigation, Paging, Room y DataStore tienen versión multiplataforma |
| `core/database`, `core/data` | Room, OkHttp | Room multiplataforma; Ktor en vez de OkHttp |
| Reproducción (`engine/playback`, Media3) | Solo Android | Nueva para iPhone: AVPlayer + MPNowPlayingInfoCenter / MPRemoteCommandCenter |
| YouTube (`engine/youtube`, `engine/streaming`; NewPipe, 55 usos) | NewPipe es Java y **no corre en iPhone** | Lo más difícil: InnerTube directo (ya existe en la Plan C) en código común, con JavaScriptCore para descifrar firmas. Android puede seguir con NewPipe |
| Video, descargas, tareas | Solo Android | AVPlayerViewController + PiP, URLSession en segundo plano, BGTaskScheduler |

Descartados: Swift desde cero (todo de nuevo y dos apps que mantener), web/PWA (Safari corta el audio en segundo plano
y YouTube bloquea el navegador), Flutter (reescribir todo).

**La app de Android no se toca**: la migración va por partes en `experimental/ui` y en cada paso tienen que seguir
pasando las ~500 pruebas.

## 5. Fases

0. **Probar el circuito**: un "hola Surco" de iPhone que GitHub compila, abre en el simulador y fotografía, y que el
   dueño instala en su iPhone. Si esto no funciona, no se sigue.
1. Dominio, recomendador y motor Rust a código compartido.
2. Datos: base, ajustes y red.
3. **Surco iOS 0.1**: interfaz con Compose Multiplatform, música importada, reproductor, segundo plano y pantalla de
   bloqueo.
4. YouTube y streaming en código común.
5. Descargas, video con PiP, carátulas y AcoustID. CarPlay y widgets al final.

Es el cambio más grande desde la 1.0. Hasta la fase 3 da una app útil para música local; YouTube llega en la 4.

## Preguntas antes de empezar

1. ¿Solo GitHub Actions (gratis pero lento) o un Mac (comprado o rentado)?
2. ¿Apple Developer ($99 al año, TestFlight) o gratis con SideStore (firmar cada 7 días)?
3. ¿Qué iPhone y qué versión de iOS?
4. ¿Primero la música local o YouTube?
