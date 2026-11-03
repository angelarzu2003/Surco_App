# ADR 0027: clave de firma nueva desde 1.8.1

Estado: aceptada (versión 1.8.1). Reemplaza la clave de firma descrita en ADR 0012 y ADR 0022.

## Contexto

La clave con la que se firmó hasta la 1.7.1 (`ef5c6a4f…c3bc88`) quedó en otro equipo, inaccesible. Sin ella Android no
deja instalar una versión encima de la anterior, y rotar la clave también exigiría la original. El dueño decidió crear una nueva.

## Decisión

- Clave nueva, huella `20546b8c36d782935d4641b139a1e3da18115dbb9c8f116862956f361d7131d8`. El motor nativo y
  `RELEASE_CERT_SHA256` la toman de ella al compilar. Se entrega fuera del repositorio con instrucciones para respaldarla.
- **El paso de 1.7.1 a 1.8.1 es manual, una sola vez:** exportar el respaldo, desinstalar, instalar y recuperar.
- **El último Release (`v1.8.1`) no lleva APK adjunto, a propósito.** Con APK, el botón de la 1.7.1 lo bajaría y Android lo
  rechazaría. Sin APK abre la página con los pasos. El archivo está en el pre-release `v1.8.1-instalar`, que GitHub no
  devuelve como "último".
- **Ningún Release lleva el APK adjunto**, para que la 1.7.1 nunca baje algo que Android rechazaría. Cada versión pone su
  APK en un pre-release `vX.Y.Z-instalar` y lo enlaza en sus notas. Desde 1.8.3, la app busca ese enlace en las notas
  (solo de este repositorio y con la firma comprobada antes de instalar), así que Actualizar reemplaza la app y conserva
  los datos. La 1.8.1 y la 1.8.2 no leen ese enlace: su botón abre la página una sola vez para pasar a la 1.8.3.
  (La 1.8.2 se publicó primero con el APK adjunto; se corrigió a los pocos minutos.)

## Actualizar con un toque (1.8.4–1.8.5)

- **El cuadro de novedades** muestra solo lo que va antes de `<!-- solo-pagina -->` en las notas, sin enlaces ni pasos.
  Tiene un solo botón, "Actualizar".
- **Se instala con `PackageInstaller`** y `USER_ACTION_NOT_REQUIRED`: desde Android 12, la app se actualiza a sí misma sin
  preguntar cuando es su instaladora (la primera vez, si la instaló el navegador, Android pregunta una vez). En
  versiones anteriores, Android siempre pide confirmar.
- **Android no deja que la app se vuelva a abrir sola.** Se probó abriendo la pantalla desde `MY_PACKAGE_REPLACED` y con
  una alarma; Android 13 bloquea ambas (`Abort background activity starts`). Queda un aviso de importancia alta, "Sonora se
  actualizó · toca para abrir". La única excepción sería el permiso "Mostrar sobre otras apps", que no se pide para esto.
- **Probado en un emulador con Android 13:** de la 1.8.4 publicada a la 1.8.5 de GitHub en 9 s, sin preguntas. No probado
  en un Vivo, cuyo sistema puede añadir su propia verificación al instalar.

## Consecuencias

- Al desinstalar se pierden historial, ajustes y descargas; el respaldo solo recupera Me gusta y listas.
- Quien no siga los pasos conserva la 1.7.1 funcionando, pero sin recibir mejoras.
- Por ahora AcoustID y Last.fm no vienen incluidos: `secrets.properties` también quedó en el otro equipo.
- Perder esta clave repetiría todo. Ninguna app Android puede actualizarse sin su clave; lo que lo evita es tener copias
  fuera del equipo, nunca en GitHub.
