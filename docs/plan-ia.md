# IA de recomendaciones para Surco: plan (concluido)

Estado: **concluido el 1 de diciembre de 2026.** La IA ya está en la app desde la 2.0.48 (ADR 0035: Ajustes →
Algoritmo de recomendación, IA ligera o completa). El plan se escribió el 21/11; lo que se hizo de verdad está en
"Resultado", al final de esta parte. Uso personal: la app no se publica.

Después del plan también se hizo: "Descubre con IA" en Inicio (2.0.55: canciones vecinas en el mapa de las últimas 15
que escuchaste, que suenan con su video de YouTube; es la fase 4 en pequeño), el identificador de canciones del
teléfono (2.0.57–2.0.59) y la firma de los modelos (2.0.87). Quedaron fuera a propósito el Plan B y la Edición X300.

## Qué se quiere

Una IA general de predicción de canciones y gustos, entrenada en la PC con datasets públicos, que reemplace el orden y
la elección de canciones del recomendador actual. Decide entre las canciones del teléfono y las de internet, y además
propone canciones nuevas. No se ve en la interfaz: solo cambia qué se recomienda.

## El recomendador de hoy (contra qué se compara)

`engine/recommender`:

- **Candidatas**: tus artistas y sus parientes, "a continuación" de la plataforma (YouTube) después de tus canciones y
  tus géneros. Se fusionan por puntos en común (`CandidateFusion`, Reciprocal Rank Fusion).
- **Puntaje** (`MixBuilder`): `w_largo · sim_largo + w_sesión · sim_sesión + w_pop · evidencia + w_nov · novedad −
  penalizaciones`. Las similitudes son de **cómo suena** (vector de audio de 64 dimensiones del motor Rust).
- **Pesos**: los elige un bandido con Thompson sampling (`Bandit`); el premio es que la canción no se salte.
- **Señales** (`Signals`): escuchas, saltos, Me gusta, listas y descargas, con vida media de 30 días.
- **Orden final**: MMR (variedad), sin el mismo artista seguido y transiciones suaves en radios (`Ordering`).

Su límite: no sabe qué escucha la gente junta. "Suena parecido" lo mide él; "a quien le gusta X también le gusta Y" se
lo pide a YouTube, y la mezcla final es una fórmula escrita a mano.

## Diseño de la IA

```
Candidatas: biblioteca + descargas + internet (lo de hoy) + propuestas de la IA (nuevo)
        ↓
Filtros de hoy: no música, No me gusta, repetidas            (la IA no los puede saltar)
        ↓
IA: puntaje por candidata según tu sesión, tu historial y el momento
        ↓
Variedad (MMR) y exploración de hoy
```

1. **Mapa musical**: puntos para ~300 000 canciones y ~200 000 artistas, aprendidos de qué se escucha junto y en qué
   orden (ListenBrainz, MLHD+). Cerca = suenan bien juntos para la gente, no solo parecido.
2. **Predictor de "qué sigue"**: transformer pequeño (tipo SASRec) sobre las últimas 50 canciones + contexto (hora, día,
   saltos recientes, audífonos/bocina/auto). Puntúa cada candidata.
3. **Puente para canciones desconocidas**: sin la canción en el mapa, por su artista; sin el artista, por cómo suena
   (características del motor Rust).
4. **Ajuste personal**: afinado en la PC con el historial propio (la app lo deja en un archivo en la carpeta Surco).
5. **Descubrimiento**: canciones del mapa cercanas al gusto que no tienes; la app las busca en YouTube por
   "artista + título".

Respaldo: sin modelo, con modelo sin firma válida, si falla o tarda más de lo permitido → el algoritmo de hoy.

## Proveedores: los mismos de hoy

La IA solo decide **qué** canciones y en qué orden. Quien las consigue y las reproduce no cambia, y no se agrega
ningún servicio nuevo.

