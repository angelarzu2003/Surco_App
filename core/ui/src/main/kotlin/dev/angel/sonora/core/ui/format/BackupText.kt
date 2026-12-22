package dev.angel.sonora.core.ui.format

import android.content.res.Resources
import dev.angel.sonora.core.domain.repository.BackupSummary
import dev.angel.sonora.core.ui.R

/** Lo que se dice al importar una copia; con las listas que ya existían y se completaron, si hubo. */
fun Resources.backupImportedText(summary: BackupSummary): String {
    val imported = getString(R.string.backup_imported, summary.likes, summary.playlists, summary.missing)
    return if (summary.completed == 0) imported else getString(R.string.backup_completed, imported, summary.completed)
}
