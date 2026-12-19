package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.DisplayPort
import net.ninebolt.ketto.application.port.InventoryBackupPort
import net.ninebolt.ketto.application.port.LobbyRepository
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.PlayerHandle
import net.ninebolt.ketto.application.port.PlayerPort
import net.ninebolt.ketto.application.port.ReturnState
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

    fun findPending(playerId: Uuid): BackupRef? = backupPort.findPending(playerId)

    fun restoreNow(handle: PlayerHandle, ref: BackupRef): RestoreOutput? {
        if (backupPort.findPending(handle.id) != ref) return null
        handle.clearPotionEffects()
        displayPort.clearScoreboard(handle.id)
        val returnState = try {
            backupPort.restore(ref)
        } catch (e: PersistenceException) {
            logger.log(
                Level.SEVERE,
                "Could not restore inventory for ${handle.name} (${handle.id}); backup retained",
                e,
            )
            return null
        }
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
        return RestoreOutput(returnState)
    }

    private fun restorePayload(handle: PlayerHandle, ref: BackupRef): Boolean {
        handle.clearPotionEffects()
        displayPort.clearScoreboard(handle.id)
        return try {
            backupPort.restore(ref)
            true
        } catch (e: PersistenceException) {
            logger.log(
                Level.SEVERE,
                "Could not restore inventory for ${handle.name} (${handle.id}); backup retained",
                e,
            )
            false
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

    // Shutdown runs no future ticks, so restores are synchronous; dead players cannot be teleported
    // and keep their record for next login
    fun restoreAllOnline() {
        val refs = try {
            backupPort.pendingRefs()
        } catch (e: PersistenceException) {
            logger.log(Level.WARNING, "Could not list pending backups; leaving records for next startup", e)
            return
        }
        refs.forEach { ref ->
            val handle = playerPort.findHandle(ref.playerId) ?: return@forEach
            if (handle.dead) {
                restorePayload(handle, ref)
            } else {
                val output = restoreNow(handle, ref)
                if (output != null) teleportBack(handle, output.returnState)
            }
        }
    }
}

class RestoreOutput(val returnState: ReturnState)