| Paso | Quién | ¿Cambia? |
|---|---|---|
| Candidatas (tus artistas, "a continuación" de YouTube, tus géneros) | Proveedores de hoy | No |
| Orden y cuáles entran | **La IA** (hoy, la fórmula de `MixBuilder`) | **Sí, lo único** |
| Audio y reproducción | Proveedores de hoy: YouTube (planes A, B y C), Audius, Internet Archive, archivos del teléfono y descargas | No |
| Filtros (no música, No me gusta, repetidas) | Los de hoy | No |

**Canciones nuevas propuestas por la IA** (el mapa solo tiene nombres, no audio):

1. Se buscan por "artista + título" en los mismos catálogos, empezando por YouTube, como una búsqueda normal.
2. Se comprueba que sea la canción correcta con la revisión de título, artista y duración que ya usa Surco.
3. Si ningún proveedor la tiene, se descarta y pasa a la siguiente.

Cuidados:

- **Límite de búsquedas**: solo se resuelven las mejores 10–20 propuestas de cada tanda, con caché de resultados para
  no buscar dos veces la misma canción ni saturar YouTube.
- **Privacidad igual que hoy**: la IA corre en el teléfono sin internet; a los proveedores solo les llega el nombre de
  una canción, artista o género, nunca el historial.

## Datasets

| Dataset | Tamaño | Qué aporta | Licencia |
|---|---|---|---|
| Yambda 500M (`flat/500m`) + `embeddings.parquet` + mapeos | ~22 GB | Saltos y Me gusta reales, huellas de audio (ids anónimos) | Apache 2.0 |
| Music4All-Onion (Zenodo 6609677) | 15 GB | Audio, géneros, ánimo, letras de 109 000 canciones | CC BY 4.0 |
| ListenBrainz `listens-dump` completo | 246 GB | Escuchas 2005–hoy con nombres reales | CC0 |
| Yambda 5B (`flat/5b`, sin `multi_event`) | ~38 GB | Lo mismo que 500M, 10 veces más | Apache 2.0 |
| MLHD+ (`mlhdplus-complete-*` y `-partial-*`) | 272 GB | 27 000 millones de escuchas, época Last.fm | Libre |
| LFM-1b / LFM-2b | — | Ya no se pueden descargar | — |

Enlaces, carpetas (`F:\IA\datasets\...`) y cómo bajar con reanudación (`curl.exe -L -C -`): ver la conversación del
21/11 o pedirlos de nuevo. Comprobar cada archivo con su `.sha256`.

## La PC

- Ryzen 5 4600G (6 núcleos, 12 hilos), 32 GB RAM, Radeon RX 5700 XT (8 GB).
- La 5700 XT (RDNA1, gfx1010) no tiene ROCm oficial en Windows → **PyTorch con DirectML** (ver "Herramientas").
  Linux con ROCm no se usa: la 5700 XT no tiene soporte y con trucos falla seguido.
- Internet ~26 Mbps medido (~94 GB por noche de 8 h). Todo junto ≈ 8 noches; con la tanda 1 ya se puede empezar.
- **Disco**: todo en F: (459 GB libres). Se procesa por partes y se borran los originales; quedan ~100 GB limpios.
  E: (Seagate 2 TB) tiene cortes de energía (SMART: sin sectores dañados, CRC 0, 446 retractos de emergencia, llegó a
  63 °C): no usarlo hasta arreglar la alimentación. C: solo tiene 27 GB: `HF_HOME`, caché de pip y temporales a F:.

## Herramientas: PyTorch, no TensorFlow

Decidido el 21/11/2026. Para la app no cambia nada (carga un `.tflite` igual) y la precisión tampoco (son las mismas
cuentas); cambia qué tarjetas trabajan y cómo se trabaja.

