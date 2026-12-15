// Portero de la IA de Surco: entrega la llave de un modelo SOLO a un teléfono que demuestra, con la constancia de llave
// de Android (Key Attestation, firmada desde el chip de seguridad con una cadena que llega a una raíz de Google), que:
//   - la llave vive en hardware (TEE o StrongBox) y la generó el propio teléfono,
//   - la pidió la app original (paquete y certificado de firma de Surco),
//   - el teléfono no está modificado (bootloader bloqueado, arranque verificado).
// La llave del modelo se devuelve cifrada con RSA-OAEP para esa llave del chip: solo ese chip puede abrirla.
// La llave de cada modelo = HKDF-SHA256(LLAVE_MAESTRA, sal "surco-ia-modelo", info "modelo:<version>"): la PC cifra
// con la misma fórmula, así que publicar un modelo nuevo no requiere tocar el portero.
// Sin dependencias: lector DER propio + WebCrypto (Cloudflare Workers / Node 22).

const enc = new TextEncoder();
const subtle = crypto.subtle;

// ------------------------------------------------------------------ DER
export function der(bytes, pos = 0) {
  const b0 = bytes[pos];
  if (b0 === undefined) throw new Error("DER: fin inesperado");
  const clase = b0 >> 6, construido = (b0 & 0x20) !== 0;
  let tag = b0 & 0x1f, p = pos + 1;
  if (tag === 0x1f) {                                  // número de etiqueta largo (p. ej. [709])
    tag = 0;
    for (let i = 0; ; i++) {
      if (i > 4) throw new Error("DER: etiqueta demasiado larga");
      const x = bytes[p++];
      tag = tag * 128 + (x & 0x7f);
      if (!(x & 0x80)) break;
    }
  }
  let len = bytes[p++];
  if (len & 0x80) {
    const n = len & 0x7f;
    if (n === 0 || n > 4) throw new Error("DER: largo no soportado");
    len = 0;
    for (let i = 0; i < n; i++) len = len * 256 + bytes[p++];
  }
  const fin = p + len;
  if (fin > bytes.length) throw new Error("DER: largo fuera del búfer");
  return { clase, construido, tag, ini: pos, val: p, fin, bytes };
}

export function hijos(n) {
  const out = [];
  for (let p = n.val; p < n.fin;) { const h = der(n.bytes, p); out.push(h); p = h.fin; }
  return out;
}

const valor = (n) => n.bytes.subarray(n.val, n.fin);
const todo = (n) => n.bytes.subarray(n.ini, n.fin);

function entero(n) {                                    // INTEGER / ENUMERATED pequeños -> Number
  const v = valor(n);
  let x = 0n;
  for (const b of v) x = (x << 8n) | BigInt(b);
  if (v.length && v[0] & 0x80) x -= 1n << BigInt(8 * v.length);
  return Number(x);
}

function bigEntero(v) {
  let x = 0n;
  for (const b of v) x = (x << 8n) | BigInt(b);
  return x;
}

function oid(n) {
  const v = valor(n), out = [];
  let x = 0;
  for (let i = 0; i < v.length; i++) {
    x = x * 128 + (v[i] & 0x7f);
    if (!(v[i] & 0x80)) { out.push(x); x = 0; }
  }
  const primero = out.shift();
  return [Math.min(2, Math.floor(primero / 40)), primero - 40 * Math.min(2, Math.floor(primero / 40)), ...out].join(".");
}

const hex = (u8) => Array.from(u8, (b) => b.toString(16).padStart(2, "0")).join("");
const iguales = (a, b) => a.length === b.length && a.every((x, i) => x === b[i]);

export function deBase64(s) {
  const bin = atob(s.replace(/[\r\n\s]/g, ""));
  const u = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) u[i] = bin.charCodeAt(i);
  return u;
}

export function aBase64(u8) {
  let s = "";
  for (let i = 0; i < u8.length; i += 0x8000) s += String.fromCharCode(...u8.subarray(i, i + 0x8000));
  return btoa(s);
}

export function pemACertificados(texto) {
  return [...texto.matchAll(/-----BEGIN CERTIFICATE-----([\s\S]*?)-----END CERTIFICATE-----/g)].map((m) => deBase64(m[1]));
}

