#!/usr/bin/env bash
# Publica Surco 3.0.2 (sin modelo de IA nuevo). Correr desde Git Bash:  bash docs/publicaciones/publicar-3.0.2.sh
set -euo pipefail
export PYTHONIOENCODING=utf-8
cd "$(dirname "$0")/../.."
TOKEN="${SURCO_PUBLISH_TOKEN:-$(printf "protocol=https\nhost=github.com\n\n" | git credential fill 2>/dev/null | sed -n 's/^password=//p')}"
[ -n "$TOKEN" ] || { echo "No hay token."; exit 1; }
export GH_TOKEN_PUBLISH="$TOKEN"
APK=/d/App-Sonara/Surco-3.0.2.apk
# El mismo archivo que se probó y que el dueño tiene en su teléfono, no otro compilado después.
PROBADO=4f7dd91994a112978062c93c3d1a99e8508efff5f07ae6b91e668a2771534fa7
[ "$(sha256sum "$APK" | cut -c1-64)" = "$PROBADO" ] || { echo "Ese APK no es el que se probó."; exit 1; }
TOOLS=$(ls -d /d/android/build-tools/* | sort -V | tail -1)
python -I tools/comprobar_apk.py "$APK" "$TOOLS" 20546b8c36d782935d4641b139a1e3da18115dbb9c8f116862956f361d7131d8 3.0.2 332
python -I tools/publicar_release.py v3.0.2 "$APK" docs/publicaciones/notas-3.0.2.md
echo "Listo: Surco 3.0.2 publicada (no se borró nada)."
