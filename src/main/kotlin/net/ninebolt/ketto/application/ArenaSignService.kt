package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.ArenaSignRepository
import net.ninebolt.ketto.application.port.DisplayPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.BlockPosition
import java.util.logging.Level
import java.util.logging.Logger

class ArenaSignService(
    private val sessions: ArenaSessions,
    private val signRepository: ArenaSignRepository,
    private val displayPort: DisplayPort,
    private val logger: Logger,
) {
    fun findSignOwner(position: BlockPosition): Arena.Id? = signRepository.findSignOwner(position)

    fun setSign(id: Arena.Id, position: BlockPosition): Boolean {
        val (arena, match) = sessions.findEntry(id) ?: return false
        val owner = signRepository.findSignOwner(position)
        if (owner != null && owner != arena.id) return false
        signRepository.setSign(arena.id, position)
        displayPort.updateSign(arena, position, match.state.kind)
        return true
    }

    @Suppress("TooGenericExceptionCaught")
    fun refreshSign(id: Arena.Id) {
        try {
            val position = signRepository.findSignLocation(id) ?: return
            val (arena, match) = sessions.findEntry(id) ?: return
            displayPort.updateSign(arena, position, match.state.kind)
        } catch (e: Exception) {
            logger.log(Level.SEVERE, "Could not refresh the sign of arena ${id.name}", e)
        }
    }

    fun clearSign(id: Arena.Id): Boolean {
        val arena = sessions.findArena(id) ?: return false
        if (signRepository.findSignLocation(arena.id) == null) return false
        signRepository.clearSign(arena.id)
        return true
    }
}
