// Vectores para las pruebas JVM de la app: AES-GCM con el formato SURCOENC y RSA-OAEP(SHA-256, MGF1-SHA1).
// La llave RSA de prueba es desechable (prueba/java), no la de ningún teléfono.
import { createCipheriv, hkdfSync } from "node:crypto";
import { readFileSync, writeFileSync } from "node:fs";
import { cifrarOaep } from "../src/portero.js";
const maestra = Buffer.alloc(32, 7), version = "2026-12-10-paso640k", archivo = "usuario.tflite";
const llave = Buffer.from(hkdfSync("sha256", maestra, Buffer.from("surco-ia-modelo"), Buffer.from(`modelo:${version}`), 32));
const claro = Buffer.from("TFL3 vector de prueba de Surco");
const nonce = Buffer.alloc(12, 1);
const c = createCipheriv("aes-256-gcm", llave, nonce); c.setAAD(Buffer.from(`${version}/${archivo}`));
const cifrado = Buffer.concat([Buffer.from("SURCOENC"), Buffer.from([1]), nonce, c.update(claro), c.final(), c.getAuthTag()]);
const spki = Buffer.from(readFileSync("prueba/java/spki.b64", "utf8").trim(), "base64");
const oaep = await cifrarOaep(new Uint8Array(spki), llave);
writeFileSync("prueba/vectores_cifrado.json", JSON.stringify({
  nota: "Vectores de prueba (llaves desechables). La app debe: 1) descifrar oaep.cifrado_b64 con la privada (PKCS#8) usando OAEP SHA-256 + MGF1-SHA1 y obtener aes.llave_hex; 2) descifrar aes.archivo_b64 y obtener aes.claro_utf8.",
  hkdf: { maestra_hex: maestra.toString("hex"), sal: "surco-ia-modelo", info: `modelo:${version}`, llave_hex: llave.toString("hex") },
  aes: { version, archivo, aad: `${version}/${archivo}`, llave_hex: llave.toString("hex"), archivo_b64: cifrado.toString("base64"), claro_utf8: claro.toString() },
  oaep: { privada_pkcs8_b64: readFileSync("prueba/java/privada.b64", "utf8").trim(), cifrado_b64: Buffer.from(oaep).toString("base64"), claro_hex: llave.toString("hex") },
}, null, 1));
console.log("prueba/vectores_cifrado.json listo");
