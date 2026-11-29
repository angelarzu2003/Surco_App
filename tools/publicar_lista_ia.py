"""Publica (o reemplaza) la lista de artistas de música hecha con IA en sonora-releases (ADR 0035).

Uso: publicar_lista_ia.py <archivo .txt>
Un artista por línea; las líneas que empiezan con "#" son comentarios. Los teléfonos la bajan una vez al día y nunca
recomiendan a esos artistas, tengan o no un modelo de IA. El token viene por la variable GH_TOKEN_PUBLISH.

Queda en el pre-release "ia-artistas" (el aviso de versiones de la app no lo ve), archivo "artistas-ia.txt".
"""
import json
import os
import sys
import urllib.error
import urllib.request

REPO = "angelarzu2003/sonora-releases"
API = f"https://api.github.com/repos/{REPO}"
TAG = "ia-artistas"
NAME = "artistas-ia.txt"


def call(method, url, data=None, content_type="application/json; charset=utf-8"):
    headers = {
        "Authorization": f"Bearer {os.environ['GH_TOKEN_PUBLISH']}",
        "Accept": "application/vnd.github+json",
        "Content-Type": content_type,
    }
    with urllib.request.urlopen(urllib.request.Request(url, data=data, method=method, headers=headers), timeout=120) as response:
        body = response.read()
    return json.loads(body) if body else {}


def main():
    with open(sys.argv[1], "rb") as handle:
        data = handle.read()
    artists = [line.strip() for line in data.decode("utf-8").splitlines() if line.strip() and not line.strip().startswith("#")]
    if not artists:
        sys.exit("la lista está vacía")
    try:
        release = call("GET", f"{API}/releases/tags/{TAG}")
    except urllib.error.HTTPError as error:
        if error.code != 404:
            raise
        release = call("POST", f"{API}/releases", json.dumps({
            "tag_name": TAG, "name": "Lista de artistas de música hecha con IA",
            "body": "Surco nunca recomienda a estos artistas. Un artista por línea.",
            "prerelease": True, "make_latest": "false",
        }).encode())
    for asset in release.get("assets", []):
        if asset["name"] == NAME:
            call("DELETE", f"{API}/releases/assets/{asset['id']}")
    uploaded = call("POST", f"https://uploads.github.com/repos/{REPO}/releases/{release['id']}/assets?name={NAME}", data,
                    "text/plain; charset=utf-8")
    if uploaded.get("size") != len(data):
        sys.exit("GitHub no recibió el archivo completo; vuelve a correrlo")
    print(f"Publicada la lista con {len(artists)} artistas: https://github.com/{REPO}/releases/tag/{TAG}")


if __name__ == "__main__":
    main()
