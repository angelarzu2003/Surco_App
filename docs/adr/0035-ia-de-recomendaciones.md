# ADR 0035: IA de recomendaciones en el teléfono (fase 3 del plan de IA)

Estado: aceptada (versión 2.0.48, experimental). Pedida por el dueño (`prompt-agente-app-ia.md`), con sus añadidos:
elegirla en Ajustes, bajarla solo si el usuario quiere y con Wi-Fi.

## Contexto

`docs/plan-ia.md` entrena en la PC un modelo de dos torres con historiales de escucha públicos (fases 1 y 2). La fase
3 lo pone en la app. La PC entrega una carpeta `ia/`:

- `usuario.tflite`: historial `[1, 50, 128]` + tiempo `[1, 50, 64]` → `[1, 50, 256]`.
- `cancion.tflite`: `[500, 128]` → `[500, 256]`.
- `mapa.bin`: el vector fijo de cada canción, int8 con escala por fila.
- `canciones.db`: de canción a fila, y la marca `es_ia`.
- `prueba.json`: casos calculados en la PC para comprobar el teléfono.
- `manifiesto.json`: tamaños, entradas y salidas, y el sha256 de cada archivo.

Hay dos modelos con las mismas torres. El **ligero** pesa ~645 MB y conoce 2 millones de canciones. El **completo**
pesa ~1.29 GB y conoce 4 millones (más canciones de nicho).

## Decisión

### Elegir y bajar (lo decide el usuario)

- **Ajustes → Algoritmo de recomendación**:
  - Actual: el de siempre, y el de fábrica.
  - IA ligera.
  - IA completa.

  Cada opción tiene "Más información", que explica en palabras simples cómo funciona y qué mejora. También muestra las
  notas del Release ("Qué trae la última versión").
- Elegir una IA que no está la empieza a bajar. Hasta que termina se sigue usando el algoritmo actual.
- Una versión nueva de un modelo instalado **no se baja sola**: Ajustes la muestra (también en la tarjeta
  "Actualización pendiente" de arriba, junto a la de Surco) y el usuario decide.
- La descarga es **solo con Wi-Fi** de fábrica (interruptor en la misma pantalla). Se puede cancelar o borrar el modelo
  del teléfono.
- El cuadro de actualización de Surco ofrece, a quien todavía no tiene IA, tres opciones:
  - "Descargar sin modelo IA".
  - "Descargar con modelo ligero": al abrir la versión nueva, elige la IA ligera y la baja con Wi-Fi.
  - "Hacerlo después".

  La versión que trae la IA la instala una app que no conoce este cuadro. Por eso, la primera vez que se abre una
  versión con IA tras actualizar se pregunta una sola vez: "Recomendaciones con IA". La versión que prepara la app
  puede ser obligatoria (`<!-- minima -->` en sus notas), pero usar la IA nunca lo es.

### Dónde se publica

- En `sonora-releases`, como **pre-release** `ia-ligero-v<N>` / `ia-completo-v<N>`, con los seis archivos adjuntos. El
  aviso de versiones de la app ignora los pre-release, así que nunca confunde un modelo con una versión de Surco.
- `tools/publicar_ia.py` comprueba sha256 y tamaños contra el manifiesto antes de subir. Sube como borrador, sigue si se
  corta y publica solo cuando están todos los archivos. Solo se baja lo adjunto a ese repositorio.

### Descarga (`IaDownloadWorker`)

- Usa WorkManager en primer plano (`dataSync`) y sigue con `Range` si se corta.
- Antes de empezar comprueba que haya espacio, con 200 MB de margen.
- Cada archivo se comprueba con su sha256. Solo entonces cambia la carpeta de golpe (`<modelo>.parcial` → `<modelo>`; la
  vieja se borra después).
- Se guarda en `Surco/ia/<modelo>` si hay permiso (así sobrevive a reinstalar) o en la carpeta propia de la app. Copiar
  la carpeta a mano a `Surco/ia/ligero` también funciona.

### En el recomendador

- `IaRanking` pide puntajes para cada tanda de candidatas (Inicio, las próximas actualizaciones, radio y estados de
  ánimo) y los pasa a `MixBuilder`, que suma `w_ia · sim_ia`. Cada brazo del bandido tiene su `ia` (base 0.35). **Sin
  puntajes (null) el término no existe**, así que sin modelo el resultado es idéntico al de antes.
- Las candidatas fuera del mapa reciben la mediana de la tanda: ni se castigan ni se premian.
- **Filtro duro de música hecha con IA**: se quita lo que tiene `es_ia = 1` o lo de un artista (completo o el
  principal) que está en `artista_ia`, esté o no en el mapa. Vale aunque la IA no ordene esa vez. La lista de artistas se
  guarda por si un día `canciones.db` no abre.
- **Además del modelo** (su `artista_ia` es chica: 69 artistas), en 2.0.51:
  - Los canales con el nombre de usuario automático de YouTube (4 cifras seguidas, sin espacios, como
    "sunilsarveya9906bg9") cuentan como música hecha con IA.
  - Vienen dentro de la app los artistas confirmados por la prensa: The Velvet Sundown, Breaking Rust y Xania Monet.
  - Hay una lista publicada en el pre-release `ia-artistas` (`artistas-ia.txt`, `tools/publicar_lista_ia.py`). Se
    baja una vez al día y vale con o sin modelo. Ahí va lo dudoso, que se corrige sin sacar otra versión.
  - Sigue sin poder detectarse la música hecha con IA que no lo dice en ningún lado y no está en ninguna lista: para
    eso queda "No recomendar a <artista>".
