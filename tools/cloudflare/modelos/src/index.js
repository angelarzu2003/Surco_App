// Espejo de los modelos de IA de Surco en R2.
//   GET/HEAD /ia-completo-v3/mapa.bin   (acepta Range: la app baja los archivos grandes en pedazos)
//   Con "Authorization: Bearer <SUBIDA>": subir (entero o en partes), listar y borrar. Lo usa subir.mjs.
const KEY = /^ia-(ligero|completo)-v\d+\/[A-Za-z0-9._-]+$/;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const key = decodeURIComponent(url.pathname.slice(1));
    const action = url.searchParams.get("accion");
    if (!action && (request.method === "GET" || request.method === "HEAD")) return serve(request, env, key);
    if (!(await authorized(request, env))) return new Response("no", { status: 403 });
    if (action === "lista") {
      const listed = await env.MODELOS.list({ prefix: url.searchParams.get("prefijo") || undefined });
      return json(listed.objects.map((o) => ({ key: o.key, size: o.size })));
    }
    if (!KEY.test(key)) return new Response("nombre no válido", { status: 400 });
    const id = url.searchParams.get("id");
    switch (`${request.method} ${action}`) {
      case "PUT entero":
        return json({ size: (await env.MODELOS.put(key, request.body)).size });
      case "POST empezar":
        return json({ id: (await env.MODELOS.createMultipartUpload(key)).uploadId });
      case "PUT parte": {
        const part = await env.MODELOS.resumeMultipartUpload(key, id).uploadPart(Number(url.searchParams.get("n")), request.body);
        return json(part);
      }
      case "POST terminar":
        return json({ size: (await env.MODELOS.resumeMultipartUpload(key, id).complete(await request.json())).size });
      case "DELETE borrar":
        await env.MODELOS.delete(key);
        return json({ borrado: key });
      default:
        return new Response("acción desconocida", { status: 400 });
    }
  },
};

async function serve(request, env, key) {
  if (!KEY.test(key)) return new Response("no existe", { status: 404 });
  const range = parseRange(request.headers.get("range"));
  if (range === null) return new Response("rango no válido", { status: 416 });
  const object = request.method === "HEAD" ? await env.MODELOS.head(key) : await env.MODELOS.get(key, range ? { range } : {});
  if (!object) return new Response("no existe", { status: 404 });
  const headers = new Headers({
    "content-type": "application/octet-stream",
    "accept-ranges": "bytes",
    etag: object.httpEtag,
    "cache-control": "public, max-age=31536000, immutable",
  });
  if (!range || request.method === "HEAD") {
    headers.set("content-length", String(object.size));
    return new Response(request.method === "HEAD" ? null : object.body, { headers });
  }
  const offset = object.range?.offset ?? (range.suffix !== undefined ? object.size - range.suffix : range.offset);
  const length = object.range?.length ?? object.size - offset;
  if (offset >= object.size) return new Response("rango fuera del archivo", { status: 416, headers: { "content-range": `bytes */${object.size}` } });
  headers.set("content-range", `bytes ${offset}-${offset + length - 1}/${object.size}`);
  headers.set("content-length", String(length));
  return new Response(object.body, { status: 206, headers });
}

/** undefined = sin Range; null = Range que no se entiende; si no, lo que R2 espera. */
function parseRange(header) {
  if (!header) return undefined;
  const match = /^bytes=(\d*)-(\d*)$/.exec(header.trim());
  if (!match || (match[1] === "" && match[2] === "")) return null;
  if (match[1] === "") return { suffix: Number(match[2]) };
  const offset = Number(match[1]);
  if (match[2] === "") return { offset };
  const end = Number(match[2]);
  return end < offset ? null : { offset, length: end - offset + 1 };
}

async function authorized(request, env) {
  const given = (request.headers.get("authorization") || "").replace(/^Bearer /, "");
  if (!env.SUBIDA || !given) return false;
  const a = new TextEncoder().encode(given);
  const b = new TextEncoder().encode(env.SUBIDA);
  return a.length === b.length && crypto.subtle.timingSafeEqual(a, b);
}

function json(value) {
  return new Response(JSON.stringify(value), { headers: { "content-type": "application/json" } });
}
