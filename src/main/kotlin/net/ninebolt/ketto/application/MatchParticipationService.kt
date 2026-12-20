package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.PlayerPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaMatch
import net.ninebolt.ketto.domain.DefeatCause
import net.ninebolt.ketto.domain.DefeatOutcome
import net.ninebolt.ketto.domain.ForfeitOutcome
import net.ninebolt.ketto.domain.LeaveOutcome
import kotlin.uuid.Uuid

class MatchParticipationService(
    private val sessions: ArenaSessions,
    private val playerPort: PlayerPort,
    private val recovery: InventoryRecoveryService,
    private val progression: MatchProgressionService,
    private val signService: ArenaSignService,
) {

    private val joiner = MatchJoiner(sessions, playerPort, recovery, progression, signService)

    fun findMatchOf(playerId: Uuid): ArenaMatch? = sessions.findMatchOf(playerId)

    fun findMatchIn(name: String): ArenaMatch? = sessions.findArenaId(name)?.let { sessions.findMatch(it) }

    fun join(
        playerId: Uuid,
        playerName: String,
        arenaId: Arena.Id,
    ): JoinOutput = joiner.join(playerId, playerName, arenaId)

    fun joinConsentedPair(
        firstId: Uuid,
        firstName: String,
        secondId: Uuid,
        secondName: String,
        arenaId: Arena.Id,
    ): JoinPairError? = joiner.joinConsentedPair(firstId, firstName, secondId, secondName, arenaId)

    fun leave(playerId: Uuid): LeaveError? = when (
        val step = sessions.transactFor(playerId) { it.leaveWaiting(playerId) }
    ) {
        null -> LeaveError.NotJoined

        else -> when (step.outcome) {
            LeaveOutcome.NotWaiting -> LeaveError.NotWaiting

            is LeaveOutcome.Left -> {
                signService.refreshSign(step.match)
                null
            }
        }
    }

    // During QuitEvent the adapter provides the disconnecting player's handle, so only the UUID is needed
    fun quit(playerId: Uuid) {
        val step = sessions.transactFor(playerId) { it.forfeit(playerId) }
        if (step == null) {
            recovery.findPending(playerId)?.let { ref ->
                playerPort.findHandle(playerId)?.let { handle ->
                    recovery.restoreNow(handle, ref)
                }
            }
            return
        }
        when (val outcome = step.outcome) {
            is ForfeitOutcome.WaitingExit -> {
                signService.refreshSign(step.match)
            }

            is ForfeitOutcome.MatchEnded -> {
                progression.finishMatch(step.match, outcome.winner, outcome.loser, DefeatCause.FORFEIT)
            }

            ForfeitOutcome.NotParticipant -> Unit
        }
    }

    fun restorePending(playerId: Uuid) {
        if (!sessions.isJoined(playerId)) {
            val ref = recovery.findPending(playerId)
            val handle = playerPort.findHandle(playerId)
            if (ref != null && handle != null) {
                if (handle.dead) {
                    progression.requestRespawn(playerId)
                } else {
                    recovery.restoreNow(handle, ref)?.let { recovery.teleportBack(handle, it.returnPosition) }
                }
            }
        }
    }

    fun respawned(playerId: Uuid) {
        if (sessions.isJoined(playerId)) return
        progression.releaseAfterRespawn(playerId)
    }

    fun defeat(playerId: Uuid, cause: DefeatCause): Boolean {
        val step = sessions.transactFor(playerId) { it.recordDefeat(playerId, cause) } ?: return false
        return when (val outcome = step.outcome) {
            DefeatOutcome.Rejected -> false

            is DefeatOutcome.RoundWon -> {
                progression.endRound(step.match, outcome, death = cause == DefeatCause.DEATH)
                true
            }

            is DefeatOutcome.MatchEnded -> {
                progression.finishMatch(step.match, outcome.winner, outcome.loser, cause)
                true
            }
        }
    }

    fun requestRespawn(playerId: Uuid) = progression.requestRespawn(playerId)
}

sealed interface LeaveError {
    data object NotWaiting : LeaveError
    data object NotJoined : LeaveError
}
