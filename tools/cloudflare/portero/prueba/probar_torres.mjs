// Pruebas del formato 2 (torres por teléfono y registro). Uso: node prueba/probar_torres.mjs  (desde F:\IA\portero)
import { abrirTorre, armarPaquete, cifrarTorre, idTelefono, registrar, LIMITE_DIA } from "../src/torres.js";
const { subtle } = globalThis.crypto;
let fallas = 0;
const ok = (cond, msg) => { console.log(`${cond ? "  ok " : "  MAL"} ${msg}`); if (!cond) fallas++; };

// Torres: lo cifrado con la llave del modelo se abre y se vuelve a cifrar con otra; el AAD protege versión y nombre.
const llaveModelo = crypto.getRandomValues(new Uint8Array(32));
const kModelo = await subtle.importKey("raw", llaveModelo, "AES-GCM", false, ["encrypt"]);
const claro = new Uint8Array(100_000).map((_, i) => (i * 31 + 7) & 255);
const publicada = await cifrarTorre(claro, kModelo, "v1/usuario.tflite");
const abierta = await abrirTorre(publicada, llaveModelo, "v1/usuario.tflite");
ok(abierta.length === claro.length && abierta.every((b, i) => b === claro[i]), "se abre con la llave del modelo");
let rechazo = false;
try { await abrirTorre(publicada, llaveModelo, "v2/usuario.tflite"); } catch { rechazo = true; }
ok(rechazo, "otra versión (AAD) no abre");
const otra = crypto.getRandomValues(new Uint8Array(32));
const kOtra = await subtle.importKey("raw", otra, "AES-GCM", false, ["encrypt"]);
const delTelefono = await cifrarTorre(abierta, kOtra, "v1/usuario.tflite");
ok((await abrirTorre(delTelefono, otra, "v1/usuario.tflite")).every((b, i) => b === claro[i]), "la del teléfono abre solo con su llave");
rechazo = false;
try { await abrirTorre(delTelefono, llaveModelo, "v1/usuario.tflite"); } catch { rechazo = true; }
ok(rechazo, "la llave del modelo no abre la copia del teléfono");

// Paquete: cabecera, llave envuelta y torres con nombre.
const paquete = armarPaquete(new Uint8Array([9, 8, 7]), [{ nombre: "usuario.tflite", datos: new Uint8Array([1, 2]) }]);
const v = new DataView(paquete.buffer);
ok(new TextDecoder().decode(paquete.subarray(0, 8)) === "SURCOTOR" && paquete[8] === 1, "cabecera SURCOTOR 1");
ok(v.getUint32(9) === 3 && paquete[13] === 9 && paquete[16] === 1, "llave envuelta y cuántas torres");
ok(new TextDecoder().decode(paquete.subarray(18, 32)) === "usuario.tflite" && v.getUint32(32) === 2, "nombre y largo de la torre");
ok((await idTelefono(new Uint8Array([1, 2, 3]))).length === 64, "id del teléfono: SHA-256 en hex");

// Registro: límite por día, bloqueo y sin KV no hace nada.
const kv = new Map();
const fake = { get: async (k) => kv.get(k) ?? null, put: async (k, val) => { kv.set(k, val); } };
const info = { paquete: "dev.angel.sonora", nivel: 1, version: "v1" };
const dia = Date.UTC(2026, 11, 13);
for (let i = 0; i < LIMITE_DIA; i++) ok((await registrar(fake, "abc", info, dia + i)).ok, `pedido ${i + 1} del día`);
const once = await registrar(fake, "abc", info, dia + 99);
ok(!once.ok && once.estado === 429, "pasado el límite del día: 429");
ok((await registrar(fake, "abc", info, dia + 86_400_000)).ok, "al día siguiente se puede de nuevo");
const t = JSON.parse(kv.get("tel:abc"));
ok(t.pedidos === LIMITE_DIA + 1 && t.paquete === "dev.angel.sonora" && !("correo" in t), "registro sin datos personales");
kv.set("tel:abc", JSON.stringify({ ...t, bloqueado: true }));
const bloqueado = await registrar(fake, "abc", info, dia + 86_400_001);
ok(!bloqueado.ok && bloqueado.estado === 403, "bloqueado: 403");
ok((await registrar(undefined, "x", info)).ok, "sin KV no se registra nada");

console.log(fallas ? `${fallas} FALLAS` : "todo bien");
process.exit(fallas ? 1 : 0);
