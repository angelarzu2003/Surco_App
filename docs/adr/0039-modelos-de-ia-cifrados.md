# ADR 0039: modelos de IA cifrados y el portero

Estado: aceptada (experimental, encima de la 2.0.91, sin versión nueva ni commit todavía; 10 de diciembre de 2026).
Pedida por el dueño (`prompt-agente-app-ia-cifrado.md`).

## Contexto

Los modelos de la IA (ADR 0035) se publican como pre-release en GitHub, y cualquiera puede bajarlos. El dueño quiere
que **solo la app original, en un teléfono no modificado, pueda usarlos**. La firma del manifiesto (2.0.87) evita que
otra app cambie el modelo, pero no que se copie: lo publicado se puede usar fuera de Surco.

## Decisión

### Qué se cifra

- Solo las dos torres: `usuario.tflite` y `cancion.tflite` (~3.7 MB). Son lo que aprendió el entrenamiento y lo único
  que sirve para recomendar.
- `mapa.bin`, `canciones.db` y `prueba.json` van como siempre. Sin las torres, el mapa son números sin uso; cifrarlo
  (cientos de MB) costaría memoria y tiempo en cada apertura.
- Formato de cada torre: `SURCOENC` | `0x01` | nonce (12) | AES-256-GCM(datos) | etiqueta (16).
  - El AAD es `"<versión>/<archivo>"`: no se puede cambiar una torre por otra ni pasarla a otra versión.
  - La llave de cada versión sale de una llave maestra con HKDF en la PC (`F:\IA\portero\cifrar_modelo.mjs`).
- El manifiesto (firmado) trae la sección `cifrado`: `formato` 1, la lista de archivos y la dirección del `portero`.
  - Solo se acepta `formato: 1`.
  - El portero tiene que ser `https://<algo>.workers.dev/llave` (sin usuario, puerto ni parámetros): es una defensa
    más aunque el manifiesto vaya firmado.
  - Los `sha256` y `bytes` son de los archivos cifrados: la integridad (`IaIntegrity`) se comprueba igual que antes.

### El portero y la constancia de llave

- El portero es un Cloudflare Worker (`F:\IA\portero\src`), gratis y siempre encendido.
- **La llave del teléfono** (`IaDeviceKey`, `AndroidKeystoreDeviceKey`):
  - RSA 2048 en el `AndroidKeyStore`, alias `surco_ia_portero`, solo para descifrar con OAEP y SHA-256;
  - sin autenticación de usuario, porque tiene que servir en segundo plano;
  - en StrongBox si hay; si no, en el TEE;
  - se crea con un reto aleatorio, y Android firma una **constancia de llave** (cadena hasta las raíces de Google).
- **Lo que comprueba el portero:** la cadena contra las raíces de Google y la lista de revocados, que la app sea
  `dev.angel.sonora` o `.experimental` con la firma de Surco, y que el arranque esté verificado y el bootloader
  bloqueado.
- **Lo que responde:**
  - si todo pasa, la llave del modelo cifrada para la llave pública de esa constancia (RSA-OAEP SHA-256, MGF1-SHA1);
  - si no, `403` con el motivo.
- **En la app** (`IaKeyBroker`, `IaModelKeys`):
  - El bajador pide la llave al terminar de bajar un modelo cifrado, y la IA la pide en el primer uso si falta.
    Siempre en segundo plano, con 15 s como mucho.
  - La respuesta se guarda **tal cual** (sigue cifrada para el chip) en `filesDir/ia_llaves/<versión>.llave`. Nunca va
    en la carpeta compartida `Surco/ia`.
  - Tras un `403` no se vuelve a preguntar por esa versión en un día. Tras un error de red o del servidor, en 15 min.
  - Antes de guardar la llave, se prueba que el chip la abra.
- **Al abrir el modelo** (`LiteRtIaScorer.load`):
  1. El chip descifra la llave AES.
  2. Cada torre se descifra a un búfer directo y LiteRT la abre **desde memoria**: nada descifrado se escribe a disco
     ni al registro.
  3. La llave AES se llena con ceros en cuanto se usa, y los búferes al cerrar el modelo.
  4. Si la etiqueta GCM no coincide, se anota "modelo o llave no coinciden".
- **Si la llave del chip se invalida** (`KeyPermanentlyInvalidatedException`, restauración): se borra, se crea otra y
  se piden de nuevo las llaves. Si una llave guardada no abre con el chip, se borra y se pide de nuevo.

### Lo que ve el usuario

- Si todo va bien, nada nuevo.
- En Ajustes → Algoritmo de recomendación, bajo el modelo elegido:
  - "Llave del modelo: lista";
  - "pendiente (sin red o esperando al servidor)";
  - "rechazada (motivo). La IA queda apagada; lo demás funciona igual".
- Respaldo obligatorio: sin llave, con el portero caído, en un teléfono rechazado o ante cualquier error, se recomienda
  con el algoritmo de siempre y el motivo va al registro de diagnóstico (área "ia").

### Teléfonos con root

En un teléfono con root o con el bootloader desbloqueado, la constancia lo dice y el portero no da la llave: la IA
queda apagada con ese motivo y el resto de la app funciona igual. Lo mismo con una app recompilada o firmada con otra
llave: la constancia trae el paquete y la firma.

### Transición

Un modelo **sin** sección `cifrado` se usa como antes: siguen funcionando los modelos ya publicados. La PC empieza a
publicar torres cifradas cuando el dueño corre `F:\IA\Activar cifrado de modelos.cmd`, después de instalar una app que
sepa descifrarlas (esta).

## Consecuencias

- **Sin dependencias nuevas:** `java.security`, `javax.crypto`, `AndroidKeyStore`, el cliente HTTP de la app
  (`OkHttpIaPortero`) y kotlinx.serialization, que ya se usaba.
- **El primer uso de un modelo cifrado necesita red**, para hablar con el portero una vez por versión. Después, la IA
  funciona sin red como siempre.
- **Descifrar las torres cuesta poco**: son ~3.7 MB. El tiempo real se anota en el registro ("torres descifradas en N
  ms"); falta medirlo en el Vivo.
- **Limitación honesta:** en un teléfono con root, alguien con mucha habilidad podría copiar las torres de la memoria
  mientras se usan (están descifradas en RAM). Lo que protege esto es lo publicado en GitHub: sin la app y un teléfono
  que pase el portero, no sirve.
- **Si se pierde la llave maestra de la PC**, los modelos ya cifrados no se pueden volver a abrir: hay que cifrar y
  publicar de nuevo con otra (y subirla al portero). Hay copias en `F:\IA\llaves` y `D:\IA\llaves`.
- **Pruebas:**
  - JVM (`IaCryptoTest.kt`), con los vectores del portero:
    - OAEP y AES-GCM;
    - AAD distinto, un byte cambiado u otra llave fallan;
    - el manifiesto con y sin `cifrado`;
    - formato desconocido y porteros no permitidos;
    - 200, 403 (un día sin preguntar), 500 y sin red (reintento en 15 min);
    - una llave para otra llave del teléfono;
    - versiones raras como nombre de archivo.
  - En el teléfono (`IaDeviceKeyTest`, `connectedDebugAndroidTest`):
    - la cadena de 3 o más certificados, con la extensión `1.3.6.1.4.1.11129.2.1.17`;
    - lo cifrado con OAEP hacia la hoja abre con el chip.
- **Falta probar en el Vivo** con un modelo cifrado real: pedir la llave al portero, abrir el modelo, que pase
  `prueba.json` y medir el tiempo de descifrado.