| | PyTorch | TensorFlow |
|---|---|---|
| RX 5700 XT | Trabaja (torch-directml) | **No**: el complemento DirectML está descontinuado (solo Python 3.10) |
| RTX 3050 | Directo en Windows | Solo en WSL2 (la 2.10 fue la última con GPU en Windows) |
| Modelos de música listos (MERT, MuQ) | Están en PyTorch | Habría que traducirlos |
| Recomendadores listos (SASRec, HSTU) | Versiones probadas | Menos; TensorFlow Recommenders casi parado |
| Encontrar errores | Fácil (Python normal) | Más difícil cuando falla por dentro |
| Llegar al teléfono | Un paso más: convertir a `.tflite` (LiteRT Torch) | Directo |
| Entrenar dentro del teléfono | El convertidor solo pasa la parte que predice | LiteRT puede entrenar en el teléfono |

Cómo se cubre lo que se pierde:

- **Conversión**: en la fase 0, antes de entrenar en serio, se convierte un modelo de prueba del mismo tipo y se corre
  en el Vivo. Si una pieza no se convierte, se cambia por una equivalente antes de gastar horas.
- **Ajuste personal en el teléfono**: el modelo grande queda fijo; lo que aprende de ti es un ajuste chico encima (un
  vector de gustos y unos pesos que se corrigen con cada salto o escucha completa), calculado en Kotlin como el bandido
  de hoy. Gasta menos batería que reentrenar en el teléfono. Si hiciera falta más, la PC reentrena con el historial
  exportado y manda el modelo nuevo.

Apoyo: **Polars / DuckDB** para limpiar y unir los datasets sin llenar la RAM; **gensim** (procesador) para el mapa
musical si DirectML falla. Descartados: JAX (sin GPU en Windows ni AMD), Keras 3 (una capa más sin ganancia), Linux con
ROCm. En el teléfono se queda LiteRT (ONNX Runtime y ExecuTorch existen, pero LiteRT es el camino a la NPU del X300).

### Instalación (la prepara un `instalar.bat`)

Con **uv** (entornos aparte, sin ensuciar el sistema):

| | Laptop (RTX 3050) | PC (RX 5700 XT) |
|---|---|---|
| Antes | Driver de NVIDIA al día | Driver de AMD (Adrenalin) al día |
| Python | 3.12 | 3.11 |
| PyTorch | El más reciente con CUDA (`--index-url https://download.pytorch.org/whl/cu1xx`, confirmar en pytorch.org); CUDA viene adentro, no se instala aparte | `torch-directml`, que trae PyTorch 2.3.1 (no se actualiza desde 2024; alcanza para estos modelos) |
| Resto | `polars pyarrow numpy safetensors tqdm` | igual |
| Comprobar | `torch.cuda.is_available()` → `True` y el nombre de la 3050 | `torch.ones(3, device=torch_directml.device()) * 2` → `device='privateuseone:0'` |
| Espacio | ~5–6 GB | ~2 GB |

- **Convertidor a `.tflite`**: WSL2 con Ubuntu 24.04 en la PC (`wsl --install -d Ubuntu-24.04`, reinicia una vez) y
  `ai-edge-torch` en un entorno aparte. Solo usa el procesador. ~8–10 GB.
- Los scripts son los mismos en los dos equipos y se escriben para que funcionen con PyTorch 2.3.1. Cada uno elige su
  tarjeta: CUDA si hay, si no DirectML, si no el procesador.
- Los modelos se guardan en **`.safetensors`** (se abren igual en los dos equipos y no ejecutan código al abrirlos).

## La laptop y el reparto del trabajo

Segunda computadora del dueño: **RTX 3050 de 4 GB** (CUDA). No se puede unir a la 5700 XT como una sola tarjeta (CUDA
y DirectML no se mezclan, y sincronizar el entrenamiento por la red de casa es más lento que la 5700 XT sola): se
**reparten tareas**. Todo se maneja desde la PC; la laptop solo se deja prendida con `trabajar.bat` abierto.

| Trabajo | ¿Cabe en 4 GB? | Dónde va |
|---|---|---|
| Limpiar y unir los datasets | No usa tarjeta | PC (Ryzen y disco F:) |
| Predictor de secuencias (tipo SASRec) | Sí, en tandas medianas | Repartido: la mitad de las pruebas en cada equipo |
| Modelo chico de audio y destilación | Sí | Laptop o PC |
| Huellas con MERT/MuQ (solo calcularlas) | Sí, en tandas chicas | Laptop (CUDA, sin riesgos de DirectML) |
| Mapa musical de millones de canciones | No | PC (8 GB) |
| Modelo grande "maestro" del Plan B | No | Nube o PC (lento) |

