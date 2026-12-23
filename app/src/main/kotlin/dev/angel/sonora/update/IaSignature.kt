package dev.angel.sonora.update

/**
 * La firma del manifiesto de un modelo de IA. Las sumas del manifiesto deciden qué archivos se usan; sin firma, quien
 * pudiera cambiar un Release de `sonora-releases` (una cuenta o un token robados) podía cambiar los modelos y sus sumas a
 * la vez. `manifiesto.firma` es un sobre como el de la política de fuentes, con el manifiesto dentro y firmado con las
 * mismas llaves, que solo tiene el dueño ([dev.angel.sonora.core.security.SignedEnvelope]).
 */
internal object IaSignature {
    const val FILE = "manifiesto.firma"
}
