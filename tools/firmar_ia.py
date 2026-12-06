"""Agrega manifiesto.firma a los modelos de IA ya publicados en sonora-releases (desde Surco 2.0.87 la app no baja un
modelo sin manifiesto firmado; los que ya están en el teléfono siguen funcionando).

Uso: firmar_ia.py            (todos los ia-ligero-v* / ia-completo-v* publicados que no tengan firma)
El token viene por la variable GH_TOKEN_PUBLISH y nunca se imprime. La llave, como en publicar_ia.py.
"""
import os
import re
import sys
import tempfile
import urllib.request

from publicar_ia import API, SIGNATURE, call, sign, upload

TAG = re.compile(r"^ia-(ligero|completo)-v\d+$")


def main():
    releases = [r for r in call("GET", f"{API}/releases?per_page=100") if TAG.match(r.get("tag_name", "")) and not r.get("draft")]
    if not releases:
        sys.exit("no hay modelos publicados")
    for release in releases:
        tag = release["tag_name"]
        names = {asset["name"]: asset for asset in release.get("assets", [])}
        if SIGNATURE in names:
            print(f"{tag}: ya tenía firma")
            continue
        manifest = names.get("manifiesto.json")
        if manifest is None:
            print(f"{tag}: no tiene manifiesto.json, se salta")
            continue
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "manifiesto.json")
            with urllib.request.urlopen(manifest["browser_download_url"], timeout=120) as response, open(path, "wb") as handle:
                handle.write(response.read())
            if os.path.getsize(path) != manifest["size"]:
                sys.exit(f"{tag}: el manifiesto llegó incompleto")
            sign(path, os.path.join(folder, SIGNATURE))
            upload(release, folder, SIGNATURE)
        print(f"{tag}: firmado")


if __name__ == "__main__":
    main()
