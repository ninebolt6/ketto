package net.ninebolt.ketto.application.port

import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import kotlin.uuid.Uuid

interface InventoryBackupPort {
    // on failure throws PersistenceException leaving both inventories untouched
    fun backupBeforeMatch(match: MatchId, participants: List<Participant>): List<BackupRef>

    // onExactRestore runs only after deferred state correction finishes; on failure the backup record is kept
    fun restore(backup: BackupRef, onExactRestore: () -> Unit): ReturnState

    fun discard(backup: BackupRef)

    fun findPending(playerId: Uuid): BackupRef?

    fun pendingRefs(): List<BackupRef>

    fun inspectPending(): List<StoredBackup>
}
