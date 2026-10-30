# ADR 0022: 1.7.0, aviso de versión nueva por un repositorio público

## Contexto
El aviso de 1.3.0 leía los Releases del repositorio privado y necesitaba un token de GitHub dentro del APK, que nunca
se configuró. El usuario pidió que, al subir una actualización, la app lo avise sola, y autorizó crear un repositorio
público para eso.

## Decisión
- **`angelarzu2003/sonora-releases`** (público): solo los APK en Releases ("v1.7.0" con `Sonora-1.7.0.apk`). El código
  sigue privado. Se quitó `githubToken` de la compilación: ya no hace falta ninguna clave.
- **Publicar**: `tools/publicar.sh ["notas"]` hace todo esto:
  - compila la release firmada y la copia a `app/release/Sonora-<versión>.apk`;
  - crea el Release y le sube el APK con las credenciales de GitHub que git ya tiene guardadas (sin `gh` ni token);
  - si no se le pasan notas, usa el mensaje del último commit;
  - se niega a publicar dos veces la misma versión.
- **En la app** (`GitHubUpdateNotice`):
  - Revisa al abrirla y una vez al día con `UpdateCheckWorker` (con red).
  - Si hay versión nueva, avisa dentro de la app ("Actualizar") y con una notificación, una sola vez por versión.
  - "Actualizar" descarga el APK a la caché, mostrando el progreso.
  - Abre el instalador de Android (`FileProvider` + `REQUEST_INSTALL_PACKAGES`). La primera vez abre el ajuste
    "instalar apps desconocidas" para Sonora; al volver se toca Actualizar otra vez y usa el APK ya bajado.
  - La notificación abre la app y empieza a actualizar.

## Consecuencias
- El APK público lleva las claves de AcoustID y Last.fm de `secrets.properties`. Son claves de aplicación pensadas
  para ir dentro de las apps y no dan acceso a cuentas, pero cualquiera puede leerlas del APK.
- Android solo instala la actualización si está firmada con la misma clave que la instalada (la de
  `keystore.properties`). Por eso hay que publicar siempre con `tools/publicar.sh`, nunca un APK de depuración.
- Los teléfonos con 1.6.0 o anteriores no traen este aviso: 1.7.0 se instala una vez a mano y las siguientes avisan
  solas.
