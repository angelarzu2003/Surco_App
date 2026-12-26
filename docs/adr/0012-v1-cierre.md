# ADR 0012 — Fase 7: cierre de la versión 1.0

**Estado:** aceptada · 2026-10-28

## Contexto
La Fase 7 cierra la v1: lo que el plan marca como "v1" y aún faltaba (historial y sugerencias de búsqueda, importar y
exportar listas, límite de almacenamiento), las optimizaciones medibles (Baseline Profile, audio offload), lo necesario
para firmar y abrir el proyecto en Android Studio, y un extra pedido: temas pastel personalizables.

## Decisiones

### Tema Rosa y paletas pastel
- `ThemeMode.PINK` junto a Oscuro, Claro y Sistema. Doce combinaciones predeterminadas (rosa base + acompañante:
  chicle y lavanda, matcha, fresa con crema, lavanda, durazno, menta, algodón de azúcar, limonada, cereza, coral,
  caramelo y nube) y "Tu color" con una rueda de tonos (ángulo = tono, distancia = saturación) y un control de
  intensidad.
- Toda la paleta sale de dos colores (`PastelColors.from`): fondos, vidrio, contenedores y manchas del fondo; el acento
  y los textos se oscurecen hasta cumplir contraste 4.5:1 sobre el rosa, así cualquier tono elegido se lee bien.
- El vidrio decide "claro u oscuro" por el tema y no por la luminancia (un lila intenso no debe volver gris la barra).
- El primer cuadro espera a los ajustes cifrados (máximo 1.5 s, con la pantalla de inicio del sistema): quien usa Rosa
  no ve primero la app en oscuro.

### Búsqueda
- Historial cifrado en el mismo DataStore de los ajustes: 20 búsquedas, sin repetidas, y nada se guarda con el
  historial en pausa. "Olvidar todo" en Tus datos también lo borra.
- Se guarda al confirmar con el teclado o al usar un resultado. Sugerencias al escribir: búsquedas anteriores que
  empiezan igual y las de YouTube Music (NewPipe `SuggestionExtractor`, 1.5 s como máximo; si no responde, no hay).

### Listas: M3U y CSV
- `PlaylistFiles` (dominio, sin Android) escribe M3U con `#EXTINF` y CSV (RFC 4180), y lee también CSV de Exportify.
- Cada fila se busca por ubicación, luego por título y artista sin acentos ni mayúsculas, y por último solo por título
  si la duración coincide (±3 s). Lo no encontrado se informa ("14 de 20 canciones").
- Archivos por el selector del sistema (sin permiso de almacenamiento), con tope de 2 MB.

### Last.fm (opcional)
- Con una clave de API escrita en Ajustes (cifrada; se apaga en dispositivos no confiables como las demás
  credenciales), `artist.getSimilar` completa los artistas similares cuando ListenBrainz no conoce a uno. Sin clave,
  no se consulta nada. Actualización: Sonora trae su propia API key desde `secrets.properties` (como AcoustID, ADR
  0013); la del usuario tiene prioridad. El shared secret no se guarda: solo sirve para sesiones y scrobbling.

### Descargas
- Límite elegible (sin límite, 1, 2, 5, 10 o 20 GB) y una reserva fija de 500 MB libres que nunca se usa. Se revisa
  antes de bajar (con el tamaño o el estimado por bitrate) y mientras baja; sin espacio no se reintenta.
- Descargas muestra cuánto ocupan, el límite y lo libre, con aviso en rojo cerca de la reserva.

### Rendimiento
- Inicio en dos tiempos: el recomendador publica primero lo que arma con la biblioteca (al instante) y luego lo
  reemplaza una sola vez cuando responden las fuentes en línea (antes esperaba hasta 8 s por fuente).
- La revisión de integridad (lee archivos del sistema) se movió fuera del hilo principal.
- Baseline Profile generado con Macrobenchmark (módulo `:baselineprofile`, ver `tools/baseline-profile.md`) desde una
  variante `benchmark` sin ofuscar; R8 reescribe las reglas para el release.
- Audio offload opcional ("Ahorro de batería al escuchar"): solo sin ecualizador ni normalización, sin pausas entre
  canciones y con cambios de velocidad (Automix). El emulador no tiene offload: se verifica en un teléfono.

### Versión y firma
- Versión 1.0.0 (código 100). Si existe `keystore.properties` (fuera de git), el release sale firmado y su huella se
  usa sola para la verificación de firma y el bloqueo del motor; `-Psonora.certSha256` sigue funcionando.
- El motor Rust se compila por variante: solo release lleva la huella (debug se firma con otra llave y quedaría
  bloqueado), cada una con su carpeta de cargo para no recompilar al alternar.
- Ajustes → Acerca de → Licencias de código abierto (NewPipe Extractor es GPL-3.0). Desde la 3.0.2 ya no hay pantalla: la
  lista va dentro de la app (`licencias-de-terceros.txt`) y el aviso de privacidad la menciona.

## Verificación
Pruebas nuevas: historial de búsqueda (cifrado y pausa), sugerencias, formatos M3U/CSV y emparejamiento, espacio de
descargas, tema Rosa persistente. En el emulador: las 12 paletas y la rueda, historial y sugerencias, resumen de espacio,
firma automática (huella del APK = la de `BuildConfig`), y el Baseline Profile generado (1.588 reglas de Sonora y 5.276
de Compose).

Arranque en frío medido con Macrobenchmark en el emulador (5 vueltas, mediana del tiempo hasta el primer cuadro):
**2964 ms sin perfil → 1546 ms con el Baseline Profile** (mín. 1317 ms). En un teléfono real es bastante menor; la meta
del plan (< 1 s) se confirma ahí.

## Consecuencias
- Cambiar mucho las pantallas de arranque pide regenerar el Baseline Profile.
- Con `keystore.properties`, perder la llave impide actualizar la app instalada sin desinstalarla.
