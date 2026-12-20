#!/usr/bin/env bash
# Publica Surco 2.0.105 (sin modelo de IA nuevo). Correr desde Git Bash:  bash docs/publicaciones/publicar-2.0.105.sh
set -euo pipefail
export PYTHONIOENCODING=utf-8
cd "$(dirname "$0")/../.."
TOKEN="${SURCO_PUBLISH_TOKEN:-$(printf "protocol=https\nhost=github.com\n\n" | git credential fill 2>/dev/null | sed -n 's/^password=//p')}"
[ -n "$TOKEN" ] || { echo "No hay token."; exit 1; }
export GH_TOKEN_PUBLISH="$TOKEN"
APK=/d/App-Sonara/Surco-2.0.105.apk
TOOLS=$(ls -d /d/android/build-tools/* | sort -V | tail -1)
python -I tools/comprobar_apk.py "$APK" "$TOOLS" 20546b8c36d782935d4641b139a1e3da18115dbb9c8f116862956f361d7131d8 2.0.105 305
python -I tools/publicar_release.py v2.0.105 "$APK" docs/publicaciones/notas-2.0.105.md
echo "Listo: Surco 2.0.105 publicada."

# Borra las 2 releases más viejas de la app para quedar en 19 (los teléfonos con 2.0.94 solo leen 20 y si no
# dejarían de ver ia-artistas). Solo las releases: las etiquetas de git se quedan.
REPO=angelarzu2003/sonora-releases
borrar() {
  local id
  id=$(curl -fsS -H "Authorization: Bearer $GH_TOKEN_PUBLISH" -H "Accept: application/vnd.github+json"     "https://api.github.com/repos/$REPO/releases/tags/$1" | python -I -c "import json,sys; print(json.load(sys.stdin)['id'])")     || { echo "No encontré $1 (¿ya estaba borrada?)"; return 0; }
  curl -fsS -X DELETE -H "Authorization: Bearer $GH_TOKEN_PUBLISH" -H "Accept: application/vnd.github+json"     "https://api.github.com/repos/$REPO/releases/$id" && echo "Borrada: $1"
}
borrar v2.0.85-instalar
borrar v2.0.85
curl -fsS "https://api.github.com/repos/$REPO/releases?per_page=100"   | python -I -c "import json,sys; r=json.load(sys.stdin); print(len(r), 'releases ahora; ia-artistas entre las primeras 20:', any(x['tag_name']=='ia-artistas' for x in r[:20]))"
