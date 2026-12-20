package net.ninebolt.ketto.application.port

import kotlin.uuid.Uuid

sealed interface StoredBackup {
    data class Valid(val ref: BackupRef) : StoredBackup

    data class Unreadable(
        val backupId: String,
        val playerId: Uuid?,
        val playerName: String,
    ) : StoredBackup
}
