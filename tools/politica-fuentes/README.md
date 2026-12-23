# Política de fuentes

Permite retirar un servidor o un proveedor de todos los teléfonos sin sacar otro APK (ver
[ADR 0024](../../docs/adr/0024-datos-y-descargas-a-prueba-de-fallas.md)). Si no se publica nada, la app funciona igual.

La llave privada vive **fuera del repositorio**, en `%USERPROFILE%\.sonora\politica-fuentes.pk8`. Respáldala: sin ella
no se pueden publicar políticas nuevas, y cambiarla exige sacar otro APK con la nueva llave pública.

## La segunda firma (ML-DSA)

Para que una computadora cuántica no alcance para falsificar nada, los sobres pueden llevar dos firmas
([ADR 0044](../../docs/adr/0044-doble-firma-poscuantica.md)). **Todavía no está activada.** Se hace una sola vez y en este
orden:

1. Compila Surco una vez en esa PC: así Gradle baja Bouncy Castle, que la herramienta necesita.
2. Crea la llave. Imprime un texto corto, el SHA-256 de la llave pública: **ese sí se puede compartir**.

   ```powershell
   & "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" tools\politica-fuentes\PoliticaFuentes.java `
     generar-llave-cuantica "$env:USERPROFILE\.sonora"
   ```

3. Respalda `firma-ml-dsa.pk8` (privada: no va a git, ni a chats, ni a enlaces) y `firma-ml-dsa.pub`, junto a la otra.
4. Vuelve a firmar los modelos publicados, con el token en `GH_TOKEN_PUBLISH`: `python tools\firmar_ia.py`. Si hay una
   política publicada, fírmala otra vez y súbela. Las apps ya instaladas siguen funcionando.
5. Pon el texto del paso 2 en `sourcePolicyMlDsaKeySha256` (`Configs.kt`) y publica la versión. **Nunca antes del paso 4:**
   esa versión rechaza lo que no tenga las dos firmas y no podría bajar los modelos.

Desde que la llave existe en esa carpeta, `firmar` y `publicar_ia.py` ponen las dos firmas solos.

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