### Carpetas y cómo viajan los archivos

```
PC  F:\IA\
├── datasets\        crudo, solo la PC
├── limpio\          datos preparados
└── compartido\      ◀── la laptop la ve como Z:
    ├── codigo\      scripts (los mismos para los dos)
    ├── cola\        pendientes\  en-curso\  hechas\  fallidas\
    └── resultados\  prueba-NNN\ (modelo.safetensors, calificaciones, registro) + tabla.csv

LAPTOP  D:\IA\limpio\   copia local de los datos (una sola vez)
```

| Qué viaja | Peso | Cada cuándo |
|---|---|---|
| Datos limpios a la laptop | 50–100 GB | Una vez (USB o red, 15–90 min) |
| Una tarea | Unos KB | Cada prueba |
| Resultado de una prueba | 20–200 MB | Al terminar |
| Scripts | Unos MB | Cuando cambian |

- La laptop lee los datos de **su disco**, no de la red: funciona igual con Wi-Fi y, si la red se cae, la prueba sigue
  y el resultado se sube al volver.
- Cada equipo toma la siguiente tarea libre y la mueve a `en-curso` al tomarla (nunca la agarran los dos). Cada tarea
  dice cuánta memoria necesita: si pide más de 4 GB, la laptop la deja para la PC.
- El avance se guarda cada 30 min: si se apaga la laptop, sigue donde iba.
- Cada mañana se lee `tabla.csv`, se descarta lo malo y se arma la siguiente tanda.

### Preparación (una vez, 30–45 min)

1. **PC**: compartir `F:\IA\compartido` solo con el usuario del dueño (no "Todos"), red de casa como **Privada**, sin
   suspensión mientras trabaja la laptop.
2. **Laptop**: conectar `\\NOMBRE-DE-LA-PC\compartido` como **Z:**, correr `Z:\codigo\instalar.bat`, copiar `limpio`
   a `D:\IA\limpio`. Energía: conectada, Alto rendimiento, sin suspensión, cerrar la tapa no hace nada; sobre una
   superficie dura (mejor con base con ventilador: en sesiones largas se calienta y baja su velocidad).
3. Una **prueba de 10 minutos** antes de soltar las tandas grandes.

Pendiente: espacio libre de la laptop y en qué disco (necesita 100–150 GB); si tiene cable de red.

## Metas y marcadores

### En la PC (antes de tocar la app)

| Marcador | Cómo se mide | Meta para pasar a la app |
|---|---|---|
| Hit@10 / NDCG@10 en usuarios de ListenBrainz no vistos | Siguiente canción real entre las 10 primeras | Ganarle a popularidad, a item-kNN y a SASRec sin preentrenar |
| AUC "terminada vs. saltada" con el historial propio | Replay del historial: ¿pone antes lo que terminaste? | ≥ 0.65 y al menos +0.05 sobre el algoritmo de hoy |
| NDCG@10 personal | Replay de sesiones propias | Al menos +15 % relativo sobre el algoritmo de hoy |
| Cobertura de nombres | % de canciones propias e internet que encuentran su punto en el mapa | ≥ 70 % por canción o artista |

### En el teléfono (Vivo)

| Marcador | Meta |
|---|---|
| Tiempo de puntaje (500 candidatas + búsqueda en el mapa) | < 50 ms (estimado 2–10 ms) |
| RAM mientras calcula | < 60 MB, se suelta al terminar |
| Batería | < 0.1 % al día |
| Espacio | modelo 1–3 MB + mapa 30–60 MB en la carpeta Surco; APK +2–4 MB |
| Arranque de la app | Sin cambio (la IA no corre al abrir) |

### Con uso real (1–2 semanas, sin pantalla nueva)

