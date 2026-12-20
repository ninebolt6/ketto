package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.ArenaRepository
import net.ninebolt.ketto.application.port.ArenaSignRepository
import net.ninebolt.ketto.application.port.KitPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.EnableOutcome
import net.ninebolt.ketto.domain.SpawnSlot
import net.ninebolt.ketto.domain.WorldPosition
import kotlin.uuid.Uuid

class ArenaAdministrationService(
    private val sessions: ArenaSessions,
    private val arenaRepository: ArenaRepository,
    private val signRepository: ArenaSignRepository,
    private val kitPort: KitPort,
    private val progression: MatchProgressionService,
    private val signService: ArenaSignService,
) {
    fun arenaNames(): List<String> = sessions.arenaIds().map { it.name }

    fun findArenaId(name: String): Arena.Id? = sessions.findArenaId(name)

    fun create(name: String): CreateError? {
        val id = Arena.Id.of(name)
        return when {
            id == null -> CreateError.InvalidName

            sessions.findArenaId(name) != null -> CreateError.AlreadyExists

            else -> {
                val arena = Arena.Disabled.new(id)
                arenaRepository.save(arena)
                sessions.installArena(arena)
                null
            }
        }
    }

    fun remove(name: String): RemoveError? {
        val arena = sessions.findArena(name) ?: return RemoveError.NotFound
        progression.abort(arena.id)
        arenaRepository.delete(arena.id)
        sessions.removeArena(arena.id)
        signRepository.clearSign(arena.id)
        kitPort.forgetKit(arena.id)
        return null
    }

    fun enable(name: String): EnableError? = when (val arena = sessions.findArena(name)) {
        null -> EnableError.NotFound

        is Arena.Enabled -> EnableError.AlreadyEnabled

        is Arena.Disabled -> when (val outcome = arena.enable()) {
            is EnableOutcome.MissingSpawns -> EnableError.MissingSpawns(outcome.slots)

            is EnableOutcome.Ready -> {
                arenaRepository.save(outcome.arena)
                sessions.replaceArena(outcome.arena)
                sessions.findMatch(arena.id)?.let(signService::refreshSign)
                null
            }
        }
    }

    fun disable(name: String): DisableError? = when (val arena = sessions.findArena(name)) {
        null -> DisableError.NotFound

        is Arena.Disabled -> DisableError.AlreadyDisabled

        is Arena.Enabled -> {
            val next = arena.disable()
            arenaRepository.save(next)
            sessions.replaceArena(next)
            progression.abort(arena.id)
            null
        }
    }

    fun setSpawn(id: Arena.Id, slot: SpawnSlot, position: WorldPosition) {
        val arena = sessions.findArena(id) ?: return
        val next = arena.withSpawn(slot, position)
        arenaRepository.save(next)
        sessions.replaceArena(next)
    }

    fun setKit(id: Arena.Id, playerId: Uuid) {
        if (sessions.findArena(id) == null) return
        kitPort.saveKit(id, playerId)
    }
}

sealed interface CreateError {
    data object AlreadyExists : CreateError
    data object InvalidName : CreateError
}

sealed interface RemoveError {
    data object NotFound : RemoveError
}

sealed interface EnableError {
    data object AlreadyEnabled : EnableError
    data class MissingSpawns(val slots: List<SpawnSlot>) : EnableError
    data object NotFound : EnableError
}

sealed interface DisableError {
    data object AlreadyDisabled : DisableError
    data object NotFound : DisableError
}
