"""Sube un APK ya comprobado a sonora-releases con el formato que leen los teléfonos (ADR 0027 y 0028).

Uso: publicar_release.py <tag vX.Y.Z> <apk> <notas: archivo o texto> [rollout 1-100] [minima X.Y.Z]
El token viene por la variable GH_TOKEN_PUBLISH y nunca se imprime.

- El APK va en un pre-release "<tag>-instalar" (borrador primero, público cuando el archivo ya está completo).
- El Release "<tag>" queda como el último, SIN APK adjunto: si lo llevara, la 1.7.1 lo bajaría y Android lo rechazaría.
- Notas: "**Descargar:** [Sonora-X.apk](enlace)" en la primera línea, luego las mejoras (lo único que muestra el cuadro
  de la app), "<!-- solo-pagina -->", las marcas de rollout/mínima y los pasos para quien viene de la 1.7.1.
"""
import hashlib
import json
import os
import re
import sys
import urllib.error
import urllib.request

REPO = "angelarzu2003/sonora-releases"
API = f"https://api.github.com/repos/{REPO}"
LEGACY_STEPS = (
    "Si todavía tienes la 1.7.1: 1) en Sonora, Ajustes → Tus datos → Exportar Me gusta y listas, y guárdalo en Descargas; "
    "2) desinstala Sonora; 3) instala el archivo de arriba; 4) ábrela y elige tu respaldo."
)


def call(method, url, data=None, content_type="application/json; charset=utf-8"):
    headers = {
        "Authorization": f"Bearer {os.environ['GH_TOKEN_PUBLISH']}",
        "Accept": "application/vnd.github+json",
        "Content-Type": content_type,
    }
    with urllib.request.urlopen(urllib.request.Request(url, data=data, method=method, headers=headers), timeout=600) as response:
        body = response.read()
    return json.loads(body) if body else {}


def payload(values):
    return json.dumps(values, ensure_ascii=True).encode()


def release_by_tag(tag):
    try:
        return call("GET", f"{API}/releases/tags/{tag}")
    except urllib.error.HTTPError as error:
        if error.code == 404:
            return None
        raise


def main():
    tag, apk, notes_arg = sys.argv[1:4]
    rollout = sys.argv[4] if len(sys.argv) > 4 else ""
    minimum = sys.argv[5] if len(sys.argv) > 5 else ""
    version = tag.removeprefix("v")
    name = f"Sonora-{version}.apk"
    install_tag = f"{tag}-instalar"
    download = f"https://github.com/{REPO}/releases/download/{install_tag}/{name}"
    if os.path.isfile(notes_arg):
        with open(notes_arg, encoding="utf-8") as handle:
            notes = handle.read().strip()
    else:
        notes = notes_arg.strip()
    if rollout and not (rollout.isdigit() and 1 <= int(rollout) <= 100):
        sys.exit("ROLLOUT debe ser un número de 1 a 100")
    if minimum and not re.fullmatch(r"\d+(\.\d+)*", minimum):
        sys.exit("MINIMA debe ser una versión como 1.8.7")
    if release_by_tag(tag):
        sys.exit(f"{tag} ya está publicada. Sube versionCode/versionName en app/build.gradle.kts.")

    with open(apk, "rb") as handle:
        data = handle.read()
    holder = release_by_tag(install_tag) or call("POST", f"{API}/releases", payload({
        "tag_name": install_tag, "name": f"Sonora {version}: archivo de instalación",
        "body": f"Archivo de [Sonora {version}](https://github.com/{REPO}/releases/tag/{tag}).", "draft": True, "prerelease": True,
    }))
    if not any(asset["name"] == name for asset in holder.get("assets", [])):
        uploaded = call("POST", f"https://uploads.github.com/repos/{REPO}/releases/{holder['id']}/assets?name={name}", data,
                        "application/vnd.android.package-archive")
        if uploaded.get("size") != len(data):
            sys.exit("El archivo subido no mide lo mismo; no se crea el Release principal")
    call("PATCH", f"{API}/releases/{holder['id']}", payload({"draft": False, "prerelease": True, "make_latest": "false"}))
    with urllib.request.urlopen(urllib.request.Request(download, method="HEAD"), timeout=120) as check:
        if check.status != 200:
            sys.exit("El APK del pre-release no responde; no se crea el Release principal")

    markers = (f"\n<!-- rollout: {rollout} -->" if rollout else "") + (f"\n<!-- minima: {minimum} -->" if minimum else "")
    body = f"**Descargar:** [{name}]({download})\n\n{notes}\n\n<!-- solo-pagina -->{markers}\n\n{LEGACY_STEPS}"
    main_release = call("POST", f"{API}/releases", payload({"tag_name": tag, "name": f"Sonora {version}", "body": body, "make_latest": "true"}))
    print("Release:", main_release["html_url"])
    print("APK:", download)
    print("sha256:", hashlib.sha256(data).hexdigest())


main()
