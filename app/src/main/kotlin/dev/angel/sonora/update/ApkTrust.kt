package dev.angel.sonora.update

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.io.IOException

/**
 * Antes de abrir el instalador: el APK descargado debe ser esta misma app, más nueva y con la misma firma. Android
 * también rechazaría otra firma, pero aquí se descarta sin ofrecerle al usuario instalar algo ajeno.
 */
internal object ApkTrust {
    /** Partes del APK y de la app instalada que se comparan. */
    data class Identity(val packageName: String?, val versionCode: Long, val signers: Set<String>?)

    /** null si es confiable. Sin firmantes legibles (algunos Android 8) decide el instalador del sistema. */
    fun problem(installed: Identity, download: Identity?): String? = when {
        download == null -> "No se pudo leer el APK"
        download.packageName != installed.packageName -> "El APK es de otra app"
        download.versionCode <= installed.versionCode -> "El APK no es más nuevo"
        download.signers != null && installed.signers != null && download.signers != installed.signers -> "La firma no coincide"
        else -> null
    }

    fun check(context: Context, apk: File) {
        val pm = context.packageManager
        val installed = pm.getPackageInfo(context.packageName, SIGNER_FLAG).identity()
        problem(installed, pm.getPackageArchiveInfo(apk.path, SIGNER_FLAG)?.identity())?.let { throw IOException(it) }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("PackageManagerGetSignatures") // Solo se comparan las firmas, no se confía en ellas por sí solas.
    private val SIGNER_FLAG = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        PackageManager.GET_SIGNATURES
    }

    private fun PackageInfo.identity(): Identity {
        val signers: Array<Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        } else {
            @Suppress("DEPRECATION")
            signatures
        }

        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()
        return Identity(packageName, code, signers?.takeIf { it.isNotEmpty() }?.mapTo(HashSet()) { it.toCharsString() })
    }
}
