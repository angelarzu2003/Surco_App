# Servicios de Surco en Cloudflare

Copia del código de los dos Workers que usa la app. En la PC del dueño viven en `F:\IA\portero` y `F:\IA\modelos`
(desde ahí se publican). Esta copia sirve para retomar el trabajo desde otra PC o sesión. **Si cambias algo, cámbialo
en los dos lados.**

Cuenta de Cloudflare: la del dueño (subdominio `surco-angel.workers.dev`). Plan gratis de Workers; R2 activado el
13/12/2026 (plan gratis: 10 GB guardados, descargas sin costo).

## `portero/` → `https://surco-portero.surco-angel.workers.dev` (ADR 0039 y 0042)

Entrega a cada teléfono las torres del modelo de IA cifradas con una llave solo para él (`POST /torres`), y solo si
la constancia de llave de Android (firmada por Google) dice que es la app Surco original, sin root y con el bootloader
bloqueado. Lleva un registro de teléfonos en KV `TELEFONOS` (límites diarios y bloqueo).

- Secreto `LLAVE_MAESTRA`: está **solo** en `F:\IA\llaves\surco-ia-maestra.txt` (copia en `D:\IA\llaves`). Nunca va a
  git ni a chats. Si se pierde, los modelos cifrados ya publicados dejan de servir.
- Publicar cambios: `configurar.ps1` (o `npx wrangler deploy` dentro de la carpeta, con sesión de Cloudflare).
- Pruebas: `node prueba/probar.mjs` (constancias de ejemplo de Google) y `node prueba/probar_torres.mjs`.
  `prueba/java/privada.b64` (llave solo de prueba de los vectores OAEP) no se copió aquí a propósito: el detector de
  secretos del repositorio la marcaría. Está en `F:\IA\portero\prueba\java`.
- Ver y bloquear teléfonos: `node telefonos.mjs` (o `F:\IA\Ver telefonos.cmd` / `Bloquear telefono.cmd`).
- Costo medido: ~22 ms de CPU por pedido (el plan gratis dice 10 ms; por ahora Cloudflare lo deja pasar con
  `outcome ok`). Si aparece el error 1102, hay que pasar al plan de 5 USD/mes.
- `cifrar_modelo.mjs <carpeta ia>`: cifra `usuario.tflite` y `cancion.tflite` de un modelo exportado (formato 2). Lo
  usa "Preparar modelo para celular". Con `F:\IA\portero\CIFRAR_ACTIVO` presente, todo modelo nuevo sale cifrado.

## `modelos/` → `https://surco-modelos.surco-angel.workers.dev` (ADR 0043)

Espejo de los modelos de IA en R2 (bucket `surco-modelos`). La app pide cada archivo primero aquí
(`<espejo>/<tag>/<archivo>`, por ejemplo `/ia-completo-v3/mapa.bin`, con `Range`) y, si falla, a GitHub.

- Secreto `SUBIDA`: la clave para subir o borrar. Está en `F:\IA\modelos\.subida` (no va a git). Si se pierde, se
  hace otra: `node -e "require('fs').writeFileSync('.subida', require('crypto').randomBytes(32).toString('base64url'))"`
  y `npx wrangler secret put SUBIDA < .subida`.
- Subir un modelo (después de publicarlo en GitHub con `tools/publicar_ia.py`):
  `node subir.mjs ia-completo-v4 F:/IA/celular/<carpeta>/ia`. Comprueba las sumas del manifiesto, sube en partes de
  50 MB con reintentos, salta lo que ya está y al final compara tamaños.
- Borrar una versión vieja (para quedar en los 10 GB gratis): `DELETE /<tag>/<archivo>?accion=borrar` con
  `Authorization: Bearer <SUBIDA>`, archivo por archivo. Listar: `GET /?accion=lista&prefijo=ia-completo-v3/`.
- Hoy (15/12/2026) hay en R2: `ia-ligero-v3` (750 MB) e `ia-completo-v3` (1.5 GB).
- Velocidad medida el 13/12 desde el Vivo: 21 MB/s (GitHub: 66 KB/s). La IA ligera bajó y se instaló en ~25 s.

## Herramientas en la PC del dueño

`F:\IA\herramientas\node` (Node 22) y wrangler 4.173 instalado en `F:\IA\portero\node_modules`. Variables que usan los
scripts: `PATH=F:\IA\herramientas\node;...`, `npm_config_cache=F:\IA\cache\npm`, `WRANGLER_SEND_METRICS=false`.
Ver los registros del portero en vivo: `npx wrangler tail surco-portero --format json`.
