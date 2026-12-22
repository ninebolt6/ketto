package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.PlayerPort
import net.ninebolt.ketto.application.port.PresentationPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaMatch
import net.ninebolt.ketto.domain.DefeatCause
import net.ninebolt.ketto.domain.DefeatOutcome
import net.ninebolt.ketto.domain.ForfeitOutcome
import net.ninebolt.ketto.domain.JoinOutcome
import net.ninebolt.ketto.domain.LeaveOutcome
import net.ninebolt.ketto.domain.Participant
import kotlin.uuid.Uuid

class MatchParticipationService(
    private val sessions: ArenaSessions,
    private val playerPort: PlayerPort,
    private val presentationPort: PresentationPort,
    private val recovery: InventoryRecoveryService,
    private val progression: MatchProgressionService,
    private val signService: ArenaSignService,
) {

    fun findMatchOf(playerId: Uuid): ArenaMatch? = sessions.findMatchOf(playerId)

    fun findMatchIn(name: String): ArenaMatch? = sessions.findArenaId(name)?.let { sessions.findMatch(it) }

    fun join(playerId: Uuid, playerName: String, arenaId: Arena.Id): JoinOutput {
        if (sessions.isJoined(playerId)) return JoinOutput.AlreadyJoined
        val (arena, match) = sessions.findEntry(arenaId) ?: return JoinOutput.NotFound
        if (arena !is Arena.Enabled) return JoinOutput.NotEnabled
        val participant = Participant.new(playerId, playerName)

        val step = match.join(participant)
        val output = when (step.outcome) {
            JoinOutcome.FirstJoined -> JoinOutput.JoinedWaiting
            JoinOutcome.MatchReady -> JoinOutput.JoinedStarting
            JoinOutcome.Rejected -> return JoinOutput.Rejected
        }

        restoreIfPending(playerId, recovery, playerPort)?.let { return it }

        sessions.putMatch(step.match)
        if (step.outcome == JoinOutcome.MatchReady) progression.startInitialCountdown(arenaId, step.match.epoch)
        signService.refreshSign(step.match)
        return output
    }

    fun joinConsentedPair(
        firstId: Uuid,
        firstName: String,
        secondId: Uuid,
        secondName: String,
        arenaId: Arena.Id,
    ): JoinPairError? {
        if (sessions.isJoined(firstId) || sessions.isJoined(secondId)) return JoinPairError.AlreadyJoined
        val (arena, match) = sessions.findEntry(arenaId) ?: return JoinPairError.NotFound
        if (arena !is Arena.Enabled) return JoinPairError.NotEnabled

        val step = match.joinConsentedPair(Participant.new(firstId, firstName), Participant.new(secondId, secondName))
        if (step.outcome != JoinOutcome.MatchReady) return JoinPairError.Busy
        if (restoreIfPending(firstId, recovery, playerPort) != null) return JoinPairError.RestorePending
        if (restoreIfPending(secondId, recovery, playerPort) != null) return JoinPairError.RestorePending

        sessions.putMatch(step.match)
        progression.startInitialCountdown(match.arenaId, step.match.epoch)
        signService.refreshSign(step.match)
        return null
    }

    fun leave(playerId: Uuid): LeaveError? {
        val step = sessions.transactFor(playerId) { it.leave(playerId) }
            ?: return LeaveError.NotJoined
        return when (val outcome = step.outcome) {
            LeaveOutcome.NotWaiting -> LeaveError.NotWaiting

            is LeaveOutcome.Left -> {
                signService.refreshSign(step.match)
                null
            }

            is LeaveOutcome.CountdownCancelled -> {
                progression.cancelCountdown(step.match.arenaId)
                signService.refreshSign(step.match)
                presentationPort.countdownCancelled(
                    outcome.opponent.id,
                    outcome.leaver.name,
                    outcome.opponentReturnedToWaiting,
                )
                null
            }
        }
    }

    fun forfeit(playerId: Uuid): ForfeitError? {
        val step = sessions.transactFor(playerId) { it.forfeitActive(playerId) }
            ?: return ForfeitError.NotJoined
        return when (val outcome = step.outcome) {
            is ForfeitOutcome.MatchEnded -> {
                progression.finishMatch(step.match, outcome.winner, outcome.loser, DefeatCause.FORFEIT)
                null
            }

            ForfeitOutcome.NotActive,
            ForfeitOutcome.NotParticipant,
            is ForfeitOutcome.WaitingExit,
            -> ForfeitError.NotInMatch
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
                progression.cancelCountdown(step.match.arenaId)
                signService.refreshSign(step.match)
            }

            is ForfeitOutcome.MatchEnded -> {
                progression.finishMatch(step.match, outcome.winner, outcome.loser, DefeatCause.FORFEIT)
            }

            ForfeitOutcome.NotParticipant,
            ForfeitOutcome.NotActive,
            -> Unit
        }
    }

    fun restorePending(playerId: Uuid) {
        if (sessions.isJoined(playerId)) return
        val ref = recovery.findPending(playerId) ?: return
        val handle = playerPort.findHandle(playerId) ?: return
        if (handle.dead) {
            progression.requestRespawn(playerId)
            return
        }
        recovery.restoreNow(handle, ref)?.let { recovery.teleportBack(handle, it.returnState) }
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

private fun restoreIfPending(
    playerId: Uuid,
    recovery: InventoryRecoveryService,
    playerPort: PlayerPort,
): JoinOutput? {
    val ref = recovery.findPending(playerId)
    val handle = playerPort.findHandle(playerId)
    return when {
        ref == null -> null
        handle == null || handle.dead -> JoinOutput.Rejected
        recovery.restoreNow(handle, ref) == null -> JoinOutput.RestorePending
        else -> null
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

sealed interface LeaveError {
    data object NotWaiting : LeaveError
    data object NotJoined : LeaveError
}

sealed interface ForfeitError {
    data object NotJoined : ForfeitError
    data object NotInMatch : ForfeitError
}
