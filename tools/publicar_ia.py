"""Sube un modelo de IA de recomendaciones a sonora-releases (ADR 0035).

Uso: publicar_ia.py <ligero|completo> <número de versión> <carpeta ia/> <notas: archivo o texto>
El token viene por la variable GH_TOKEN_PUBLISH y nunca se imprime.

- Antes de subir nada comprueba que cada archivo coincide con su sha256 y su tamaño del manifiesto.
- Queda como pre-release "ia-<modelo>-v<N>" (borrador mientras se sube; público solo cuando están todos completos).
  Así el aviso de versiones de la app no lo confunde con una versión de Surco, y nunca se ve a medias.
- Si se corta, volver a correrlo sigue: lo que ya subió completo no se vuelve a subir.
- Las notas son lo que la app muestra en "Más información" → "Qué trae la última versión": en palabras simples.
- Firma el manifiesto (manifiesto.firma) con las llaves de la política de fuentes: la app no baja un modelo sin firma.
  La llave se busca en SONORA_LLAVE_FIRMA o en ~/.sonora/politica-fuentes.pk8 (en Windows, la carpeta del usuario); la
  ML-DSA, si ya existe, en la misma carpeta (ADR 0044).
"""
import hashlib
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request

REPO = "angelarzu2003/sonora-releases"
API = f"https://api.github.com/repos/{REPO}"
UPLOADS = f"https://uploads.github.com/repos/{REPO}"
FILES = ["manifiesto.json", "usuario.tflite", "cancion.tflite", "mapa.bin", "canciones.db", "prueba.json"]
TYPES = {".json": "application/json"}
SIGNATURE = "manifiesto.firma"
JAVA = os.path.join(os.environ.get("JAVA_HOME", r"C:\Program Files\Android\Android Studio\jbr"), "bin", "java")
SIGNER = os.path.join(os.path.dirname(os.path.abspath(__file__)), "politica-fuentes", "PoliticaFuentes.java")


def sign(manifest_path, output_path):
    """Escribe el sobre firmado del manifiesto (el mismo formato que la política de fuentes)."""
    key = os.environ.get("SONORA_LLAVE_FIRMA") or os.path.join(os.path.expanduser("~"), ".sonora", "politica-fuentes.pk8")
    if not os.path.isfile(key):
        sys.exit(f"no está la llave de firma: {key}")
    subprocess.run([JAVA, SIGNER, "firmar", key, manifest_path, output_path], check=True)


def call(method, url, data=None, content_type="application/json; charset=utf-8", length=None):
    headers = {
        "Authorization": f"Bearer {os.environ['GH_TOKEN_PUBLISH']}",
        "Accept": "application/vnd.github+json",
        "Content-Type": content_type,
    }
    if length is not None:
        headers["Content-Length"] = str(length)
    request = urllib.request.Request(url, data=data, method=method, headers=headers)
    with urllib.request.urlopen(request, timeout=600) as response:
        body = response.read()
    return json.loads(body) if body else {}


def payload(values):
    return json.dumps(values, ensure_ascii=True).encode()


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        for block in iter(lambda: handle.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def check(folder):
    """Cada archivo existe y coincide con el manifiesto (los obligatorios; prueba.json también si está)."""
    with open(os.path.join(folder, "manifiesto.json"), encoding="utf-8") as handle:
        manifest = json.load(handle)
    if manifest.get("formato") != 1:
        sys.exit(f"formato {manifest.get('formato')} desconocido: la app solo entiende el 1")
    files = manifest.get("archivos", {})
    for name in FILES[1:]:
        path = os.path.join(folder, name)
        info = files.get(name)
        if not os.path.isfile(path) or info is None:
            sys.exit(f"falta {name} (o no está en el manifiesto)")
        if os.path.getsize(path) != info["bytes"]:
            sys.exit(f"{name}: pesa {os.path.getsize(path)} y el manifiesto dice {info['bytes']}")
        print(f"comprobando {name}…", flush=True)
        if sha256(path) != info["sha256"].lower():
            sys.exit(f"{name}: el sha256 no coincide con el manifiesto")
    return manifest


def release(tag, version_name, notes):
    try:
        found = call("GET", f"{API}/releases/tags/{tag}")
    except urllib.error.HTTPError as error:
        if error.code != 404:
            raise
        found = None
    if found is None:
        # Un borrador no aparece por etiqueta: se busca en la lista.
        found = next((r for r in call("GET", f"{API}/releases?per_page=100") if r.get("tag_name") == tag), None)
    if found and not found.get("draft"):
        sys.exit(f"{tag} ya está publicado. Usa el número siguiente.")
    return found or call("POST", f"{API}/releases", payload({
        "tag_name": tag, "name": version_name, "body": notes, "draft": True, "prerelease": True, "make_latest": "false",
    }))


def upload(holder, folder, name):
    path = os.path.join(folder, name)
    size = os.path.getsize(path)
    for asset in holder.get("assets", []):
        if asset["name"] == name:
            if asset["size"] == size and asset.get("state") == "uploaded":
                print(f"{name}: ya estaba", flush=True)
                return
            call("DELETE", f"{API}/releases/assets/{asset['id']}")
    print(f"subiendo {name} ({size / 1e6:.0f} MB)…", flush=True)
    kind = TYPES.get(os.path.splitext(name)[1], "application/octet-stream")
    with open(path, "rb") as handle:
        uploaded = call("POST", f"{UPLOADS}/releases/{holder['id']}/assets?name={name}", handle, kind, length=size)
    if uploaded.get("size") != size:
        sys.exit(f"{name}: GitHub recibió {uploaded.get('size')} de {size} bytes; vuelve a correrlo")


def main():
    variant, number, folder, notes_arg = sys.argv[1:5]
    if variant not in ("ligero", "completo") or not number.isdigit():
        sys.exit("uso: publicar_ia.py <ligero|completo> <número> <carpeta ia/> <notas>")
    if os.path.isfile(notes_arg):
        with open(notes_arg, encoding="utf-8") as handle:
            notes = handle.read().strip()
    else:
        notes = notes_arg.strip()
    manifest = check(folder)
    sign(os.path.join(folder, "manifiesto.json"), os.path.join(folder, SIGNATURE))
    tag = f"ia-{variant}-v{number}"
    holder = release(tag, f"IA {variant} v{number} ({manifest.get('version')})", notes)
    for name in FILES + [SIGNATURE]:
        upload(holder, folder, name)
    call("PATCH", f"{API}/releases/{holder['id']}", payload({"draft": False, "prerelease": True, "make_latest": "false"}))
    print(f"Publicado {tag}: https://github.com/{REPO}/releases/tag/{tag}")


if __name__ == "__main__":
    main()
