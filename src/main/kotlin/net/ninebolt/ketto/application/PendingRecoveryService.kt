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
    private val logger: Logger,
) {
    fun inspect(): PendingRecoveryOutput {
        val stored = try {
            backupPort.inspectPending()
        } catch (e: PersistenceException) {
            logger.log(Level.WARNING, "Could not inspect pending recoveries", e)
            return PendingRecoveryOutput.Unavailable
        }
        return PendingRecoveryOutput.Listed(stored.mapNotNull(::classify))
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
