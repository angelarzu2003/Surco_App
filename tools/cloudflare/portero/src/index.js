// Cloudflare Worker "surco-portero".
// POST /torres {"version": "...", "etiqueta": "ia-completo-v3", "cadena": ["<DER en base64>", ...]}   (formato 2)
//   200 paquete binario (src/torres.js): las torres de ese modelo cifradas con una llave al azar solo para este
//       teléfono, y esa llave envuelta para el chip del teléfono (RSA-OAEP SHA-256, MGF1-SHA1). La llave del modelo
//       nunca sale de aquí.
//   403 {"motivo": "..."}  teléfono rechazado o bloqueado; 429 {"motivo": "..."} demasiados pedidos (reintentar luego)
// POST /llave (formato 1, entregaba la llave del modelo): retirado, 410. Nunca se publicó un modelo con ese formato.
// Registro de teléfonos (opción C): KV "TELEFONOS" (wrangler.toml), ver telefonos.mjs.
// Secretos/variables (wrangler.toml y `wrangler secret put LLAVE_MAESTRA`):
//   LLAVE_MAESTRA  32 bytes en base64 (la misma que usa la PC para cifrar)
//   PAQUETES       "dev.angel.sonora,dev.angel.sonora.experimental"
//   FIRMAS         SHA-256 del certificado de firma de la app, en hex (separadas por coma)
import RAICES from "./raices_google.json";
import { verificar, llaveModelo, cifrarOaep, deBase64, pemACertificados } from "./portero.js";
import { abrirTorre, armarPaquete, cifrarTorre, idTelefono, registrar } from "./torres.js";

const VERSION_OK = /^[A-Za-z0-9._-]{1,64}$/;
const ETIQUETA_OK = /^ia-(ligero|completo)-v\d{1,4}$/;
const REPO = "angelarzu2003/sonora-releases";
const TORRES = ["usuario.tflite", "cancion.tflite"];
const MAX_TORRE = 32 * 1024 * 1024;
const raices = RAICES.flatMap(pemACertificados);
let revocados = null, revocadosHasta = 0;

async function listaRevocados() {
  if (revocados && Date.now() < revocadosHasta) return revocados;
  const r = await fetch("https://android.googleapis.com/attestation/status", { cf: { cacheTtl: 3600 } });
  if (!r.ok) {
    if (revocados) return revocados;                  // sin lista nueva: la última que se tenga
    throw new Error(`lista de revocados: HTTP ${r.status}`);
  }
  const j = await r.json();
  revocados = new Set(Object.keys(j.entries || {}).map((s) => s.toLowerCase().replace(/^0+(?=.)/, "")));
  revocadosHasta = Date.now() + 3600_000;
  return revocados;
}

const json = (cuerpo, estado = 200) =>
  new Response(JSON.stringify(cuerpo), { status: estado, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } });

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    if (url.pathname === "/" && req.method === "GET") return json({ servicio: "surco-portero", ok: true });
    if (url.pathname === "/llave") return json({ motivo: "formato de cifrado viejo: actualiza Surco" }, 410);
    if (url.pathname !== "/torres") return json({ motivo: "no existe" }, 404);
    if (req.method !== "POST") return json({ motivo: "usa POST" }, 405);
    if (Number(req.headers.get("content-length") || 0) > 64 * 1024) return json({ motivo: "petición demasiado grande" }, 413);
    let p;
    try { p = await req.json(); } catch { return json({ motivo: "JSON inválido" }, 400); }
    if (typeof p.version !== "string" || !VERSION_OK.test(p.version)) return json({ motivo: "versión inválida" }, 400);
    if (typeof p.etiqueta !== "string" || !ETIQUETA_OK.test(p.etiqueta)) return json({ motivo: "etiqueta inválida" }, 400);
    if (!Array.isArray(p.cadena) || p.cadena.some((c) => typeof c !== "string")) return json({ motivo: "cadena inválida" }, 400);
    let cadena;
    try { cadena = p.cadena.map(deBase64); } catch { return json({ motivo: "cadena inválida" }, 400); }
    const r = await verificar(cadena, {
      raices,
      revocados: await listaRevocados(),
      paquetes: env.PAQUETES.split(",").map((s) => s.trim()),
      firmas: env.FIRMAS.split(",").map((s) => s.trim().toLowerCase().replace(/:/g, "")),
    });
    if (!r.ok) return json({ motivo: r.motivo }, 403);
    const id = await idTelefono(r.hoja.spki);
    const reg = await registrar(env.TELEFONOS, id, { paquete: r.constancia.paquetes[0], nivel: r.constancia.nivelConstancia, version: p.version });
    if (!reg.ok) return json({ motivo: reg.motivo }, reg.estado);
    const llaveDelModelo = await llaveModelo(deBase64(env.LLAVE_MAESTRA), p.version);
    const nueva = crypto.getRandomValues(new Uint8Array(32));
    const llaveNueva = await crypto.subtle.importKey("raw", nueva, "AES-GCM", false, ["encrypt"]);
    const torres = [];
    for (const nombre of TORRES) {
      // Lo publicado en GitHub (cifrado con la llave del modelo), guardado en la caché de Cloudflare un día.
      const res = await fetch(`https://github.com/${REPO}/releases/download/${p.etiqueta}/${nombre}`, { cf: { cacheTtl: 86400, cacheEverything: true } });
      if (!res.ok) return json({ motivo: `no se pudo leer ${nombre} de ${p.etiqueta} (HTTP ${res.status})` }, 502);
      const datos = new Uint8Array(await res.arrayBuffer());
      if (datos.length > MAX_TORRE) return json({ motivo: `${nombre} demasiado grande` }, 502);
      let claro;
      try { claro = await abrirTorre(datos, llaveDelModelo, `${p.version}/${nombre}`); } catch { return json({ motivo: "la versión no corresponde a esa etiqueta" }, 400); }
      torres.push({ nombre, datos: await cifrarTorre(claro, llaveNueva, `${p.version}/${nombre}`) });
    }
    const envuelta = await cifrarOaep(r.hoja.spki, nueva);
    nueva.fill(0);
    return new Response(armarPaquete(envuelta, torres), {
      headers: { "content-type": "application/octet-stream", "cache-control": "no-store" },
    });
  },
};