| Marcador | Meta |
|---|---|
| Tasa de saltos en recomendaciones | −10 a −25 % relativo |
| Escuchas completas (≥ 50 %) | +10 % relativo |
| Me gusta por cada 100 recomendaciones | Subir |
| Artistas nuevos que vuelves a escuchar en 2 semanas | Subir |
| Repetición (misma canción o artista en 24 h) | No subir |

Si una meta de la PC no se cumple, no se instala. Si en el teléfono empeora, se apaga y vuelve el algoritmo de hoy.

## Fases

0. Instalación en la PC y la laptop; un modelo de prueba convertido a `.tflite` y corrido en el Vivo. Datos de la
   tanda 1, limpieza y comparación con métodos simples (la vara).
1. Mapa musical y predictor, entrenados en la PC; tabla de resultados.
2. Puente para canciones desconocidas y ajuste con el historial propio (la app exporta el archivo).
3. IA dentro de la app (LiteRT), detrás del recomendador, firmada, con el algoritmo de hoy de respaldo; pruebas en el
   Vivo.
4. Canciones nuevas propuestas por la IA y buscadas en YouTube.

Hasta la fase 2 todo pasa en la PC y la app no se toca.

## Resultado (evaluado el 1 de diciembre de 2026)

**Lo que se hizo** (hasta el 29/11, en la PC con la 5700 XT y DirectML):

- Datos: ListenBrainz, MLHD+, LAION-DISCO, Last.fm/MSD, Deezer, Discogs, AcousticBrainz, Amazon y MPD, unidos en un
  vocabulario de **4 millones de canciones** (`D:\IA\entreno`).
- Modelo de **dos torres**: un transformer causal sobre las últimas 50 canciones y el tiempo entre escuchas (torre del
  usuario) y una torre de la canción sobre vectores de co-escucha (96) y de contenido (32).
- Filtro de música hecha con IA (`filtro_ia.parquet`, con la lista de la comunidad).
- En el teléfono: `usuario.tflite`, `cancion.tflite`, `mapa.bin` (int8) y `canciones.db`. **Ligero** ~615–645 MB (2 M
  canciones) y **completo** ~1.29 GB (4 M). Hoy el teléfono usa el del paso 595–596 mil.
- Cómo usarlo, pausar o rehacer el modelo del teléfono: `F:\IA\LEEME-entrenamiento.txt`.

**La medición.** 6 654 usuarios reservados (no se usaron para entrenar). A cada uno se le muestran sus últimas 50
canciones y se mira si la que escuchó después está entre las 10 (o las 100) primeras que propone el modelo. No se
cuentan las que ya estaban en esas 50.

| Modelo | Acierto en 10 | En 100 | Raras (< 1 000 escuchas) | Medias | Populares |
|---|---|---|---|---|---|
| Lo más popular (referencia) | 0.0 % | 0.5 % | 0.0 % | 0.0 % | 0.0 % |
| Vectores de co-escucha sin entrenar (referencia) | ~1.0 % | ~3.7 % | — | — | — |
| Paso 447 mil (fin de la 1.ª pasada) | 19.4 % | 30.9 % | 5.3 % | 14.9 % | 21.9 % |
| **Paso 498 mil (el mejor)** | **20.0 %** | **31.3 %** | **7.9 %** | **15.6 %** | **22.4 %** |
| **Paso 596 mil (el que está en el teléfono)** | **19.8 %** | **30.9 %** | 5.5 % | 15.1 % | 22.3 % |
| Paso 640 mil (2.ª pasada, en pausa desde el 29/11) | 18.6 % | 29.8 % | 5.7 % | 14.1 % | 21.1 % |

Cómo leerla:

- **Acierta la siguiente canción exacta 1 de cada 5 veces** entre 10 propuestas, sobre 4 millones posibles. Lo más
  popular no acierta casi nunca, y los vectores sin entrenar, 1 de cada 100: el modelo es unas 20 veces mejor que los
  métodos simples.
- El 26 % de las veces la siguiente canción ya estaba en las últimas 50 (una repetición) y el modelo no la propone a
  propósito. De las que sí se pueden acertar, acierta ~27 %.