// ------------------------------------------------------------------ X.509
function tiempo(n) {                                     // UTCTime / GeneralizedTime -> ms
  const s = new TextDecoder().decode(valor(n));
  const m = n.tag === 23 ? s.match(/^(\d\d)(\d\d)(\d\d)(\d\d)(\d\d)(\d\d)?Z$/) : s.match(/^(\d{4})(\d\d)(\d\d)(\d\d)(\d\d)(\d\d)?Z$/);
  if (!m) throw new Error("fecha X.509 no reconocida");
  let a = Number(m[1]);
  if (n.tag === 23) a += a < 50 ? 2000 : 1900;
  return Date.UTC(a, Number(m[2]) - 1, Number(m[3]), Number(m[4]), Number(m[5]), Number(m[6] || 0));
}

export function certificado(bytes) {
  const raiz = der(bytes);
  const [tbs, alg, firma] = hijos(raiz);
  const t = hijos(tbs);
  let i = 0;
  if (t[0].clase === 2 && t[0].tag === 0) i++;          // [0] versión
  const serie = valor(t[i]);
  const emisor = todo(t[i + 2]);
  const [desde, hasta] = hijos(t[i + 3]).map(tiempo);
  const sujeto = todo(t[i + 4]);
  const spki = todo(t[i + 5]);
  const extensiones = {};
  for (const x of t.slice(i + 6)) {
    if (x.clase === 2 && x.tag === 3) {
      for (const e of hijos(hijos(x)[0])) {
        const partes = hijos(e);
        extensiones[oid(partes[0])] = valor(partes[partes.length - 1]);
      }
    }
  }
  const fv = valor(firma);
  let s = 0;                                            // quitar ceros iniciales del número de serie
  while (s < serie.length - 1 && serie[s] === 0) s++;
  return {
    der: bytes, tbs: todo(tbs), algoritmo: oid(hijos(alg)[0]), firma: fv.subarray(1), serie: hex(serie.subarray(s)).replace(/^0+(?=.)/, ""),
    emisor, sujeto, desde, hasta, spki, extensiones,
  };
}

const ALG = {
  "1.2.840.113549.1.1.11": ["RSA", "SHA-256"], "1.2.840.113549.1.1.12": ["RSA", "SHA-384"],
  "1.2.840.113549.1.1.13": ["RSA", "SHA-512"], "1.2.840.10045.4.3.2": ["EC", "SHA-256"],
  "1.2.840.10045.4.3.3": ["EC", "SHA-384"], "1.2.840.10045.4.3.4": ["EC", "SHA-512"],
};
const CURVAS = { "1.2.840.10045.3.1.7": ["P-256", 32], "1.3.132.0.34": ["P-384", 48], "1.3.132.0.35": ["P-521", 66] };

function curvaDe(spki) {
  const [alg] = hijos(der(spki));
  const partes = hijos(alg);
  return partes.length > 1 && partes[1].tag === 6 ? CURVAS[oid(partes[1])] : null;
}

function firmaEcCruda(sigDer, tam) {                     // ECDSA DER (r, s) -> r||s como lo pide WebCrypto
  const [r, s] = hijos(der(sigDer)).map(valor);
  const out = new Uint8Array(2 * tam);
  const poner = (v, o) => { const x = v.subarray(Math.max(0, v.length - tam)); out.set(x, o + tam - x.length); };
  poner(r, 0); poner(s, tam);
  return out;
}

async function firmadoPor(hijo, padre) {
  const a = ALG[hijo.algoritmo];
  if (!a) throw new Error(`algoritmo de firma no soportado: ${hijo.algoritmo}`);
  if (a[0] === "RSA") {
    const k = await subtle.importKey("spki", padre.spki, { name: "RSASSA-PKCS1-v1_5", hash: a[1] }, false, ["verify"]);
    return subtle.verify("RSASSA-PKCS1-v1_5", k, hijo.firma, hijo.tbs);
  }
  const curva = curvaDe(padre.spki);
  if (!curva) throw new Error("curva no soportada");
  const k = await subtle.importKey("spki", padre.spki, { name: "ECDSA", namedCurve: curva[0] }, false, ["verify"]);
  return subtle.verify({ name: "ECDSA", hash: a[1] }, k, firmaEcCruda(hijo.firma, curva[1]), hijo.tbs);
}

// ------------------------------------------------------------------ constancia de llave (KeyDescription)
const OID_CONSTANCIA = "1.3.6.1.4.1.11129.2.1.17";
// etiquetas de AuthorizationList (KeyMint)
const T = { proposito: 1, algoritmo: 2, tamano: 3, digest: 5, relleno: 6, exponente: 200, origen: 702, raizConfianza: 704, idApp: 709 };

