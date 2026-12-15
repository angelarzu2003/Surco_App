#!/usr/bin/env bash
# Publica la IA completa v3 cifrada (2026-12-10-paso640k-nuevas-cifrado). Desde Git Bash:  bash app/release/publicar-ia-completo-v3.sh
set -euo pipefail
export PYTHONIOENCODING=utf-8
cd "$(dirname "$0")/../.."
: "${JAVA_HOME:=/c/Program Files/Android/Android Studio/jbr}"; export JAVA_HOME
TOKEN="${SURCO_PUBLISH_TOKEN:-$(printf "protocol=https\nhost=github.com\n\n" | git credential fill 2>/dev/null | sed -n 's/^password=//p')}"
[ -n "$TOKEN" ] || { echo "No hay token."; exit 1; }
export GH_TOKEN_PUBLISH="$TOKEN"
python -I tools/publicar_ia.py completo 3 "F:/IA/celular/2026-12-10-paso640k-nuevas-cifrado/ia" app/release/notas-ia-completo-v3.md
