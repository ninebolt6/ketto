package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.PlayerPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaMatch
import net.ninebolt.ketto.domain.JoinOutcome
import net.ninebolt.ketto.domain.Participant
import kotlin.uuid.Uuid

internal class MatchJoiner(
    private val sessions: ArenaSessions,
    private val playerPort: PlayerPort,
    private val recovery: InventoryRecoveryService,
    private val progression: MatchProgressionService,
    private val signService: ArenaSignService,
) {

    fun join(playerId: Uuid, playerName: String, arenaId: Arena.Id): JoinOutput = when {
        sessions.isJoined(playerId) -> JoinOutput.AlreadyJoined

        else -> when (val entry = sessions.findEntry(arenaId)) {
            null -> JoinOutput.NotFound
            else -> joinWithArena(entry.first, entry.second, Participant.new(playerId, playerName))
        }
    }

    private fun joinWithArena(arena: Arena, match: ArenaMatch, participant: Participant): JoinOutput {
        if (arena !is Arena.Enabled) return JoinOutput.NotEnabled
        val step = match.join(participant)
        val output = when (step.outcome) {
            JoinOutcome.FirstJoined -> JoinOutput.JoinedWaiting
            JoinOutcome.MatchReady -> JoinOutput.JoinedStarting
            JoinOutcome.Rejected -> JoinOutput.Rejected
        }
        val restoreOutput = if (output == JoinOutput.Rejected) null else restoreIfPending(participant.id)
        return when {
            output == JoinOutput.Rejected -> output

            restoreOutput != null -> restoreOutput

            else -> {
                sessions.putMatch(step.match)
                if (step.outcome == JoinOutcome.MatchReady) {
                    progression.startInitialCountdown(match.arenaId, step.match.epoch)
                }
                signService.refreshSign(step.match)
                output
            }
        }
    }

    fun joinConsentedPair(
        firstId: Uuid,
        firstName: String,
        secondId: Uuid,
        secondName: String,
        arenaId: Arena.Id,
    ): JoinPairError? = when {
        sessions.isJoined(firstId) || sessions.isJoined(secondId) -> JoinPairError.AlreadyJoined

        else -> when (val entry = sessions.findEntry(arenaId)) {
            null -> JoinPairError.NotFound

            else -> joinPairWithArena(
                entry.first,
                entry.second,
                Participant.new(firstId, firstName),
                Participant.new(secondId, secondName),
            )
        }
    }

    private fun joinPairWithArena(
        arena: Arena,
        match: ArenaMatch,
        first: Participant,
        second: Participant,
    ): JoinPairError? {
        if (arena !is Arena.Enabled) return JoinPairError.NotEnabled
        val step = match.joinConsentedPair(first, second)
        return when {
            step.outcome != JoinOutcome.MatchReady -> JoinPairError.Busy

            restoreIfPending(first.id) != null -> JoinPairError.RestorePending

            restoreIfPending(second.id) != null -> JoinPairError.RestorePending

            else -> {
                sessions.putMatch(step.match)
                progression.startInitialCountdown(match.arenaId, step.match.epoch)
                signService.refreshSign(step.match)
                null
            }
        }
    }

    private fun restoreIfPending(playerId: Uuid): JoinOutput? {
        val ref = recovery.findPending(playerId)
        val handle = playerPort.findHandle(playerId)
        return when {
            ref == null -> null
            handle == null || handle.dead -> JoinOutput.Rejected
            recovery.restoreNow(handle, ref) == null -> JoinOutput.RestorePending
            else -> null
        }
    }
}

sealed interface JoinOutput {
    data object JoinedWaiting : JoinOutput
    data object JoinedStarting : JoinOutput
    data object AlreadyJoined : JoinOutput
    data object NotEnabled : JoinOutput
    data object Rejected : JoinOutput
    data object RestorePending : JoinOutput
    data object NotFound : JoinOutput
}

sealed interface JoinPairError {
    data object AlreadyJoined : JoinPairError
    data object NotFound : JoinPairError
    data object NotEnabled : JoinPairError
    data object RestorePending : JoinPairError
    data object Busy : JoinPairError
}
