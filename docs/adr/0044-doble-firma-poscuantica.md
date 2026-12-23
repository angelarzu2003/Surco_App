# ADR 0044: doble firma (Ed25519 + ML-DSA) en la política de fuentes y los modelos de IA

Estado: preparada, sin activar (23 de diciembre de 2026). Falta la llave del dueño.

## Contexto

La política de fuentes (ADR 0025) y los manifiestos de los modelos de IA se firman con una llave Ed25519. No está rota,
pero una computadora cuántica bastante grande podría sacar la llave privada a partir de la pública, que va en el APK. NIST
la desaconseja después de 2030 y la retira después de 2035. GitHub lo avisa en code scanning (CWE-327, `SourcePolicy.kt`).

La llave pública va dentro de la app: un teléfono que no se actualiza sigue confiando solo en la vieja. Por eso conviene
hacer el cambio con años de margen.

## Decisión

1. **Dos firmas, y se exigen las dos.** El sobre lleva además `mldsaKey` y `mldsaSignature` (ML-DSA-87, FIPS 204). Quien
   rompa solo uno de los dos algoritmos no puede publicar nada. Lo comprueba `SignedEnvelope` (`core/security`), la misma
   pieza para la política y para los modelos.
2. **El mismo archivo sirve para todas las versiones.** Las apps anteriores ignoran los campos nuevos y siguen
   comprobando la Ed25519.
3. **La llave ML-DSA viaja en el sobre** (2,6 KB) y la app solo lleva su SHA-256
   (`StreamingConfig.sourcePolicyMlDsaKeySha256`). Una llave que no sea exactamente esa se rechaza. Vacío = sin activar:
   se comprueba solo la Ed25519, como hasta ahora.
4. **Bouncy Castle 1.86 para comprobarla.** Tink también trae ML-DSA, pero se la pide al Conscrypt del teléfono, que en
   Android viejos no la tiene. Bouncy Castle es Java puro y funciona igual en todos; R8 deja solo las clases usadas.

## Para activarla

El orden importa: una app con la llave nueva rechaza lo que no tenga las dos firmas.

1. El dueño crea la llave en su PC y la respalda (`tools/politica-fuentes/README.md`).
2. Vuelve a firmar los modelos publicados (`tools/firmar_ia.py`) y la política, si hay una publicada. No afecta a las apps
   instaladas.
3. Se pone el SHA-256 en `sourcePolicyMlDsaKeySha256` y se publica la versión.

## Consecuencias

- Hay dos archivos más que cuidar: `firma-ml-dsa.pk8` (privada) y `firma-ml-dsa.pub`. Perder cualquiera de las dos llaves
  privadas obliga a sacar otro APK con una llave nueva.
- Las versiones anteriores a la activación siguen dependiendo solo de Ed25519.
- La alerta de GitHub puede seguir saliendo mientras se use Ed25519, aunque ya no baste con ella. Al activar se puede
  cerrar explicando que hace falta también la ML-DSA.
- No cambia la firma del APK, que es de Android.

## Relacionado

ADR 0025 (política firmada), ADR 0035 y 0043 (modelos de IA).