- **Las canciones poco conocidas son el punto débil** (5–8 %). Era lo siguiente que se iba a atacar (respaldo por
  artista y más peso a lo poco conocido); queda fuera.
- **La 2.ª pasada no mejoró:** el paso 640 mil es 1.1 puntos peor que el del teléfono (el ruido es ~0.9). Por eso se
  da por concluido sin terminarla. El del teléfono está a 0.3 puntos del mejor (dentro del ruido); el de 498 mil es
  mejor con las raras (+2.4 puntos, apenas por encima del ruido de ese grupo). Si un día se rehace el modelo del
  teléfono, usar `paso_498k.pt`.
- **Lo que esta medición no dice:** cuánto mejora contra el algoritmo de hoy de la app. Ese usa el sonido del motor
  Rust y lo que propone YouTube, que no existen en estos datos. Eso se ve con uso real: los saltos y las escuchas
  completas del registro de diagnóstico y de "Tus datos" (metas de arriba, "Con uso real").

---

# Plan B: lo mejor posible (más pesado)

Se construye **encima** del Plan A, pieza por pieza, y cada pieza entra solo si mejora los números.

## Las 4 piezas

1. **Oído de verdad (destilación de audio).** En la PC, un modelo de audio grande preentrenado (MERT o MuQ) saca la
   "huella" de cada canción; se entrena un modelo **chico** (2–5 M parámetros) que lo imita y aprende a ubicar
   cualquier canción en el mapa musical **por cómo suena**. Va en la app y analiza cada canción nueva junto al motor
   Rust. Resuelve nicho, covers y nombres raros (cobertura ~100 % en vez de ~70 %). Necesita canciones con audio:
   **Music4All original** (109 000 fragmentos de 30 s, se pide a sus autores) + la biblioteca propia.
2. **Dos etapas (buscar + ordenar).** Un modelo rápido saca 500 candidatas de un mapa de **1–2 millones** de canciones
   (comprimido con cuantización de producto); un segundo modelo las ordena con mucho más contexto: racha de saltos,
   hace cuánto no oyes al artista, popularidad/rareza, hora, auto, novedad.
3. **Ajuste diario en el teléfono.** Con lo escuchado ese día se corrige el ajuste personal (vector de gustos y pesos
   chicos, en Kotlin: el convertidor de PyTorch no pasa la parte que aprende). Se adapta en días, no semanas, sin pasar
   datos a la PC.
4. **Entrenar en la nube (opcional).** GPU rentada por horas (RTX 4090 o 5090): baja los datos en 1–2 h, entrena con
   todo y prueba más combinaciones; solo se descarga el resultado (100–200 MB). El historial propio no sube nunca: el
   ajuste personal sigue en la PC o el teléfono.

## Sobrecarga en el teléfono (A contra B)

| | Plan A | Plan B |
|---|---|---|
| Tiempo por recomendación | 2–10 ms | 10–40 ms |
| Análisis de cada canción nueva | sin cambio | +50–200 ms por canción, en segundo plano |
| Ajuste diario | — | minutos mientras carga |
| RAM mientras calcula | 30–50 MB | 100–200 MB |
| Batería | ~0.01 % al día | ~0.1–0.5 % al día |
| Espacio (modelo + mapa) | 30–60 MB | 80–200 MB |
| APK | +2–4 MB | +3–6 MB |

## Mejora esperada sobre el Plan A (estimada, se mide igual)

| | Plan A | Plan B |
|---|---|---|
| Canciones que puede ubicar | ~70 % | ~100 % (todo lo que tenga audio) |
| Calidad del top 10 | +15 % o más sobre hoy | +5–15 % más que el A |
| Saltos | −10 a −25 % | −20 a −35 % |
| Adaptación a cambios de gusto | semanas | días |

## Opción 1: todo en la PC propia

