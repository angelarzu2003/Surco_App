package dev.angel.sonora.core.security

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Debug
import dev.angel.sonora.core.domain.model.DeviceIntegrity
import dev.angel.sonora.core.domain.model.IntegrityReport
import dev.angel.sonora.core.domain.model.SignatureState
import java.io.File
import java.security.MessageDigest

/**
 * Revisión básica al arrancar: firma del APK, root y frameworks de inyección. Es un freno, no una garantía: quien
 * controla el teléfono puede ocultarse, pero copiar o modificar la app deja de ser trivial.
 *
 * [expectedCertSha256]: huella del certificado de producción (vacía en compilaciones de prueba).
 */
class AndroidDeviceIntegrity(private val context: Context, private val expectedCertSha256: String) : DeviceIntegrity {

    override val report: IntegrityReport by lazy {
        val actual = signingCertSha256()
        val signature = when {
            expectedCertSha256.isBlank() -> SignatureState.NOT_CONFIGURED
            actual.equals(normalize(expectedCertSha256), ignoreCase = true) -> SignatureState.VERIFIED
            else -> SignatureState.MISMATCH
        }
        IntegrityReport(signature, rooted = isRooted(), hooked = isHooked(), certSha256 = actual, debugged = isDebugged())
    }

    /**
     * Solo en la versión de producción (con huella esperada): un depurador conectado o esperando, o el APK marcado como
     * depurable (la de producción nunca lo está; solo una recompilada para desarmarla).
     */
    private fun isDebugged(): Boolean {
        if (expectedCertSha256.isBlank()) return false
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        return debuggable || Debug.isDebuggerConnected() || Debug.waitingForDebugger()
    }

    @SuppressLint("PackageManagerGetSignatures") // Solo se lee la huella propia para compararla.
    private fun signingCertSha256(): String {
        val pm = context.packageManager
        val certificates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val info = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
            if (info == null) {
                emptyArray()
            } else if (info.hasMultipleSigners()) {
                info.apkContentsSigners
            } else {
                info.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
        }
        val first = certificates?.firstOrNull() ?: return ""
        return MessageDigest.getInstance("SHA-256").digest(first.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private fun isRooted(): Boolean = Build.TAGS?.contains("test-keys") == true || SU_PATHS.any { File(it).exists() }

    /** Bibliotecas de Frida/Xposed/LSPosed mapeadas en el proceso o sus clases disponibles. */
    private fun isHooked(): Boolean {
        val maps = runCatching { File("/proc/self/maps").readText() }.getOrDefault("").lowercase()
        if (HOOK_MARKERS.any { it in maps }) return true
        return HOOK_CLASSES.any { name -> runCatching { Class.forName(name) }.isSuccess }
    }

    companion object {
        private val SU_PATHS = listOf(
            "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system/sd/xbin/su",
            "/system/bin/failsafe/su", "/data/local/su", "/data/local/xbin/su", "/data/local/bin/su",
            "/data/adb/magisk", "/sbin/.magisk",
        )
        private val HOOK_MARKERS = listOf("frida", "gum-js-loop", "xposed", "lsposed", "substrate")
        private val HOOK_CLASSES = listOf("de.robv.android.xposed.XposedBridge", "com.saurik.substrate.MS")

        /** Acepta la huella con o sin dos puntos (como la muestra keytool). */
        fun normalize(fingerprint: String): String = fingerprint.replace(":", "").trim().lowercase()
    }
}
