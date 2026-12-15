// Sube un modelo a R2 a través del Worker surco-modelos:  node subir.mjs ia-completo-v3 F:/IA/celular/<carpeta>/ia
// La clave de subida se lee de .subida (junto a este archivo) y nunca se imprime. Si se corta, volver a correrlo
// sube solo lo que falta (lo que ya está con el mismo tamaño se salta).
import { createHash } from "node:crypto";
import { openSync, readSync, closeSync, statSync, readFileSync } from "node:fs";
import { join, dirname } from "node:path";
import { fileURLToPath } from "node:url";

const BASE = "https://surco-modelos.surco-angel.workers.dev";
const FILES = ["manifiesto.json", "usuario.tflite", "cancion.tflite", "mapa.bin", "canciones.db", "prueba.json", "manifiesto.firma"];
const PART = 50 * 1024 * 1024;
const [tag, folder] = process.argv.slice(2);
if (!/^ia-(ligero|completo)-v\d+$/.test(tag || "") || !folder) throw new Error("uso: node subir.mjs ia-completo-v3 <carpeta ia>");
const secret = readFileSync(join(dirname(fileURLToPath(import.meta.url)), ".subida"), "utf8").trim();
const auth = { authorization: `Bearer ${secret}` };

async function call(method, path, params, body) {
  const query = new URLSearchParams(params).toString();
  for (let attempt = 1; ; attempt++) {
    try {
      const response = await fetch(`${BASE}/${path}?${query}`, { method, headers: auth, body });
      if (!response.ok) throw new Error(`${method} ${params.accion} ${path}: HTTP ${response.status} ${await response.text()}`);
      return await response.json();
    } catch (error) {
      if (attempt >= 5) throw error;
      console.log(`  reintento ${attempt}: ${error.message}`);
      await new Promise((r) => setTimeout(r, 3000 * attempt));
    }
  }
}

function sha256(path) {
  const hash = createHash("sha256");
  const fd = openSync(path, "r");
  const buffer = Buffer.alloc(8 * 1024 * 1024);
  let read;
  while ((read = readSync(fd, buffer, 0, buffer.length, null)) > 0) hash.update(buffer.subarray(0, read));
  closeSync(fd);
  return hash.digest("hex");
}

function slice(path, start, length) {
  const fd = openSync(path, "r");
  const buffer = Buffer.alloc(length);
  readSync(fd, buffer, 0, length, start);
  closeSync(fd);
  return buffer;
}

const manifest = JSON.parse(readFileSync(join(folder, "manifiesto.json"), "utf8"));
for (const [name, info] of Object.entries(manifest.archivos || {})) {
  if (!FILES.includes(name)) continue;
  const sum = sha256(join(folder, name));
  if (sum !== info.sha256.toLowerCase()) throw new Error(`${name}: la suma no coincide con el manifiesto`);
}
console.log("sumas del manifiesto: OK");
const present = new Map((await call("GET", "", { accion: "lista", prefijo: `${tag}/` })).map((o) => [o.key, o.size]));

for (const name of FILES) {
  const path = join(folder, name);
  const size = statSync(path).size;
  const key = `${tag}/${name}`;
  if (present.get(key) === size) {
    console.log(`${name}: ya está`);
    continue;
  }
  const started = Date.now();
  if (size <= PART) {
    await call("PUT", key, { accion: "entero" }, readFileSync(path));
  } else {
    const { id } = await call("POST", key, { accion: "empezar" });
    const count = Math.ceil(size / PART);
    const parts = new Array(count);
    let next = 0;
    async function worker() {
      while (next < count) {
        const index = next++;
        const start = index * PART;
        parts[index] = await call("PUT", key, { accion: "parte", id, n: index + 1 }, slice(path, start, Math.min(PART, size - start)));
        process.stdout.write(`  ${name}: parte ${index + 1}/${count}\n`);
      }
    }
    await Promise.all([worker(), worker(), worker()]);
    const done = await call("POST", key, { accion: "terminar", id }, JSON.stringify(parts));
    if (done.size !== size) throw new Error(`${name}: R2 dice ${done.size} bytes, local ${size}`);
  }
  console.log(`${name}: subido (${(size / 1e6).toFixed(0)} MB en ${((Date.now() - started) / 1000).toFixed(0)} s)`);
}
const final = new Map((await call("GET", "", { accion: "lista", prefijo: `${tag}/` })).map((o) => [o.key, o.size]));
for (const name of FILES) {
  if (final.get(`${tag}/${name}`) !== statSync(join(folder, name)).size) throw new Error(`${name}: falta o tamaño distinto en R2`);
}
console.log(`Listo: ${tag} completo en R2.`);
