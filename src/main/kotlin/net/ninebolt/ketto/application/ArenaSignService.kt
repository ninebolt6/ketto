package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.ArenaSignRepository
import net.ninebolt.ketto.application.port.DisplayPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaMatch
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.BlockPosition

class ArenaSignService(
    private val sessions: ArenaSessions,
    private val signRepository: ArenaSignRepository,
    private val displayPort: DisplayPort,
) {
    fun findSignOwner(position: BlockPosition): Arena.Id? = signRepository.findSignOwner(position)

    fun setSign(id: Arena.Id, position: BlockPosition): Boolean {
        val entry = sessions.findEntry(id)
        val owner = signRepository.findSignOwner(position)
        return if (entry == null || (owner != null && owner != entry.first.id)) {
            false
        } else {
            val (arena, match) = entry
            signRepository.setSign(arena.id, position)
            displayPort.updateSign(arena, position, match.state.kind)
            true
        }
    }

    fun refreshSign(arena: Arena.Id, state: ArenaState) {
        val position = signRepository.findSignLocation(arena) ?: return
        val resolved = sessions.findArena(arena) ?: return
        displayPort.updateSign(resolved, position, state.kind)
    }

    // A superseded match snapshot must not overwrite the live sign
    fun refreshSign(match: ArenaMatch) {
        if (sessions.findMatch(match.arenaId) === match) refreshSign(match.arenaId, match.state)
    }

    fun clearSign(id: Arena.Id): Boolean {
        val arena = sessions.findArena(id)
        return if (arena == null || signRepository.findSignLocation(arena.id) == null) {
            false
        } else {
            signRepository.clearSign(arena.id)
            true
        }
    }
}
