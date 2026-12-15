// Cifra las torres de un modelo ya exportado (usuario.tflite, cancion.tflite) para que solo la app Surco, en un teléfono
// que pase el portero, pueda usarlas. Lo demás (mapa.bin, canciones.db, prueba.json) queda igual.
//
//   node cifrar_modelo.mjs F:/IA/celular/<version>/ia
//
// Formato de cada archivo cifrado:  "SURCOENC" | 0x01 | nonce (12) | AES-256-GCM(datos) | etiqueta (16)
//   llave = HKDF-SHA256(LLAVE_MAESTRA, sal "surco-ia-modelo", info "modelo:<version del manifiesto>")
//   datos adicionales (AAD) = "<version>/<nombre del archivo>"  (no se puede cambiar un archivo por otro ni de versión)
// Los originales quedan en <carpeta>/../sin_cifrar/ (solo en la PC, para probar). Actualiza manifiesto.json
// (bytes, sha256 y la sección "cifrado"); la firma del manifiesto la hace después tools/publicar_ia.py, como siempre.
import { createCipheriv, createDecipheriv, createHash, hkdfSync, randomBytes } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, renameSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";

const MAESTRA = "F:/IA/llaves/surco-ia-maestra.txt";
const URL_PORTERO = "F:/IA/portero/url.txt";
const ARCHIVOS = ["usuario.tflite", "cancion.tflite"];
const MAGIA = Buffer.from("SURCOENC");

const carpeta = process.argv[2];
if (!carpeta || !existsSync(join(carpeta, "manifiesto.json"))) {
  console.error("uso: node cifrar_modelo.mjs <carpeta ia con manifiesto.json>"); process.exit(2);
}
if (!existsSync(MAESTRA)) {
  console.error(`falta la llave maestra (${MAESTRA}): corre primero F:\\IA\\Configurar portero.cmd`); process.exit(2);
}
if (!existsSync(URL_PORTERO)) {
  console.error(`falta la dirección del portero (${URL_PORTERO}): corre primero F:\\IA\\Configurar portero.cmd`); process.exit(2);
}
const maestra = Buffer.from(readFileSync(MAESTRA, "utf8").trim(), "base64");
if (maestra.length !== 32) { console.error("la llave maestra no tiene 32 bytes"); process.exit(2); }
const portero = readFileSync(URL_PORTERO, "utf8").trim().replace(/\/+$/, "");

const rutaMan = join(carpeta, "manifiesto.json");
const man = JSON.parse(readFileSync(rutaMan, "utf8"));
const version = man.version;
if (!/^[A-Za-z0-9._-]{1,64}$/.test(version)) { console.error(`versión inválida en el manifiesto: ${version}`); process.exit(2); }
const llave = Buffer.from(hkdfSync("sha256", maestra, Buffer.from("surco-ia-modelo"), Buffer.from(`modelo:${version}`), 32));
const respaldo = join(dirname(carpeta), "sin_cifrar");
mkdirSync(respaldo, { recursive: true });
const sha = (b) => createHash("sha256").update(b).digest("hex");

for (const nombre of ARCHIVOS) {
  const ruta = join(carpeta, nombre);
  const datos = readFileSync(ruta);
  if (datos.subarray(0, 8).equals(MAGIA)) { console.log(`${nombre}: ya estaba cifrado`); continue; }
  const nonce = randomBytes(12);
  const c = createCipheriv("aes-256-gcm", llave, nonce);
  c.setAAD(Buffer.from(`${version}/${nombre}`));
  const salida = Buffer.concat([MAGIA, Buffer.from([1]), nonce, c.update(datos), c.final(), c.getAuthTag()]);
  // comprobación: se descifra igual que lo hará la app
  const d = createDecipheriv("aes-256-gcm", llave, salida.subarray(9, 21));
  d.setAAD(Buffer.from(`${version}/${nombre}`));
  d.setAuthTag(salida.subarray(salida.length - 16));
  const vuelta = Buffer.concat([d.update(salida.subarray(21, salida.length - 16)), d.final()]);
  if (!vuelta.equals(datos)) { console.error(`${nombre}: la comprobación falló`); process.exit(1); }
  renameSync(ruta, join(respaldo, nombre));
  writeFileSync(ruta, salida);
  man.archivos[nombre] = { bytes: salida.length, sha256: sha(salida) };
  console.log(`${nombre}: cifrado (${datos.length.toLocaleString()} -> ${salida.length.toLocaleString()} bytes); original en ${respaldo}`);
}
// Formato 2 (desde Surco 2.0.94): la llave del modelo nunca sale del portero. Cada teléfono pide a /torres sus propias
// torres, cifradas con una llave solo para él (envuelta con RSA-OAEP(SHA-256, MGF1-SHA1) para su chip).
man.cifrado = {
  formato: 2,
  archivos: ARCHIVOS,
  algoritmo: "AES-256-GCM",
  cabecera: "SURCOENC + 0x01 + nonce(12); al final la etiqueta GCM (16)",
  aad: "<version>/<archivo>",
  portero: `${portero}/torres`,
  llave_dispositivo: "RSA 2048 en AndroidKeyStore; las torres llegan cifradas con una llave al azar solo para ese teléfono",
};
writeFileSync(rutaMan, JSON.stringify(man, null, 1));
console.log(`manifiesto actualizado (versión ${version}, portero ${portero})`);
