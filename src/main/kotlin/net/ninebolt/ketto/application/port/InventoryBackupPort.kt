package net.ninebolt.ketto.application.port

import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import kotlin.uuid.Uuid

interface InventoryBackupPort {
    // on failure throws PersistenceException leaving both inventories untouched
    fun backupBeforeMatch(match: MatchId, participants: List<Participant>): List<BackupRef>

    // Applies the whole backup synchronously; only health and absorption settling may lag one tick
    fun restore(backup: BackupRef): ReturnState

    fun discard(backup: BackupRef)

    // Re-applies vitals still owed from a restore whose attribute settling never completed
    fun restoreVitalsCorrection(playerId: Uuid)

    // Deletes by the raw stored id so unreadable rows can be dropped; false when no row matches
    fun discardById(backupId: String): Boolean

    fun findPending(playerId: Uuid): BackupRef?

    fun pendingRefs(): List<BackupRef>

    fun inspectPending(): List<StoredBackup>
}
