# Política de fuentes

Permite retirar un servidor o un proveedor de todos los teléfonos sin sacar otro APK (ver
[ADR 0024](../../docs/adr/0024-datos-y-descargas-a-prueba-de-fallas.md)). Si no se publica nada, la app funciona igual.

La llave privada vive **fuera del repositorio**, en `%USERPROFILE%\.sonora\politica-fuentes.pk8`. Respáldala: sin ella
no se pueden publicar políticas nuevas, y cambiarla exige sacar otro APK con la nueva llave pública.

## Publicar una política

1. Escribe `politica.json`. `version` debe ser mayor que la anterior; los teléfonos ignoran una versión menor o igual:

   ```json
   {
     "version": 1,
     "blockedHosts": ["servidor-malo.example"],
     "blockedProviders": [],
     "approvedServers": []
   }
   ```

   - `blockedHosts`: dominios o servidores que ya no se usan, con sus subdominios.
   - `blockedProviders`: nombres de `ProviderId` (`NEWPIPE`, `YTDLP`, `INNERTUBE`, `AUDIUS`, `JAMENDO`, `ARCHIVE`).
     **Cuidado:** apaga esa fuente en todos los teléfonos.
   - `approvedServers`: si tiene algo, son los únicos servidores de Invidious que se usan (`https://…`). Vacío = la lista
     oficial de Invidious.

2. Fírmala:

   ```powershell
   & "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" tools\politica-fuentes\PoliticaFuentes.java `
     firmar "$env:USERPROFILE\.sonora\politica-fuentes.pk8" politica.json source-policy.json
   ```

3. Sube `source-policy.json` a la raíz de la rama `main` de `sonora-releases`. Los teléfonos la leen en menos de 12 h.

Para deshacer un bloqueo, publica una versión mayor sin ese dominio.
