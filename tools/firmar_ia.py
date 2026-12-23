"""Pone las firmas que falten a los modelos de IA ya publicados en sonora-releases (desde Surco 2.0.87 la app no baja un
modelo sin manifiesto firmado; los que ya están en el teléfono siguen funcionando).

Uso: firmar_ia.py            (todos los ia-ligero-v* / ia-completo-v* publicados a los que les falte alguna firma)
- Sin manifiesto.firma: se firma el manifiesto publicado.
- Con manifiesto.firma de antes de la doble firma (ADR 0044) y con la llave ML-DSA creada: se reemplaza por uno con las
  dos, solo si el de antes lo firmó la misma llave y el manifiesto no cambió. Así no se avala un modelo alterado.
El token viene por la variable GH_TOKEN_PUBLISH y nunca se imprime. La llave, como en publicar_ia.py.
"""
import json
import os
import re
import sys
import tempfile
import urllib.request

from publicar_ia import API, SIGNATURE, call, sign, upload

TAG = re.compile(r"^ia-(ligero|completo)-v\d+$")


def fetch(asset):
    with urllib.request.urlopen(asset["browser_download_url"], timeout=120) as response:
        content = response.read()
    if len(content) != asset["size"]:
        sys.exit(f"{asset['name']} llegó incompleto")
    return content


def is_double(envelope):
    return "mldsaSignature" in envelope


def same_origin(old, new):
    """La firma Ed25519 siempre da lo mismo con la misma llave y el mismo contenido: si coincide, la de antes era auténtica."""
    return old["payload"] == new["payload"] and old["signature"] == new["signature"]


def main():
    releases = [r for r in call("GET", f"{API}/releases?per_page=100") if TAG.match(r.get("tag_name", "")) and not r.get("draft")]
    if not releases:
        sys.exit("no hay modelos publicados")
    for release in releases:
        tag = release["tag_name"]
        names = {asset["name"]: asset for asset in release.get("assets", [])}
        old = json.loads(fetch(names[SIGNATURE])) if SIGNATURE in names else None
        if old is not None and is_double(old):
            print(f"{tag}: ya tenía las dos firmas")
            continue
        manifest = names.get("manifiesto.json")
        if manifest is None:
            print(f"{tag}: no tiene manifiesto.json, se salta")
            continue
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "manifiesto.json")
            with open(path, "wb") as handle:
                handle.write(fetch(manifest))
            signed = os.path.join(folder, SIGNATURE)
            sign(path, signed)
            with open(signed, encoding="utf-8") as handle:
                new = json.load(handle)
            if old is not None and not same_origin(old, new):
                sys.exit(f"{tag}: el manifiesto o su firma no son los que se publicaron con esta llave. No se toca: revísalo.")
            if old is not None and not is_double(new):
                print(f"{tag}: ya tenía firma")
                continue
            upload(release, folder, SIGNATURE)
        print(f"{tag}: firmado")


if __name__ == "__main__":
    main()
