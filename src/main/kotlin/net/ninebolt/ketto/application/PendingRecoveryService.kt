package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.InventoryBackupPort
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.PlayerPort
import net.ninebolt.ketto.application.port.StoredBackup
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.uuid.Uuid

class PendingRecoveryService(
    private val sessions: ArenaSessions,
    private val backupPort: InventoryBackupPort,
    private val playerPort: PlayerPort,
    private val recovery: InventoryRecoveryService,
    private val logger: Logger,
) {
    fun inspect(): PendingRecoveryOutput {
        val stored = inspectStore() ?: return PendingRecoveryOutput.Unavailable
        return PendingRecoveryOutput.Listed(stored.mapNotNull(::classify))
    }

    fun apply(backupId: String): RecoveryApplyError? {
        val stored = inspectStore() ?: return RecoveryApplyError.Unavailable
        val entry = stored.firstOrNull { it.matchesId(backupId) } ?: return RecoveryApplyError.NotFound
        if (entry is StoredBackup.Unreadable) return RecoveryApplyError.Unreadable
        val ref = (entry as StoredBackup.Valid).ref
        val handle = playerPort.findHandle(ref.playerId) ?: return RecoveryApplyError.Offline(ref.playerName)
        if (handle.dead) return RecoveryApplyError.Dead(ref.playerName)
        val output = recovery.restoreNow(handle, ref) ?: return RecoveryApplyError.RestoreFailed
        recovery.teleportBack(handle, output.returnState)
        logger.info("Applied recovery backup $backupId for ${handle.name} (${ref.playerId})")
        return null
    }

    fun discard(backupId: String): RecoveryDiscardError? {
        val stored = inspectStore() ?: return RecoveryDiscardError.Unavailable
        val entry = stored.firstOrNull { it.matchesId(backupId) } ?: return RecoveryDiscardError.NotFound
        val deleted = try {
            backupPort.discardById(backupId)
        } catch (e: PersistenceException) {
            logger.log(Level.SEVERE, "Could not discard recovery backup $backupId", e)
            return RecoveryDiscardError.Unavailable
        }
        if (!deleted) return RecoveryDiscardError.NotFound
        logger.info(
            "Discarded recovery backup $backupId for ${entry.storedPlayerName}; returning-player restriction lifted",
        )
        return null
    }

    private fun inspectStore(): List<StoredBackup>? = try {
        backupPort.inspectPending()
    } catch (e: PersistenceException) {
        logger.log(Level.WARNING, "Could not inspect pending recoveries", e)
        null
    }

    private fun StoredBackup.matchesId(backupId: String): Boolean = when (this) {
        is StoredBackup.Valid -> ref.backupId.toString().equals(backupId, ignoreCase = true)
        is StoredBackup.Unreadable -> this.backupId.equals(backupId, ignoreCase = true)
    }

    private val StoredBackup.storedPlayerName: String
        get() = when (this) {
            is StoredBackup.Valid -> ref.playerName
            is StoredBackup.Unreadable -> playerName
        }

    private fun classify(stored: StoredBackup): PendingRecovery? = when (stored) {
        is StoredBackup.Unreadable -> PendingRecovery(
            backupId = stored.backupId,
            playerId = stored.playerId,
            playerName = stored.playerName,
            status = PendingRecoveryStatus.UNREADABLE,
        )

        is StoredBackup.Valid -> {
            if (sessions.isJoined(stored.ref.playerId)) {
                null
            } else {
                val handle = playerPort.findHandle(stored.ref.playerId)
                val status = when {
                    handle == null -> PendingRecoveryStatus.OFFLINE
                    handle.dead -> PendingRecoveryStatus.DEAD
                    else -> PendingRecoveryStatus.ONLINE
                }
                PendingRecovery(
                    backupId = stored.ref.backupId.toString(),
                    playerId = stored.ref.playerId,
                    playerName = stored.ref.playerName,
                    status = status,
                )
            }
        }
    }
}

data class PendingRecovery(
    val backupId: String,
    val playerId: Uuid?,
    val playerName: String,
    val status: PendingRecoveryStatus,
)

enum class PendingRecoveryStatus {
    OFFLINE,
    DEAD,
    ONLINE,
    UNREADABLE,
}

sealed interface PendingRecoveryOutput {
    data class Listed(val entries: List<PendingRecovery>) : PendingRecoveryOutput
    data object Unavailable : PendingRecoveryOutput
}

sealed interface RecoveryApplyError {
    data object NotFound : RecoveryApplyError
    data object Unavailable : RecoveryApplyError
    data object Unreadable : RecoveryApplyError
    data class Offline(val playerName: String) : RecoveryApplyError
    data class Dead(val playerName: String) : RecoveryApplyError
    data object RestoreFailed : RecoveryApplyError
}

sealed interface RecoveryDiscardError {
    data object NotFound : RecoveryDiscardError
    data object Unavailable : RecoveryDiscardError
}