function listaAutorizacion(n) {
  const out = {};
  for (const e of hijos(n)) out[e.tag] = hijos(e)[0];   // [tag] EXPLICIT valor
  return out;
}

const conjunto = (n) => (n ? hijos(n).map(entero) : []);

export function leerConstancia(ext) {
  const k = hijos(der(ext));
  const sw = listaAutorizacion(k[6]), hw = listaAutorizacion(k[7]);
  const r = {
    versionConstancia: entero(k[0]), nivelConstancia: entero(k[1]), versionKeymint: entero(k[2]), nivelKeymint: entero(k[3]),
    reto: valor(k[4]),
    propositos: conjunto(hw[T.proposito]), algoritmo: hw[T.algoritmo] ? entero(hw[T.algoritmo]) : null,
    tamano: hw[T.tamano] ? entero(hw[T.tamano]) : null, digests: conjunto(hw[T.digest]), rellenos: conjunto(hw[T.relleno]),
    origen: hw[T.origen] ? entero(hw[T.origen]) : null,
  };
  const rot = hw[T.raizConfianza];
  if (rot) {
    const p = hijos(rot);
    r.bloqueado = valor(p[1])[0] !== 0;
    r.arranque = entero(p[2]);                          // 0 verificado, 1 autofirmado, 2 sin verificar, 3 fallido
  }
  const idApp = sw[T.idApp] || hw[T.idApp];
  if (idApp) {
    const [paquetes, firmas] = hijos(der(valor(idApp)));
    r.paquetes = hijos(paquetes).map((p) => new TextDecoder().decode(valor(hijos(p)[0])));
    r.firmasApp = hijos(firmas).map((f) => hex(valor(f)));
  }
  return r;
}

// ------------------------------------------------------------------ verificación completa
const RAIZ_VIEJA = "f92009e853b6b045";                  // SERIALNUMBER de la raíz RSA de Google (ver la doc de Android)
const ANTES_2021 = Date.UTC(2021, 0, 1);

/**
 * cadena: [hoja, ..., raíz] en DER. raices: certificados DER de Google. revocados: Set de números de serie (hex).
 * paquetes, firmas: lo permitido (firmas = SHA-256 del certificado de firma de la app, en hex).
 * Devuelve { ok: true, constancia, hoja } o { ok: false, motivo }.
 */
export async function verificar(cadena, { raices, revocados, paquetes, firmas, ahora = Date.now() }) {
  if (!Array.isArray(cadena) || cadena.length < 2 || cadena.length > 10) return { ok: false, motivo: "cadena de largo inválido" };
  let certs;
  try { certs = cadena.map(certificado); } catch (e) { return { ok: false, motivo: `certificado ilegible: ${e.message}` }; }
  const raiz = certs[certs.length - 1];
  const spkiRaices = raices.map((r) => certificado(r).spki);
  if (!spkiRaices.some((s) => iguales(s, raiz.spki))) return { ok: false, motivo: "la raíz no es de Google" };
  for (let i = 0; i < certs.length; i++) {
    const padre = certs[Math.min(i + 1, certs.length - 1)];
    let ok = false;
    try { ok = await firmadoPor(certs[i], padre); } catch (e) { return { ok: false, motivo: `firma: ${e.message}` }; }
    if (!ok) return { ok: false, motivo: `firma inválida en el certificado ${i}` };
    if (i < certs.length - 1 && !iguales(certs[i].emisor, padre.sujeto)) return { ok: false, motivo: `emisor no coincide en el certificado ${i}` };
    if (revocados.has(certs[i].serie)) return { ok: false, motivo: `certificado ${i} revocado` };
  }
  // Vigencia: los intermedios con fecha anterior a 2021 bajo la raíz vieja no se revisan (Google pide seguir confiando
  // en ellos); los demás intermedios (p. ej. los de RKP, de vida corta) sí.
  const raizVieja = new TextDecoder("latin1").decode(raiz.sujeto).includes(RAIZ_VIEJA);
  for (let i = 1; i < certs.length - 1; i++) {
    const c = certs[i];
    if (raizVieja && c.desde < ANTES_2021) continue;
    if (ahora < c.desde || ahora > c.hasta) return { ok: false, motivo: `certificado ${i} vencido o aún no válido` };
  }
  const hoja = certs[0];
  if (certs.slice(1).some((c) => c.extensiones[OID_CONSTANCIA])) return { ok: false, motivo: "constancia fuera de la hoja" };
  const ext = hoja.extensiones[OID_CONSTANCIA];
  if (!ext) return { ok: false, motivo: "sin constancia de llave" };
  let k;
  try { k = leerConstancia(ext); } catch (e) { return { ok: false, motivo: `constancia ilegible: ${e.message}` }; }
  const hw = (n) => n === 1 || n === 2;                 // 1 = TEE, 2 = StrongBox (0 = software: no)
  if (!hw(k.nivelConstancia) || !hw(k.nivelKeymint)) return { ok: false, motivo: "la llave no está en hardware" };
  if (k.origen !== 0) return { ok: false, motivo: "la llave no se generó en el teléfono" };
  if (k.bloqueado !== true || k.arranque !== 0) return { ok: false, motivo: "teléfono modificado (bootloader o arranque)" };
  if (k.algoritmo !== 1 || !(k.tamano >= 2048)) return { ok: false, motivo: "se pide una llave RSA de 2048 bits o más" };
  if (!k.propositos.includes(1) || !k.rellenos.includes(2) || !k.digests.includes(4)) {
    return { ok: false, motivo: "la llave debe permitir descifrar con OAEP y SHA-256" };
  }
  if (!k.paquetes || !k.paquetes.length || !k.paquetes.every((p) => paquetes.includes(p))) return { ok: false, motivo: "no es la app Surco" };
  if (!k.firmasApp.length || !k.firmasApp.every((f) => firmas.includes(f))) return { ok: false, motivo: "la app no tiene la firma original" };
  return { ok: true, constancia: k, hoja };
}

