package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.DisplayPort
import net.ninebolt.ketto.application.port.InventoryBackupPort
import net.ninebolt.ketto.application.port.LobbyRepository
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.PlayerHandle
import net.ninebolt.ketto.application.port.PlayerPort
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.WorldPosition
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
        val position = if (handle.dead || backupPort.findPending(handle.id) != ref) {
            null
        } else {
            restorePayload(handle, ref)
        }
        if (position != null) {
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
        return position?.let(::RestoreOutput)
    }

    private fun restorePayload(handle: PlayerHandle, ref: BackupRef): WorldPosition? {
        handle.clearPotionEffects()
        displayPort.clearScoreboard(handle.id)
        return try {
            backupPort.restore(ref)
        } catch (e: PersistenceException) {
            logger.log(
                Level.SEVERE,
                "Could not restore inventory for ${handle.name} (${handle.id}); backup retained",
                e,
            )
            null
        }
    }

    fun teleportBack(handle: PlayerHandle, position: WorldPosition?) {
        if (position != null) {
            handle.teleport(position)
            return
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
        handle.teleport(position)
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
                if (output != null) teleportBack(handle, output.returnPosition)
            }
        }
    }
}

class RestoreOutput(val returnPosition: WorldPosition)