- Si la IA ordenó, se quitan las versiones repetidas (artista principal + título base): remaster, radio edit, en vivo.
- Corre en el teléfono, sin red: el historial no sale de él. Se carga al primer uso en `Dispatchers.Default`, con 2
  hilos de CPU, y se cierra a los 3 minutos sin usarse.
- **Vuelve al algoritmo actual** si falta un archivo, si el formato no es el 1, si un sha256 no coincide (se comprueba
  una vez por versión, en segundo plano), si las formas no son las del manifiesto o si hay un error. Hasta el 23/12/2026
  también si tardaba más de 50 ms por cada 500 candidatas: en un teléfono real tardaba entre 51 y 62 y se tiraba un orden ya
  calculado; ahora se usa y solo se anota ("orden con IA lento"). Cada motivo se anota en el registro de diagnóstico (área "ia").

### Reconocer tus canciones y "Descubre con IA" (2.0.54–2.0.55)

- Antes de buscar una canción en el mapa se prueban también formas limpias del nombre (`IaNames`):
  - sin número de pista ni páginas web ("05. Dejarte De Amar (Www.FlowActivo.Com)");
  - "Artista - Canción" escrito en el título;
  - canales "VEVO"/"- Topic" y nombres pegados ("SodaStereo");
  - artistas "Desconocido".

  El registro anota cuántas canciones del historial reconoce (solo el número).
- "Descubre con IA" (sección de Inicio, `MixKind.AI_DISCOVERIES`):
  1. Se promedian las direcciones de tus últimas 15 canciones que están en el mapa.
  2. Se buscan las filas más parecidas (coseno) en todo `mapa.bin`.
  3. Se ordenan con la torre del usuario y se quitan lo hecho con IA y tus artistas conocidos, con 2 por artista como
     máximo.

  Solo se proponen las que traen su video de YouTube en `canciones.db`, así que suenan sin buscarlas. Se calcula en
  segundo plano mientras responden los catálogos.

### Nombres sucios y "Limpiar nombres" (2.0.56)

- `SongNames` (antes `IaNames`, ahora en `core/domain`) limpia además:
  - páginas de descarga: y2mate, vmuzice…;
  - calidad ("128 kbps", "MP3_320K");
  - copias ("_1", "(1)");
  - "ft." después del título y "Título by Artista";
  - guiones en vez de espacios y artistas con nombre en dos alfabetos.

  Si el código de un video de YouTube está en el nombre del archivo, se busca por él. Con la biblioteca del dueño (521
  canciones) el reconocimiento pasa del 32 % al 45 % (ligera) y al 49 % (completa).
- **Para la PC (próxima versión del modelo):** agregar a `canciones.db` un índice `CREATE INDEX i_titulo ON
  cancion(clave_titulo)`. La app ya lo detecta y, con él, busca solo por título lo que no trae artista: +5 puntos en esa
  biblioteca.
- Ajustes → Biblioteca → **Limpiar nombres de canciones**:
  1. Cada canción del teléfono con nombre sucio se busca en YouTube por su nombre limpio.
  2. Se propone el resultado cuyo título (75 %) y artista (50 %) están en el nombre del archivo.
  3. Lo aceptado se guarda con `TrackEditor`, igual que "Editar datos": no toca los archivos.

### Restaurar nombres originales (2.0.61)

- Ajustes → Biblioteca → **Restaurar nombres originales** vuelve a leer el nombre del archivo (`OriginalNames`) de cada
  canción renombrada en Surco. Se elige cuáles restaurar.
- Vienen marcadas las que cambió "Limpiar nombres": `identidades.json` guarda lo que se propuso para su nombre anterior.
- El nombre restaurado se guarda con `TrackEditor`, así que "Buscar carátulas" no lo vuelve a cambiar.
- Un archivo que no se puede leer no aparece.

### Comprobación interna

Al abrir cada versión por primera vez se repiten los casos de `prueba.json`. El registro de diagnóstico anota el top
10 contra el esperado, la diferencia de los primeros números del usuario (meta: 1e-3), el tiempo y la memoria.

## Consecuencias

- Dependencia nueva: LiteRT 2.4.1 (`com.google.ai.edge.litert:litert`), con sus sumas en
  `gradle/verification-metadata.xml`. El APK crece unos 6 MB por la biblioteca nativa de arm64.
- El manifiesto real pone cada modelo en la raíz (`"usuario.tflite": {"entradas": …}`). El lector también acepta
  `modelos`, nombres en inglés y tamaños anidados, por si la PC cambia el formato.
- **Pendiente**: la firma de los modelos. Hoy la confianza es el sha256 del manifiesto más que el archivo venga de un
  Release del repositorio oficial. Si un día se publican desde otro lado, hará falta firmar el manifiesto.
- Pruebas JVM en `engine/recommender/src/test/.../ia/IaTest.kt`:
  - la normalización y los escalones, con los ejemplos de `prueba.json`;
  - `mapa.bin`: lectura, otro archivo, formato desconocido y archivo cortado;
  - el manifiesto real y uno sin tamaños;
  - el motor: usuario, lotes con relleno, mediana y escalones;
  - el filtro de IA, dentro y fuera del mapa y sin la base;
  - que sin modelo nada cambia.

  Las pruebas de siempre del recomendador corren con `IaScorer.NONE`. Las salidas a lo de siempre que dependen de
  Android (`LiteRtIaScorer`: archivos, sha256, formas y tiempo) se comprueban en el teléfono con el registro de
  diagnóstico.
