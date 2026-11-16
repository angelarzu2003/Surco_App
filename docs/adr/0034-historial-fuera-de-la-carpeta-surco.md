# ADR 0034: el historial puede quedarse fuera de la carpeta Surco

Estado: aceptada (versión 2.0.25, experimental). Opción A de S4, elegida por el dueño.

## Contexto

La carpeta Surco (ADR 0029) guarda en `Surco/datos/surco-datos.json` los Me gusta, las listas, los ajustes, los gustos
y hasta 5 000 escuchas con fecha, hora, cuánto se oyó y desde dónde. El archivo va sin cifrar porque tiene que
sobrevivir a desinstalar la app (la clave del Keystore se pierde con ella). Para escribirlo, Android pide "Acceso a
todos los archivos", y **cualquier otra app con ese mismo permiso puede leerlo**. Las tres copias de
`datos/anteriores/` también llevan el historial.

La revisión (`MEJORAS-SEGURIDAD-Y-RENDIMIENTO.md`, S4) dio tres opciones: A) aviso e interruptor, B) cifrar el archivo
con una contraseña del usuario, C) no guardar nunca el historial. El dueño eligió **A**.

## Decisión

- Ajuste nuevo `historyInDataFolder` (por defecto **encendido**: quien ya lo usa no nota cambios). Está en
  `AppSettings` y en los ajustes cifrados, y también se guarda en la carpeta (`SavedSettings`), así que una
  reinstalación lo respeta.
- **Ajustes → Tus datos → Carpeta Surco → "Guardar también el historial"**. El texto de ayuda dice claramente que la
  carpeta no va cifrada y que otras apps con acceso a archivos pueden ver qué escuchaste y cuándo.
- El cuadro que pide el permiso (`data_folder_access_message`) lleva el mismo aviso y dice dónde apagarlo.
- **Apagado:** `snapshot()` deja vacíos `history` y `tracks` (las canciones que solo estaban por el historial). El
  formato sigue siendo v2, y restaurar un historial vacío ya no hacía nada. Al apagarlo se guarda en ese momento y,
  solo si el guardado salió bien, se borran las copias de `anteriores/` (`UserDataFolder.clearPrevious()`), que todavía
  tenían el historial. Si falla, las copias se quedan (siguen siendo el único respaldo) y se avisa.
- Con el historial apagado, una escucha nueva ya no cuenta como cambio para `saveIfChanged` (R2): no se reescribe el
  archivo por algo que no va en él.

## Consecuencias

- El historial dentro de la app (cifrado con SQLCipher) no cambia: el interruptor solo decide qué sale a la carpeta.
- Con el historial apagado, al reinstalar vuelven Me gusta, listas, ajustes y gustos, pero no "Escuchado
  recientemente", Replay ni lo que el recomendador aprendió de las escuchas.
- Volver a encenderlo guarda de nuevo el historial completo (hasta 5 000) en el siguiente guardado.
- B (contraseña) queda como posible mejora: protege también Me gusta y listas, pero si se olvida la contraseña no hay
  forma de recuperar nada.
- Pruebas en `core/data/src/test/.../backup/SonoraDataFolderTest.kt`:
  - apagado no guarda escuchas pero sí Me gusta, y la otra instalación respeta el ajuste;
  - encendido (por defecto) sigue igual;
  - `clearPrevious` borra solo las copias;
  - apagado, una escucha nueva no reescribe el archivo.
