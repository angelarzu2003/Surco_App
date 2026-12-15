// Formato 2 del cifrado (ADR 0042 de la app): cada teléfono recibe sus propias torres, cifradas con una llave al azar
// que solo tiene él (opción A), y queda anotado en el registro de teléfonos (opción C).
//
// Archivo de una torre (igual en GitHub y en el teléfono; cambia solo la llave):
//   "SURCOENC" | 0x01 | nonce (12) | AES-256-GCM(datos) | etiqueta (16)     AAD = "<version>/<archivo>"
// Respuesta de POST /torres (binaria):
//   "SURCOTOR" | 0x01 | u32 largo | llave envuelta (RSA-OAEP para la llave del teléfono)
//              | u8 cuántas | por cada una: u8 largo | nombre (ASCII) | u32 largo | torre cifrada con la llave nueva
const { subtle } = globalThis.crypto;
const enc = new TextEncoder();
const MAGIA = enc.encode("SURCOENC");
const PAQUETE = enc.encode("SURCOTOR");
const CABECERA = 9 + 12;

/** Descifra una torre del formato de arriba con [llave] (bytes de la AES-256). Lanza si la llave o el AAD no son. */
export async function abrirTorre(datos, llave, aad) {
  if (datos.length < CABECERA + 16 || !MAGIA.every((b, i) => datos[i] === b) || datos[8] !== 1) throw new Error("no es una torre cifrada");
  const k = await subtle.importKey("raw", llave, "AES-GCM", false, ["decrypt"]);
  const claro = await subtle.decrypt({ name: "AES-GCM", iv: datos.subarray(9, CABECERA), additionalData: enc.encode(aad) }, k, datos.subarray(CABECERA));
  return new Uint8Array(claro);
}

/** Cifra [claro] con [llave] (CryptoKey AES-GCM) en el mismo formato, con un nonce nuevo. */
export async function cifrarTorre(claro, llave, aad) {
  const nonce = crypto.getRandomValues(new Uint8Array(12));
  const c = new Uint8Array(await subtle.encrypt({ name: "AES-GCM", iv: nonce, additionalData: enc.encode(aad) }, llave, claro));
  const out = new Uint8Array(CABECERA + c.length);
  out.set(MAGIA); out[8] = 1; out.set(nonce, 9); out.set(c, CABECERA);
  return out;
}

/** El paquete binario de la respuesta. */
export function armarPaquete(envuelta, torres) {
  const largo = 8 + 1 + 4 + envuelta.length + 1 + torres.reduce((s, t) => s + 1 + t.nombre.length + 4 + t.datos.length, 0);
  const out = new Uint8Array(largo);
  const v = new DataView(out.buffer);
  let o = 0;
  out.set(PAQUETE, o); o += 8;
  out[o++] = 1;
  v.setUint32(o, envuelta.length); o += 4; out.set(envuelta, o); o += envuelta.length;
  out[o++] = torres.length;
  for (const t of torres) {
    const nombre = enc.encode(t.nombre);
    out[o++] = nombre.length; out.set(nombre, o); o += nombre.length;
    v.setUint32(o, t.datos.length); o += 4; out.set(t.datos, o); o += t.datos.length;
  }
  return out;
}

/** Id del teléfono para el registro: SHA-256 de la llave pública de su chip (cambia si se reinstala la app). */
export async function idTelefono(spki) {
  const h = new Uint8Array(await subtle.digest("SHA-256", spki));
  return Array.from(h, (b) => b.toString(16).padStart(2, "0")).join("");
}

export const LIMITE_DIA = 10;
export const NUEVOS_DIA = 300;

/**
 * Registro de teléfonos (opción C) en KV: `tel:<id>` con lo que se sabe de cada uno, y `nuevos:<día>` para el tope de
 * teléfonos nuevos por día. Sin KV configurado no se registra nada. Nunca guarda datos personales.
 */
export async function registrar(kv, id, info, ahora = Date.now()) {
  if (!kv) return { ok: true };
  const iso = new Date(ahora).toISOString();
  const dia = iso.slice(0, 10);
  const clave = `tel:${id}`;
  const antes = JSON.parse((await kv.get(clave)) || "null");
  if (antes?.bloqueado) return { ok: false, estado: 403, motivo: "este teléfono está bloqueado" };
  if (!antes) {
    const claveNuevos = `nuevos:${dia}`;
    const nuevos = Number((await kv.get(claveNuevos)) || 0);
    if (nuevos >= NUEVOS_DIA) return { ok: false, estado: 429, motivo: "demasiados teléfonos nuevos hoy: intenta mañana" };
    await kv.put(claveNuevos, String(nuevos + 1), { expirationTtl: 3 * 86400 });
  }
  const pedidosHoy = antes?.dia === dia ? antes.pedidosHoy : 0;
  if (pedidosHoy >= LIMITE_DIA) return { ok: false, estado: 429, motivo: "demasiados pedidos de este teléfono hoy" };
  const ahoraRegistro = {
    paquete: info.paquete, nivel: info.nivel, version: info.version,
    primera: antes?.primera || iso, ultima: iso, pedidos: (antes?.pedidos || 0) + 1, dia, pedidosHoy: pedidosHoy + 1, bloqueado: false,
  };
  await kv.put(clave, JSON.stringify(ahoraRegistro));
  return { ok: true, nuevo: !antes };
}
