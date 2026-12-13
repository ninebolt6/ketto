package net.ninebolt.ketto.application.port

import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaMatch
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.BlockPosition
import kotlin.uuid.Uuid

interface DisplayPort {
    fun updateScoreboard(match: ArenaMatch)
    fun clearScoreboard(playerId: Uuid)
    fun updateSign(arena: Arena, position: BlockPosition, kind: ArenaState.Kind)
}
