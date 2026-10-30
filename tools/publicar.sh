#!/usr/bin/env bash
# Publica una versión de Sonora para que los teléfonos reciban el aviso "Sonora X disponible".
#
# Uso (desde Git Bash, en la carpeta del proyecto):   tools/publicar.sh ["notas de la versión"]
#
# 1. Compila la versión release (firmada con tu clave, keystore.properties) con el versionName de app/build.gradle.kts.
# 2. La copia a app/release/Sonora-<versión>.apk.
# 3. Crea el Release "v<versión>" en el repositorio público angelarzu2003/sonora-releases y le sube el APK.
#    Sin notas, usa el mensaje del último commit.
#
# Usa las credenciales de GitHub que git ya tiene guardadas (las mismas de "git push"); no hace falta gh ni un token.
# El código sigue en el repositorio privado: al público solo va el APK.
set -euo pipefail
export PYTHONIOENCODING=utf-8
cd "$(dirname "$0")/.."

REPO="angelarzu2003/sonora-releases"
VERSION=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts | head -1)
APK="app/release/Sonora-$VERSION.apk"
NOTES="${1:-$(git log -1 --pretty=%B)}"
: "${JAVA_HOME:=/c/Program Files/Android/Android Studio/jbr}"
export JAVA_HOME

echo "Sonora $VERSION"
TOKEN=$(printf "protocol=https\nhost=github.com\n\n" | git credential fill 2>/dev/null | sed -n 's/^password=//p')
[ -n "$TOKEN" ] || { echo "No hay credenciales de GitHub guardadas (haz un git push primero)."; exit 1; }
api() { curl -sS -H "Authorization: Bearer $TOKEN" -H "Accept: application/vnd.github+json" "$@"; }

if [ "$(api -o /dev/null -w '%{http_code}' "https://api.github.com/repos/$REPO/releases/tags/v$VERSION")" = "200" ]; then
    echo "La versión $VERSION ya está publicada. Sube versionCode/versionName en app/build.gradle.kts."
    exit 1
fi

echo "Compilando…"
./gradlew -q :app:assembleRelease
mkdir -p app/release
cp app/build/outputs/apk/release/app-release.apk "$APK"

echo "Creando el Release v$VERSION…"
BODY=$(mktemp)
python - "$VERSION" "$NOTES" > "$BODY" <<'EOF'
import json, sys
version, notes = sys.argv[1], sys.argv[2]
# Solo ASCII (los acentos van escapados): el Python de Windows no escribe UTF-8 por defecto.
print(json.dumps({"tag_name": f"v{version}", "name": f"Sonora {version}", "body": notes}, ensure_ascii=True))
EOF
RELEASE_ID=$(api -X POST -H "Content-Type: application/json; charset=utf-8" --data-binary @"$BODY" \
    "https://api.github.com/repos/$REPO/releases" | python -c "import json,sys; print(json.load(sys.stdin)['id'])")
rm -f "$BODY"

echo "Subiendo $APK…"
api -X POST -H "Content-Type: application/vnd.android.package-archive" --data-binary @"$APK" \
    "https://uploads.github.com/repos/$REPO/releases/$RELEASE_ID/assets?name=Sonora-$VERSION.apk" \
    | python -c "import json,sys; print('Listo:', json.load(sys.stdin)['browser_download_url'])"
echo "Los teléfonos con Sonora verán el aviso al abrir la app (y una notificación en menos de un día)."
