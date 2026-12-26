package dev.angel.sonora.engine.playback.route

import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import dev.angel.sonora.core.domain.diagnostics.ErrorCode
import dev.angel.sonora.core.domain.diagnostics.Faults
import dev.angel.sonora.core.domain.diagnostics.nullOnFault
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * El vínculo entre Surco y unos audífonos (los "dispositivos complementarios" de Android 13+). Android lo pregunta una sola
 * vez; con él, su servicio de Bluetooth deja que la app lea el códec de esos audífonos y pida otro. Sin él, solo el sistema.
 */
internal class CompanionLink(private val context: Context) {
    private val manager: CompanionDeviceManager? by lazy {
        val offered = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)
        if (offered) context.getSystemService(CompanionDeviceManager::class.java) else null
    }

    val supported: Boolean get() = manager != null

    fun linked(address: String): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && associations(address).isNotEmpty()

    /** La pregunta de Android para los audífonos de [address], que ya están emparejados; [onLinked] si dice que sí. */
    suspend fun ask(address: String, onLinked: () -> Unit): IntentSender? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val companions = manager ?: return null
        return nullOnFault(ErrorCode.PLAY_BLUETOOTH_CODEC) { withTimeoutOrNull(WAIT) { companions.question(address, onLinked) } }
    }

    fun forget(address: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        associations(address).forEach { association ->
            nullOnFault(ErrorCode.PLAY_BLUETOOTH_CODEC) { manager?.disassociate(association.id) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun associations(address: String): List<AssociationInfo> =
        nullOnFault(ErrorCode.PLAY_BLUETOOTH_CODEC) { manager?.myAssociations }.orEmpty()
            .filter { it.deviceMacAddress?.toString().equals(address, ignoreCase = true) }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private suspend fun CompanionDeviceManager.question(address: String, onLinked: () -> Unit): IntentSender? {
        val request = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setAddress(address).build())
            .setSingleDevice(true)
            .build()
        return suspendCancellableCoroutine { waiting ->
            val answer = object : CompanionDeviceManager.Callback() {
                override fun onAssociationPending(intentSender: IntentSender) {
                    if (waiting.isActive) waiting.resume(intentSender)
                }

                override fun onAssociationCreated(associationInfo: AssociationInfo) = onLinked()

                override fun onFailure(error: CharSequence?) {
                    // Decir que no también llega por aquí, cuando la pregunta ya se mostró: eso no es una falla.
                    if (!waiting.isActive) return
                    Faults.note(ErrorCode.PLAY_BLUETOOTH_CODEC, detail = "vincular: ${error?.take(MAX_DETAIL)}")
                    waiting.resume(null)
                }
            }
            associate(request, context.mainExecutor, answer)
        }
    }

    private companion object {
        /** Android busca los audífonos antes de preguntar; ya emparejados los encuentra enseguida. */
        val WAIT = 20.seconds
        const val MAX_DETAIL = 60
    }
}
