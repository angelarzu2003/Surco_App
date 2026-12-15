// Pruebas del portero con constancias reales de Google (android/keyattestation, testdata, Apache-2.0).
// Uso: node prueba/probar.mjs   (desde F:\IA\portero)
import { readFileSync, readdirSync, writeFileSync } from "node:fs";
import { hkdfSync } from "node:crypto";
import { verificar, certificado, leerConstancia, llaveModelo, cifrarOaep, pemACertificados, aBase64 } from "../src/portero.js";

const raices = JSON.parse(readFileSync("src/raices_google.json", "utf8")).flatMap(pemACertificados);
let fallas = 0;
const ok = (cond, msg) => { console.log(`${cond ? "  ok " : "  MAL"} ${msg}`); if (!cond) fallas++; };
const NIVEL = { SOFTWARE: 0, TRUSTED_ENVIRONMENT: 1, STRONG_BOX: 2 };
const ARRANQUE = { VERIFIED: 0, SELF_SIGNED: 1, UNVERIFIED: 2, FAILED: 3 };

const dir = "prueba/google";
for (const f of readdirSync(dir).filter((x) => x.endsWith(".pem") && !x.startsWith("invalid"))) {
  console.log(f);
  const cadena = pemACertificados(readFileSync(`${dir}/${f}`, "utf8"));
  const esperado = JSON.parse(readFileSync(`${dir}/${f.replace(".pem", ".json")}`, "utf8").replace(/^\s*\/\/.*$/gm, ""));
  const k = leerConstancia(certificado(cadena[0]).extensiones["1.3.6.1.4.1.11129.2.1.17"]);
  ok(k.nivelConstancia === NIVEL[esperado.attestationSecurityLevel], `nivel ${esperado.attestationSecurityLevel}`);
  const hw = esperado.hardwareEnforced;
  ok(JSON.stringify(k.propositos) === JSON.stringify((hw.purposes || []).map(Number)), `propósitos ${hw.purposes}`);
  ok(k.algoritmo === Number(hw.algorithms), `algoritmo ${hw.algorithms}`);
  const rot = hw.rootOfTrust;
  ok(rot ? k.bloqueado === rot.deviceLocked && k.arranque === ARRANQUE[rot.verifiedBootState] : k.bloqueado === undefined,
    `raíz de confianza (${rot ? `bloqueado ${rot.deviceLocked}, ${rot.verifiedBootState}` : "no tiene"})`);
  const app = esperado.softwareEnforced.attestationApplicationId || hw.attestationApplicationId;
  ok(JSON.stringify(k.paquetes) === JSON.stringify(app.packages.map((p) => p.name)), `paquete ${app.packages[0].name}`);
  const firmas = app.signatures.map((s) => Buffer.from(s, "base64").toString("hex"));
  ok(JSON.stringify(k.firmasApp) === JSON.stringify(firmas), "firma de la app");
  const ahora = Number(esperado.softwareEnforced.creationDateTime || Date.now());
  const opciones = { raices, revocados: new Set(), paquetes: app.packages.map((p) => p.name), firmas, ahora };
  const r = await verificar(cadena, opciones);
  // las constancias de prueba son de teléfonos de laboratorio (desbloqueados) o con llaves de firma/EC: el portero debe
  // rechazarlas, pero por eso y no por la cadena
  if (k.nivelConstancia === 0) { ok(!r.ok, `constancia por software: rechazada (${r.motivo})`); continue; }
  ok(!r.ok && !/firma|raíz|emisor|certificado ilegible|vencido/.test(r.motivo), `cadena válida; rechazo esperado: ${r.motivo}`);
  // con otra app (paquete distinto) y con un byte cambiado
  const malo = cadena.map((c) => c.slice()); malo[0][malo[0].length - 20] ^= 1;
  const r2 = await verificar(malo, opciones);
  ok(!r2.ok && /firma/.test(r2.motivo), `byte cambiado -> ${r2.motivo}`);
  const r3 = await verificar(cadena.slice(0, -1).concat([cadena[0]]), opciones);
  ok(!r3.ok, `raíz falsa -> ${r3.motivo}`);
  const r4 = await verificar(cadena, { ...opciones, revocados: new Set([certificado(cadena[1]).serie]) });
  ok(!r4.ok && /revocado/.test(r4.motivo), `intermedio revocado -> ${r4.motivo}`);
}

console.log("invalid_rot.pem");
const inval = await verificar(pemACertificados(readFileSync(`${dir}/invalid_rot.pem`, "utf8")),
  { raices, revocados: new Set(), paquetes: [], firmas: [], ahora: Date.now() });
ok(!inval.ok, `constancia mal formada -> ${inval.motivo}`);

console.log("HKDF");
const maestra = new Uint8Array(32).map((_, i) => i);
const a = await llaveModelo(maestra, "2026-12-10-paso640k");
const b = new Uint8Array(hkdfSync("sha256", maestra, Buffer.from("surco-ia-modelo"), Buffer.from("modelo:2026-12-10-paso640k"), 32));
ok(Buffer.compare(Buffer.from(a), Buffer.from(b)) === 0, "llave del modelo = HKDF de Node");

// OAEP: si existe prueba/java/spki.b64 (lo escribe OaepPrueba.java), cifra para Java
try {
  const spki = Buffer.from(readFileSync("prueba/java/spki.b64", "utf8").trim(), "base64");
  writeFileSync("prueba/java/cifrado.b64", aBase64(await cifrarOaep(new Uint8Array(spki), a)));
  writeFileSync("prueba/java/esperado.hex", Buffer.from(a).toString("hex"));
  console.log("OAEP: cifrado para Java escrito en prueba/java/cifrado.b64");
} catch { console.log("OAEP: (sin prueba/java/spki.b64)"); }

console.log(fallas ? `\n${fallas} FALLAS` : "\nTODO OK");
process.exit(fallas ? 1 : 0);
