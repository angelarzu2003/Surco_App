package dev.angel.sonora.feature.settings

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.angel.sonora.core.domain.recommendation.IaVariant
import dev.angel.sonora.feature.settings.R as SettingsR

/** Lo que pide cada IA del teléfono (medido el 29/11 en un teléfono de gama alta; con margen para uno básico). */
private class IaNeeds(val freeBytes: Long, val memoryBytes: Long)

private const val GB = 1_000_000_000L
private val LIGHT_NEEDS = IaNeeds(freeBytes = GB, memoryBytes = 3 * GB)
private val FULL_NEEDS = IaNeeds(freeBytes = 1_600_000_000L, memoryBytes = 4 * GB)

/** Un teléfono "de 4 GB" reporta un poco menos (lo que usa el sistema): se compara con este margen. */
private const val MEMORY_SLACK = 0.85

/** Lo que tiene el teléfono: memoria total, espacio libre y si su procesador es de 64 bits. */
private class PhoneSpecs(val memoryBytes: Long, val freeBytes: Long, val is64Bit: Boolean)

private fun phoneSpecs(context: Context): PhoneSpecs {
    val info = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java)?.getMemoryInfo(it) }
    val dir = context.getExternalFilesDir(null) ?: context.filesDir
    val free = runCatching { StatFs(dir.path).availableBytes }.getOrDefault(0L)
    return PhoneSpecs(info.totalMem, free, Build.SUPPORTED_64_BIT_ABIS.isNotEmpty())
}

/**
 * "Requisitos" en "Más información" de cada IA: qué pide (espacio libre, memoria y procesador de 64 bits) y, al lado,
 * lo que tiene este teléfono con una marca de si cumple. No impide bajarla: solo avisa.
 */
@Composable
internal fun IaRequirements(variant: IaVariant?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(SettingsR.string.ia_req_title), style = MaterialTheme.typography.titleSmall)
        if (variant == null) {
            Text(stringResource(SettingsR.string.ia_req_any), style = MaterialTheme.typography.bodySmall)
            return@Column
        }
        val context = LocalContext.current
        val specs = remember { phoneSpecs(context) }
        val needs = if (variant == IaVariant.LIGHT) LIGHT_NEEDS else FULL_NEEDS
        fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
        val storageOk = specs.freeBytes >= needs.freeBytes
        val memoryOk = specs.memoryBytes >= needs.memoryBytes * MEMORY_SLACK
        Need(storageOk, stringResource(SettingsR.string.ia_req_storage, size(needs.freeBytes), size(specs.freeBytes)))
        Need(memoryOk, stringResource(SettingsR.string.ia_req_memory, size(needs.memoryBytes), size(specs.memoryBytes)))
        Need(specs.is64Bit, stringResource(if (specs.is64Bit) SettingsR.string.ia_req_64_yes else SettingsR.string.ia_req_64_no))
        Need(true, stringResource(SettingsR.string.ia_req_android))
        val verdict = when {
            storageOk && memoryOk && specs.is64Bit -> SettingsR.string.ia_req_ok
            !storageOk -> SettingsR.string.ia_req_no_space
            variant == IaVariant.FULL -> SettingsR.string.ia_req_try_light
            else -> SettingsR.string.ia_req_try_current
        }
        Text(
            stringResource(verdict),
            style = MaterialTheme.typography.bodySmall,
            color = if (verdict == SettingsR.string.ia_req_ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
        )
    }
}

@Composable
private fun Need(ok: Boolean, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(
            if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.Error,
            contentDescription = null,
            tint = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp),
        )
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}
