#!/usr/bin/env bash
# Publica Surco 2.0.110 (sin modelo de IA nuevo). Correr desde Git Bash:  bash docs/publicaciones/publicar-2.0.110.sh
set -euo pipefail
export PYTHONIOENCODING=utf-8
cd "$(dirname "$0")/../.."
TOKEN="${SURCO_PUBLISH_TOKEN:-$(printf "protocol=https\nhost=github.com\n\n" | git credential fill 2>/dev/null | sed -n 's/^password=//p')}"
[ -n "$TOKEN" ] || { echo "No hay token."; exit 1; }
export GH_TOKEN_PUBLISH="$TOKEN"
APK=/d/App-Sonara/Surco-2.0.110.apk
TOOLS=$(ls -d /d/android/build-tools/* | sort -V | tail -1)
python -I tools/comprobar_apk.py "$APK" "$TOOLS" 20546b8c36d782935d4641b139a1e3da18115dbb9c8f116862956f361d7131d8 2.0.110 310
python -I tools/publicar_release.py v2.0.110 "$APK" docs/publicaciones/notas-2.0.110.md
echo "Listo: Surco 2.0.110 publicada (no se borró nada)."
