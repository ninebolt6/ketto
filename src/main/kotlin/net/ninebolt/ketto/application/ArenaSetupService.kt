package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.ArenaSignRepository
import net.ninebolt.ketto.application.port.KitPort
import net.ninebolt.ketto.application.port.LobbyRepository
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.SpawnSlot

class ArenaSetupService(
    private val sessions: ArenaSessions,
    private val signRepository: ArenaSignRepository,
    private val lobbyRepository: LobbyRepository,
    private val kitPort: KitPort,
) {
    fun findSetupStatus(name: String): ArenaSetupStatus? {
        val arena = sessions.findArena(name) ?: return null
        val missingSpawns = when (arena) {
            is Arena.Disabled -> arena.missingSpawns
            is Arena.Enabled -> emptyList()
        }
        return ArenaSetupStatus(
            arenaId = arena.id,
            enabled = arena.enabled,
            missingSpawns = missingSpawns,
            hasKit = kitPort.hasKit(arena.id),
            hasLobby = lobbyRepository.findLobby() != null,
            hasSign = signRepository.findSignLocation(arena.id) != null,
        )
    }
}

data class ArenaSetupStatus(
    val arenaId: Arena.Id,
    val enabled: Boolean,
    val missingSpawns: List<SpawnSlot>,
    val hasKit: Boolean,
    val hasLobby: Boolean,
    val hasSign: Boolean,
)