Ryzen 5 4600G, 32 GB, RX 5700 XT 8 GB con DirectML. Horas de máquina estimadas (la 5700 XT con DirectML rinde una
fracción de una tarjeta NVIDIA moderna; la VRAM de 8 GB obliga a lotes chicos y a limitar el mapa a ~1 M canciones):

| Paso | Horas de máquina |
|---|---|
| Descargar ~580 GB + Music4All con audio (~1 noche más) | ~9 noches |
| Limpiar y unir los datos (procesador) | 24–72 h |
| Huellas del modelo grande para 109 000 fragmentos | 5–40 h (según MERT-95M o MERT-330M) |
| Entrenar el modelo chico de audio | 5–10 h |
| Mapa de 1–2 M + predictor: pruebas con recortes + entrenamiento final | 120–250 h |
| Ordenador de la etapa 2 | 10–20 h |
| **Total de cómputo** | **~200–350 h ≈ 9–15 días seguidos** |
| **Calendario realista** | **6–10 semanas** (noches de descarga, ajustes, fallos de DirectML, PC ocupada) |

Luz: ~0.3 kW × 200–350 h ≈ **60–105 kWh**. Riesgos: DirectML ya no recibe mejoras y algún modelo puede no correr en
él (entonces va a la laptop con CUDA, o al procesador); E: no se usa hasta arreglar su energía.

**Con la laptop (RTX 3050) repartiendo las pruebas**: ~120–220 h de cómputo, **~4–7 semanas**, sin gastar nada. Una
mezcla: los dos equipos para las pruebas y la nube solo para el entrenamiento final (~$10–30, ~3–5 semanas).

## Opción 2: con PC rentada

Precios consultados el 21/11/2026 (cambian a diario; Vast.ai es un mercado y cada anfitrión pone su precio):

- RTX 4090 (24 GB): RunPod Community ~$0.34/h, Secure $0.69–0.89/h; Vast.ai desde ~$0.27/h, mediana ~$0.50/h.
- RTX 5090 (32 GB): Vast.ai mediana ~$0.78/h (rango $0.49–1.12); RunPod $0.69–1.19/h.
- Almacenamiento RunPod: volumen de red $0.07/GB al mes (1er TB); disco del pod $0.10/GB al mes encendido.
- Facturación por segundo; sin mínimos.

Con una RTX 4090 (unas 8–15 veces más rápida que la 5700 XT con DirectML para esto):

| Paso | Horas de GPU | Costo aprox. (4090 a $0.34–0.50/h) |
|---|---|---|
| Descargar los datos (internet de centro de datos) y limpiarlos | 10–15 h | $3–8 |
| Huellas del modelo grande (MERT-330M) | 1–3 h | ~$1 |
| Modelo chico de audio | 2–4 h | $1–2 |
| Mapa + predictor (con todos los datos y más pruebas) | 30–60 h | $10–30 |
| Ordenador de la etapa 2 | 5–10 h | $2–5 |
| Margen para fallos y tiempo encendido mientras se depura (+40 %) | 20–35 h | $7–17 |
| Almacenamiento (~300–800 GB unas 2 semanas, luego ~150 GB) | — | $10–30 |
| **Total** | **~70–125 h** | **~$35–90 (lo más probable ~$50–60)** |

- **Calendario**: 2–4 semanas (lo que tarda es diseñar y revisar, no el cómputo).
- La PC propia queda libre y E: no hace falta.
- Lo que se baja a casa: el modelo final y el mapa (100–200 MB).
- Hace falta que el dueño cree la cuenta y cargue saldo (RunPod o Vast.ai); los scripts se preparan aquí.

Fuentes de precios: runpod.io/gpu-models/rtx-4090, runpod.io/gpu-models/rtx-5090, docs.runpod.io/storage/network-volumes,
markaicode.com/pricing/vast-ai-pricing, thundercompute.com/blog/nvidia-rtx-5090-pricing,
getdeploying.com/gpus/nvidia-rtx-5090, beam.cloud/blog/nvidia-rtx-4090-pricing.

## Orden recomendado

