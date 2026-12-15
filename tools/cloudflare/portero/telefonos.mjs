// Registro de teléfonos del portero (opción C). Desde F:\IA\portero:
//   node telefonos.mjs                  lista los teléfonos (id corto, app, chip, versión del modelo, primera/última vez, pedidos)
//   node telefonos.mjs bloquear <id>    ese teléfono ya no recibe modelos (su IA se apaga; lo demás de Surco sigue)
//   node telefonos.mjs desbloquear <id>
// El id es la huella de la llave del chip del teléfono: si reinstalan la app, aparece como uno nuevo.
import { execFileSync } from "node:child_process";
const W = ["node_modules/wrangler/bin/wrangler.js"];
const kv = (...a) => execFileSync(process.execPath, [...W, "kv", ...a, "--binding", "TELEFONOS", "--remote"], {
  encoding: "utf8", env: { ...process.env, WRANGLER_HIDE_BANNER: "true" },
});
const NIVEL = ["software", "TEE", "StrongBox"];
const [accion, idCorto] = process.argv.slice(2);

const claves = JSON.parse(kv("key", "list", "--prefix", "tel:")).map((k) => k.name);
if (!accion) {
  if (!claves.length) console.log("Todavía no hay teléfonos registrados.");
  for (const clave of claves) {
    const t = JSON.parse(kv("key", "get", clave));
    const app = t.paquete?.endsWith(".experimental") ? "Exp" : "estable";
    console.log(`${clave.slice(4, 16)}  ${app.padEnd(7)} ${(NIVEL[t.nivel] || "?").padEnd(9)} ${t.version}  ` +
      `${t.primera.slice(0, 10)} → ${t.ultima.slice(0, 10)}  ${t.pedidos} pedidos${t.bloqueado ? "  BLOQUEADO" : ""}`);
  }
} else if (accion === "bloquear" || accion === "desbloquear") {
  const clave = claves.find((c) => idCorto && c.startsWith(`tel:${idCorto}`));
  if (!clave) { console.error(`No hay un teléfono que empiece con "${idCorto}".`); process.exit(1); }
  const t = JSON.parse(kv("key", "get", clave));
  t.bloqueado = accion === "bloquear";
  kv("key", "put", clave, JSON.stringify(t));
  console.log(`${clave.slice(4, 16)}: ${t.bloqueado ? "bloqueado" : "desbloqueado"}`);
} else {
  console.error("uso: node telefonos.mjs [bloquear|desbloquear <id>]"); process.exit(2);
}
