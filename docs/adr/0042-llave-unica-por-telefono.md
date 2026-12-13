# ADR 0042: llave única por teléfono y registro de teléfonos (cifrado, formato 2)

Estado: aceptada (2.0.94, 13 de diciembre de 2026). Pedida por el dueño: "que la llave sea de cada dispositivo única,
que no se repita". Reemplaza la entrega de llaves del ADR 0039; el formato de los archivos y la constancia de llave
quedan igual.

## Contexto

En el formato 1 (ADR 0039), el portero mandaba a cada teléfono la **llave del modelo**, la misma para todos (una por
versión), envuelta para su chip. Si alguien sacaba esa llave de la memoria de un teléfono, abría el archivo publicado en
GitHub. Ese formato nunca se usó: no se publicó ningún modelo cifrado con él.

## Decisión

### Opción A: torres por teléfono

- **En GitHub:** las torres (`usuario.tflite`, `cancion.tflite`) siguen cifradas con la llave del modelo (HKDF de la llave
  maestra), como en el formato 1. Esa llave **ya no sale del portero**.
- **El pedido:** al bajar el modelo, el teléfono hace `POST /torres` con la versión, la publicación (`ia-completo-v3`,
  sacada de la carpeta y de `release.txt`) y la constancia de su llave.
- **Lo que hace el portero:**
  1. comprueba la constancia como antes;
  2. lee las torres de GitHub (las guarda en la caché de Cloudflare un día) y las descifra;
  3. crea una **llave AES-256 al azar solo para ese teléfono** y vuelve a cifrar las torres con ella (mismo formato
     `SURCOENC`, AAD `<versión>/<archivo>`);
  4. responde el paquete binario `SURCOTOR` con esa llave envuelta para el chip (RSA-OAEP SHA-256, MGF1-SHA1) y las
     dos torres.
- **En el teléfono:**
  - `IaKeyBroker` comprueba que la llave abre con el chip y que cada torre abre con ella antes de guardar nada;
  - guarda en la memoria privada `<versión>.llave` (envuelta) y `<versión>.usuario.tflite` / `.cancion.tflite`;
  - `LiteRtIaScorer` descifra esas, no las de GitHub.
- **Lo que gana:** una llave sacada de un teléfono solo abre la copia de ese teléfono, no lo publicado.
- **Manifiesto:** `cifrado.formato: 2`, con portero `https://<algo>.workers.dev/torres` (la app solo acepta esa ruta).
  El formato 1 ya no se acepta. `POST /llave` responde 410.

### Opción C: registro de teléfonos

- **Qué se anota:** el portero guarda en Cloudflare KV (`TELEFONOS`), por teléfono (`tel:<SHA-256 de la llave pública
  de su chip>`), la app (estable o Exp), el nivel del chip (TEE o StrongBox), la versión del modelo, la primera y la
  última vez, y los pedidos. Sin datos personales.
- **Límites:**
  - 10 pedidos por teléfono al día;
  - 300 teléfonos nuevos por día;
  - pasado el límite, `429`, y la app reintenta en 15 min.
- **Bloqueo:** un teléfono bloqueado recibe `403 este teléfono está bloqueado`, y su IA se apaga.
  - Verlos: `F:\IA\Ver telefonos.cmd`. Bloquear: `F:\IA\Bloquear telefono.cmd` (o `node telefonos.mjs` en
    `F:\IA\portero`).
- **El id no es fijo:** cambia si se reinstala la app o se borran sus datos, porque Android no da a las apps un id fijo
  del aparato.

## Consecuencias

- **Costo:** el portero descifra y vuelve a cifrar ~3.5 MB por pedido (uno por teléfono y versión). Medido en la PC
  (más lenta que los servidores de Cloudflare): 6.6 ms el AES-GCM solo y ~10 ms con WebCrypto.
  - El plan gratis de Workers da 10 ms por pedido.
  - Si en Cloudflare se pasa, el pedido falla (error 1102), la app reintenta más tarde y hace falta el plan de pago
    (5 USD al mes).
  - **Se confirma con el primer pedido real desde un teléfono** (Workers → surco-portero → Logs muestra el tiempo de
    CPU).
- **Datos:** cada teléfono baja ~3.5 MB más por versión desde Cloudflare (sin costo de salida) y guarda ~3.5 MB en su
  memoria privada.
- **Compatibilidad:** las versiones 2.0.92 y 2.0.93 de la app solo entendían el formato 1. Con un modelo de formato 2
  dicen "cifrado de formato 2 desconocido" y apagan la IA.
  - **No hay que publicar modelos cifrados hasta que los teléfonos estén en la 2.0.94 o más nueva.**
  - Si un teléfono con 2.0.92/2.0.93 tiene la IA, la actualización automática bajaría el modelo cifrado y su IA quedaría
    apagada hasta que actualice la app.
- **Pruebas:**
  - JVM (`IaCryptoTest.kt`):
    - el paquete se abre y se guarda;
    - torres de otra versión, una sola torre o basura no se guardan;
    - 429 se reintenta;
    - una publicación desconocida no se pide;
    - el manifiesto solo acepta formato 2 con `/torres`.
  - Portero:
    - `node prueba/probar_torres.mjs`: abrir y volver a cifrar, el paquete, límites, bloqueo y sin KV;
    - `node prueba/probar.mjs`: la constancia, como antes.
- **Falta en el Vivo** (el emulador no tiene chip: el portero lo rechaza), con un modelo cifrado de prueba:
  - el pedido real;
  - el tiempo de CPU en Cloudflare;
  - que la IA abra con las torres propias.