// ------------------------------------------------------------------ llaves
export async function llaveModelo(maestra, version) {
  const base = await subtle.importKey("raw", maestra, "HKDF", false, ["deriveBits"]);
  const bits = await subtle.deriveBits({ name: "HKDF", hash: "SHA-256", salt: enc.encode("surco-ia-modelo"), info: enc.encode(`modelo:${version}`) }, base, 256);
  return new Uint8Array(bits);
}

async function sha(nombre, datos) { return new Uint8Array(await subtle.digest(nombre, datos)); }

async function mgf1Sha1(semilla, largo) {
  const out = new Uint8Array(largo);
  for (let c = 0, o = 0; o < largo; c++) {
    const entrada = new Uint8Array(semilla.length + 4);
    entrada.set(semilla); new DataView(entrada.buffer).setUint32(semilla.length, c);
    const h = await sha("SHA-1", entrada);
    out.set(h.subarray(0, Math.min(h.length, largo - o)), o); o += h.length;
  }
  return out;
}

function potMod(b, e, m) {
  let r = 1n; b %= m;
  for (; e > 0n; e >>= 1n) { if (e & 1n) r = (r * b) % m; b = (b * b) % m; }
  return r;
}

/** RSA-OAEP con SHA-256 y MGF1-SHA1: lo que descifra el Keystore de Android en todas las versiones
 *  (Cipher "RSA/ECB/OAEPWithSHA-256AndMGF1Padding" + OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA1,...)). */
export async function cifrarOaep(spki, mensaje) {
  const [, bits] = hijos(der(spki));
  const [nN, eN] = hijos(der(valor(bits).subarray(1)));
  const n = bigEntero(valor(nN)), e = bigEntero(valor(eN));
  const k = Math.ceil(n.toString(16).length / 2), hLen = 32;
  if (mensaje.length > k - 2 * hLen - 2) throw new Error("mensaje demasiado largo para OAEP");
  const db = new Uint8Array(k - hLen - 1);
  db.set(await sha("SHA-256", new Uint8Array(0)));
  db[db.length - mensaje.length - 1] = 1; db.set(mensaje, db.length - mensaje.length);
  const semilla = crypto.getRandomValues(new Uint8Array(hLen));
  const mdb = await mgf1Sha1(semilla, db.length);
  for (let i = 0; i < db.length; i++) db[i] ^= mdb[i];
  const msem = await mgf1Sha1(db, hLen);
  for (let i = 0; i < hLen; i++) semilla[i] ^= msem[i];
  const em = new Uint8Array(k); em.set(semilla, 1); em.set(db, 1 + hLen);
  let c = potMod(bigEntero(em), e, n).toString(16).padStart(2 * k, "0");
  const out = new Uint8Array(k);
  for (let i = 0; i < k; i++) out[i] = parseInt(c.substr(2 * i, 2), 16);
  return out;
}
