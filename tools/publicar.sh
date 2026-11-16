#!/usr/bin/env bash
# Publica una versión de Sonora para que los teléfonos reciban el cuadro "Sonora X disponible" (ver ADR 0027 y 0028).
#
# Uso (desde Git Bash, en la carpeta del proyecto):
#   tools/publicar.sh notas.md                 # notas en un archivo (recomendado: acentos y varias líneas)
#   tools/publicar.sh "Una línea de notas"
#   ROLLOUT=20 tools/publicar.sh notas.md      # solo al 20 % de los teléfonos (1.8.7 o más nueva)
#   MINIMA=1.8.7 tools/publicar.sh notas.md    # quien tenga algo más viejo que 1.8.7 no puede posponerla
#
# 1. Compila el release firmado con la clave de keystore.properties y el versionName de app/build.gradle.kts.
# 2. Se niega a seguir si la firma o el motor nativo no llevan la huella de producción (CLAVE-SONORA): un APK con otra
#    firma no se puede instalar encima y la app lo rechazaría.
# 3. Sube el APK a un pre-release "v<versión>-instalar" y crea el Release "v<versión>" SIN APK adjunto, con el enlace en
#    la primera línea de las notas. Así la 1.7.1 (clave vieja) nunca baja un archivo que Android rechazaría.
#
# Token: si existe la variable SURCO_PUBLISH_TOKEN se usa esa (recomendado). Créala en GitHub → Settings → Developer
# settings → Fine-grained tokens, limitada al repositorio angelarzu2003/sonora-releases con permiso "Contents: Read and
# write" y nada más:
#   SURCO_PUBLISH_TOKEN=github_pat_... tools/publicar.sh notas.md
# Sin ella se usan las credenciales que git ya tiene guardadas (las mismas de "git push"), que sirven para todos tus
# repositorios aunque aquí solo haga falta subir un archivo. No hace falta gh. El token nunca se imprime. El código
# sigue en el repositorio privado: al público solo va el APK.
set -euo pipefail
export PYTHONIOENCODING=utf-8
cd "$(dirname "$0")/.."

PROD_CERT=20546b8c36d782935d4641b139a1e3da18115dbb9c8f116862956f361d7131d8
VERSION=$(sed -n 's/^ *versionName = "\(.*\)"/\1/p' app/build.gradle.kts | head -1)
CODE=$(sed -n 's/^ *versionCode = \([0-9]*\).*/\1/p' app/build.gradle.kts | head -1)
APK="app/release/Sonora-$VERSION.apk"
NOTES_ARG="${1:-}"
[ -n "$NOTES_ARG" ] || { echo "Faltan las notas: tools/publicar.sh notas.md"; exit 1; }
[ -f keystore.properties ] || { echo "Falta keystore.properties (ver CLAVE-SONORA)."; exit 1; }
[ -f secrets.properties ] || echo "Aviso: sin secrets.properties, la versión sale sin las claves de Last.fm y AcoustID."
: "${JAVA_HOME:=/c/Program Files/Android/Android Studio/jbr}"
export JAVA_HOME

echo "Sonora $VERSION ($CODE)"
if [ -n "${SURCO_PUBLISH_TOKEN:-}" ]; then
  TOKEN="$SURCO_PUBLISH_TOKEN"
else
  echo "Aviso: se usa el token general de git; mejor uno limitado a sonora-releases en SURCO_PUBLISH_TOKEN (ver arriba)."
  TOKEN=$(printf "protocol=https\nhost=github.com\n\n" | git credential fill 2>/dev/null | sed -n 's/^password=//p')
fi
[ -n "$TOKEN" ] || { echo "No hay token: define SURCO_PUBLISH_TOKEN o haz un git push primero."; exit 1; }
export GH_TOKEN_PUBLISH="$TOKEN"

echo "Compilando…"
./gradlew -q :app:assembleRelease
mkdir -p app/release
cp app/build/outputs/apk/release/app-release.apk "$APK"

echo "Comprobando firma y motor…"
SDK=$(sed -n 's/^sdk\.dir=//p' local.properties | sed 's/\\:/:/g; s/\\\\/\//g')
TOOLS=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
python -I tools/comprobar_apk.py "$APK" "$TOOLS" "$PROD_CERT" "$VERSION" "$CODE"

echo "Publicando…"
python -I tools/publicar_release.py "v$VERSION" "$APK" "$NOTES_ARG" "${ROLLOUT:-}" "${MINIMA:-}"
echo "Los teléfonos con Sonora verán el aviso al abrir la app (y una notificación en menos de un día)."
