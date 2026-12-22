package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.InventoryBackupPort
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.ReturnState
import net.ninebolt.ketto.application.port.StoredBackup
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.infrastructure.persistence.InspectedBackup
import net.ninebolt.ketto.infrastructure.persistence.PersistedBackup
import net.ninebolt.ketto.infrastructure.persistence.SqliteBackupStore
import kotlin.uuid.Uuid

class PaperInventoryBackup(
    private val backupStore: SqliteBackupStore,
    private val backupClock: BackupGameClock,
    private val codec: PaperBackupCodec,
    private val vitalsSettle: PaperVitalsSettle,
) : InventoryBackupPort {

    override fun backupBeforeMatch(match: MatchId, participants: List<Participant>): List<BackupRef> {
        val clockTick = backupClock.snapshot()
        val captured = participants.map { codec.capture(match, it, clockTick.restoreTick) }
        backupStore.saveBackups(captured, clockTick)
        backupClock.trackPendingBackups()
        return captured.map { it.ref }
    }

    override fun restore(backup: BackupRef): ReturnState = codec.restore(backup)

    override fun discard(backup: BackupRef) {
        backupStore.deleteBackup(backup)
    }

    override fun restoreVitalsCorrection(playerId: Uuid) = vitalsSettle.restoreVitalsCorrection(playerId)

    override fun discardById(backupId: String): Boolean = backupStore.deleteBackupById(backupId)

    override fun findPending(playerId: Uuid): BackupRef? = backupStore.findPending(playerId)

    override fun pendingRefs(): List<BackupRef> = backupStore.pendingRefs()

    override fun inspectPending(): List<StoredBackup> = backupStore.inspectBackups().map { entry ->
        when (entry) {
            is InspectedBackup.Unreadable -> StoredBackup.Unreadable(
                backupId = entry.backupId,
                playerId = entry.playerId,
                playerName = entry.playerName,
            )

            is InspectedBackup.Decoded -> validateStored(entry.backup)
        }
    }

    private fun validateStored(persisted: PersistedBackup): StoredBackup = try {
        codec.validate(persisted)
        StoredBackup.Valid(persisted.ref)
    } catch (_: PersistenceException) {
        StoredBackup.Unreadable(
            backupId = persisted.ref.backupId.toString(),
            playerId = persisted.ref.playerId,
            playerName = persisted.ref.playerName,
        )
    }
}