1. Pedir el Music4All original desde ya (la respuesta puede tardar).
2. Plan A completo y medido (en la nube si se elige la opción 2).
3. Sumar, midiendo después de cada una: dos etapas → oído → ajuste diario.

---

# Anexo: Edición X300 (opcional, solo para el teléfono del dueño)

El teléfono del dueño es un **vivo X300 Ultra**: Snapdragon 8 Elite Gen 5 (SM8850) con NPU Qualcomm Hexagon y 12–16 GB
de RAM (confirmar al conectarlo: `getprop ro.soc.model` y la RAM). Desde enero de 2026 LiteRT usa la NPU de Qualcomm
en producción (Qualcomm AI Engine Direct; Google reporta hasta 100× sobre CPU y 10× sobre GPU en sus pruebas;
Android 12+ y arm64). Eso permite usar en este teléfono modelos más grandes que los del diseño normal.

## Qué cambia en este teléfono

| Pieza | Diseño normal (Plan B) | Edición X300 |
|---|---|---|
| Oído | Modelo chico (2–5 M) o Discogs-EffNet | Modelo grande directo (MERT o MuQ, ~95–300 M), sin destilar |
| Buscar por descripción | — | MuQ-MuLan (~700 M): "algo tranquilo para cuando llueve" → canciones por cómo suenan |
| Recomendador | Chico, mapa de 1–2 M canciones | ~10× más grande, mapa de 3–5 M canciones |
| Ajuste diario | Ajuste personal chico (Kotlin) | Ajuste personal más grande; el modelo completo lo reentrena la PC con el historial exportado |
| "DJ" (opcional, al final) | — | Modelo de lenguaje pequeño (tipo Gemma, 1–4 mil M, 4 bits) que convierte frases en consultas al recomendador |

## Sobrecarga estimada

| | Plan B normal | Edición X300 |
|---|---|---|
| Recomendar | 10–40 ms | 10–50 ms (en la NPU) |
| Analizar cada canción | +50–200 ms | +100–300 ms (NPU) |
| Primera pasada de toda la biblioteca | — | una noche, cargando |
| Buscar por descripción | — | < 1 s |
| "DJ" | — | unos segundos por frase |
| RAM mientras trabaja | 100–200 MB | 1–3 GB |
| Espacio | 80–200 MB | 1–5 GB |
| Batería | ~0.1–0.5 % al día | ~0.5–1.5 % al día (lo pesado, cargando) |

## Cómo se haría

1. El entrenamiento no cambia (PC o nube); el teléfono solo **usa** modelos más grandes.
2. En la PC, los modelos se compilan para el SM8850 con las herramientas de LiteRT (compilación anticipada) y se
   cuantizan a 8 o 4 bits.
3. Los modelos van en la carpeta Surco (no en el APK), firmados con la llave del dueño. Como no se instala desde
   Play Store (no hay Play for On-device AI), las librerías de la NPU de Qualcomm van con la app (solo arm64).
4. Al arrancar, la app mira el chip: SM8850 → edición X300 en la NPU; otro teléfono → diseño normal. Cualquier
   fallo: NPU → GPU → CPU → algoritmo de hoy.
5. Trabajos largos (analizar la biblioteca, ajuste completo) solo cargando y con el teléfono fresco, con su
   notificación (Vivo cierra lo que corre en segundo plano), como la búsqueda de carátulas.
6. Solo en la experimental o detrás de una opción interna; la estable queda igual.

## A tener en cuenta

- Solo funciona en ese chip; en otro teléfono, el diseño normal.
- Cada reentrenamiento produce dos versiones del modelo (normal y X300).
- El "DJ" es lo que más pesa: último y opcional.
- Por comprobar en el teléfono: que la NPU corra con LiteRT en su Android y las velocidades reales (las cifras son de
  Google y Qualcomm).

Fuentes: vivo.com/ph/products/param/x300-ultra, gsmarena.com/vivo_x300_ultra_5g-14388.php,
developers.googleblog.com/en/unlocking-peak-performance-on-qualcomm-npu-with-litert,
developers.google.com/edge/litert/next/npu.
