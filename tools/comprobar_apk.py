"""Antes de publicar: el APK debe poder instalarse encima de las versiones que ya tienen los teléfonos.

Uso: comprobar_apk.py <apk> <carpeta build-tools> <huella sha256> <versionName> <versionCode>
Falla (y no se publica nada) si la firma no es la de producción, si el motor nativo no lleva la huella o si la versión
no coincide con app/build.gradle.kts.
"""
import os
import re
import subprocess
import sys
import zipfile

PACKAGE = "dev.angel.sonora"


def tool(folder, name):
    for candidate in (f"{name}.bat", f"{name}.exe", name):
        path = os.path.join(folder, candidate)
        if os.path.exists(path):
            return path
    sys.exit(f"No encuentro {name} en {folder}")


def main():
    apk, tools, cert, version, code = sys.argv[1:6]
    problems = []
    signed = subprocess.run([tool(tools, "apksigner"), "verify", "--print-certs", apk], capture_output=True, text=True, check=False)
    certs = re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", signed.stdout)
    if signed.returncode != 0:
        problems.append("la firma no verifica (sin firmar o dañada)")
    elif certs != [cert]:
        problems.append(f"firmado con otra clave: {[c[:8] for c in certs]} (debe ser {cert[:8]}…, CLAVE-SONORA)")
    badging = subprocess.run([tool(tools, "aapt2"), "dump", "badging", apk], capture_output=True, text=True, check=False).stdout
    found = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging)
    if not found:
        problems.append("no se pudo leer el paquete")
    elif found.groups() != (PACKAGE, code, version):
        problems.append(f"paquete o versión inesperados: {found.groups()}")
    with zipfile.ZipFile(apk) as archive:
        engines = [n for n in archive.namelist() if n.endswith("libsonora_engine.so")]
        if not engines:
            problems.append("falta el motor nativo")
        for name in engines:
            if cert.encode() not in archive.read(name):
                problems.append(f"{name} no lleva la huella de producción")
    if problems:
        print("NO se publica:")
        for problem in problems:
            print(" -", problem)
        sys.exit(1)
    print(f"OK: firma {cert[:8]}…, {PACKAGE} {version} ({code}), motor con huella en {len(engines)} ABI")


main()
