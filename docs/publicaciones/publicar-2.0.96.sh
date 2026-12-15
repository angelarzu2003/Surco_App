#!/usr/bin/env bash
# Publica Surco 2.0.96 (sin modelo de IA nuevo). Correr desde Git Bash:  bash app/release/publicar-2.0.96.sh
set -euo pipefail
export PYTHONIOENCODING=utf-8
cd "$(dirname "$0")/../.."
: "${JAVA_HOME:=/c/Program Files/Android/Android Studio/jbr}"; export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"
TOKEN="${SURCO_PUBLISH_TOKEN:-$(printf "protocol=https\nhost=github.com\n\n" | git credential fill 2>/dev/null | sed -n 's/^password=//p')}"
[ -n "$TOKEN" ] || { echo "No hay token."; exit 1; }
export GH_TOKEN_PUBLISH="$TOKEN"
TOOLS=$(ls -d /f/Android/build-tools/* | sort -V | tail -1)
python -I tools/comprobar_apk.py app/release/Surco-2.0.96.apk "$TOOLS" 20546b8c36d782935d4641b139a1e3da18115dbb9c8f116862956f361d7131d8 2.0.96 296
python -I tools/publicar_release.py v2.0.96 app/release/Surco-2.0.96.apk app/release/notas-2.0.96.md
echo "Listo: Surco 2.0.96 publicada."
