package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.DisplayPort
import net.ninebolt.ketto.application.port.InventoryBackupPort
import net.ninebolt.ketto.application.port.LobbyRepository
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.PlayerHandle
import net.ninebolt.ketto.application.port.PlayerPort
import net.ninebolt.ketto.application.port.ReturnState
import net.ninebolt.ketto.application.port.StoredBackup
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.uuid.Uuid

// Deferred callbacks are validated by comparing the still-pending BackupRef
class InventoryRecoveryService(
    private val backupPort: InventoryBackupPort,
    private val playerPort: PlayerPort,
    private val lobbyRepository: LobbyRepository,
    private val displayPort: DisplayPort,
    private val logger: Logger,
) {
    fun backupBeforeMatch(participants: List<Participant>) {
        backupPort.backupBeforeMatch(MatchId.new(), participants)
    }

    fun custodyOutstanding(playerId: Uuid): Boolean = try {
        backupPort.findPending(playerId) != null
    } catch (e: PersistenceException) {
        logger.log(Level.WARNING, "Could not check custody of $playerId; treating the inventory as free", e)
        false
    }

    fun findPending(playerId: Uuid): BackupRef? = backupPort.findPending(playerId)

    fun restoreVitalsCorrection(playerId: Uuid) {
        try {
            backupPort.restoreVitalsCorrection(playerId)
        } catch (e: PersistenceException) {
            logger.warning("Failed to resume vitals correction for $playerId: ${e.message}")
        }
    }

    fun restoreNow(handle: PlayerHandle, ref: BackupRef): RestoreOutput? {
        if (handle.dead || backupPort.findPending(handle.id) != ref) return null
        val returnState = restorePayload(handle, ref) ?: return null
        return RestoreOutput(returnState)
    }

    private fun restorePayload(handle: PlayerHandle, ref: BackupRef): ReturnState? {
        handle.clearPotionEffects()
        displayPort.clearScoreboard(handle.id)
        return try {
            val returnState = backupPort.restore(ref)
            discardRestored(handle, ref)
            returnState
        } catch (e: PersistenceException) {
            logger.log(
                Level.SEVERE,
                "Could not restore inventory for ${handle.name} (${handle.id}); backup retained",
                e,
            )
            null
        }
    }

    private fun discardRestored(handle: PlayerHandle, ref: BackupRef) {
        try {
            backupPort.discard(ref)
        } catch (e: PersistenceException) {
            // A failed delete leaves the record on disk; re-restoring on next startup is the safe side
            logger.log(
                Level.SEVERE,
                "Could not discard restored backup for ${handle.name} (${handle.id}); record retained",
                e,
            )
        }
    }

    fun teleportBack(handle: PlayerHandle, returnState: ReturnState?) {
        if (returnState != null && handle.teleport(returnState.position)) {
            handle.restoreMovement(returnState.movement)
            return
        }
        if (returnState != null) {
            logger.warning("Could not return ${handle.name} to their pre-match position; using the lobby")
        }
        teleportLobby(handle)
    }

    fun teleportLobby(handle: PlayerHandle) {
        val position = try {
            lobbyRepository.findLobby()
        } catch (e: PersistenceException) {
            logger.log(Level.WARNING, "Could not read the lobby for ${handle.name}; skipping teleport", e)
            return
        }
        if (position == null) {
            logger.warning("Lobby is not set; skipping teleport for ${handle.name}")
            return
        }
        if (!handle.teleport(position)) {
            logger.warning("Could not teleport ${handle.name} to the lobby")
        }
    }

    // Shutdown runs no future ticks; dead players keep their record until their respawn completes
    fun restoreAllOnline() {
        val refs = try {
            backupPort.pendingRefs()
        } catch (e: PersistenceException) {
            logger.log(Level.WARNING, "Could not list pending backups; leaving records for next startup", e)
            return
        }
        refs.forEach { ref ->
            val handle = playerPort.findHandle(ref.playerId) ?: return@forEach
            if (!handle.dead) {
                val output = restoreNow(handle, ref)
                if (output != null) teleportBack(handle, output.returnState)
            }
        }
    }

    fun reportRemaining() {
        val stored = try {
            backupPort.inspectPending()
        } catch (e: PersistenceException) {
            logger.log(Level.WARNING, "Could not inspect pending recoveries", e)
            return
        }
        if (stored.isEmpty()) return
        val unreadable = stored.count { it is StoredBackup.Unreadable }
        val summary = if (unreadable > 0) {
            "${stored.size} pending recovery record(s) remain ($unreadable unreadable)"
        } else {
            "${stored.size} pending recovery record(s) remain"
        }
        logger.warning("$summary; run /ketto recovery list for details")
    }
}

class RestoreOutput(val returnState: ReturnState)
