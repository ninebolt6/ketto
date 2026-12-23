package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.Cancellation
import net.ninebolt.ketto.application.port.KitPort
import net.ninebolt.ketto.application.port.PlayerPort
import net.ninebolt.ketto.application.port.PresentationPort
import net.ninebolt.ketto.application.port.SchedulerPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaMatch
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.RequiredWins
import kotlin.uuid.Uuid

class ChallengeService(
    private val sessions: ArenaSessions,
    private val participation: MatchParticipationService,
    private val ports: ChallengePorts,
    private val timeoutSeconds: Long,
) {
    private data class Pending(
        val challengerId: Uuid,
        val challengerName: String,
        val targetId: Uuid,
        val targetName: String,
        val arenaId: Arena.Id,
        val requiredWins: RequiredWins,
        val expiry: Cancellation,
    )

    private val byTarget = mutableMapOf<Uuid, Pending>()

    init {
        sessions.onPlayerJoined(::cancelInvolving)
    }

    fun challenge(
        challengerId: Uuid,
        challengerName: String,
        targetName: String,
        arenaName: String?,
        requestedWins: Int? = null,
    ): ChallengeOutput {
        if (requestedWins != null && requestedWins < 1) return ChallengeOutput.InvalidWins
        if (sessions.isJoined(challengerId)) return ChallengeOutput.ChallengerInMatch
        val target = ports.player.findVisibleOnline(challengerId, targetName) ?: return ChallengeOutput.TargetNotOnline
        if (target.id == challengerId) return ChallengeOutput.SelfChallenge
        if (sessions.isJoined(target.id)) return ChallengeOutput.TargetInMatch
        if (byTarget.containsKey(target.id)) return ChallengeOutput.TargetAlreadyChallenged
        if (byTarget.values.any { it.challengerId == challengerId }) return ChallengeOutput.ChallengerAlreadyPending
        val match = when (val resolution = resolveArena(arenaName)) {
            is ArenaResolution.Found -> resolution.match
            is ArenaResolution.Missing -> return resolution.output
        }

        val requiredWins = requestedWins?.let(RequiredWins::of) ?: sessions.defaultRequiredWins
        val hasKit = ports.kit.hasKit(match.arenaId)
        val expiry = ports.scheduler.schedule(timeoutSeconds * TICKS_PER_SECOND) {
            val current = byTarget.remove(target.id) ?: return@schedule
            ports.presentation.challengeExpired(
                current.challengerId,
                current.challengerName,
                target.id,
                current.targetName,
            )
        }
        byTarget[target.id] = Pending(
            challengerId,
            challengerName,
            target.id,
            target.name,
            match.arenaId,
            requiredWins,
            expiry,
        )
        return ChallengeOutput.Sent(target.name, match.arenaId.name, requiredWins, hasKit, timeoutSeconds)
    }

    fun accept(targetId: Uuid, targetName: String): AcceptOutput {
        val pending = byTarget[targetId] ?: return AcceptOutput.NoChallenge
        val error = participation.joinConsentedPair(
            Participant.new(pending.challengerId, pending.challengerName),
            Participant.new(targetId, targetName),
            pending.arenaId,
            pending.requiredWins,
        )
        if (error != null) {
            when (error) {
                JoinPairError.AlreadyJoined,
                JoinPairError.NotFound,
                JoinPairError.NotEnabled,
                JoinPairError.Busy,
                -> discard(pending)

                is JoinPairError.RestorePending -> Unit
            }
            return AcceptOutput.Failed(error)
        }
        return AcceptOutput.Started(pending.challengerId, pending.challengerName, targetName, pending.arenaId.name)
    }

    fun deny(targetId: Uuid): DenyOutput {
        val pending = byTarget[targetId] ?: return DenyOutput.NoChallenge
        discard(pending)
        return DenyOutput.Denied(pending.challengerId, pending.challengerName)
    }

    fun cancel(challengerId: Uuid): CancelOutput {
        val pending = byTarget.values.firstOrNull { it.challengerId == challengerId }
            ?: return CancelOutput.NoChallenge
        discard(pending)
        return CancelOutput.Cancelled(pending.targetId, pending.targetName)
    }

    fun cancelInvolving(playerId: Uuid) {
        byTarget.values.filter { it.challengerId == playerId || it.targetId == playerId }.forEach(::discard)
    }

    private fun discard(pending: Pending) {
        byTarget.remove(pending.targetId)
        pending.expiry.cancel()
    }

    private fun resolveArena(arenaName: String?): ArenaResolution {
        if (arenaName != null) {
            val id = sessions.findArenaId(arenaName) ?: return ArenaResolution.Missing(ChallengeOutput.ArenaNotFound)
            if (sessions.findEnabledArena(id) == null) return ArenaResolution.Missing(ChallengeOutput.ArenaNotEnabled)
            val match = waitingMatch(id) ?: return ArenaResolution.Missing(ChallengeOutput.ArenaBusy)
            return ArenaResolution.Found(match)
        }
        val candidates = sessions.arenaIds()
            .filter { sessions.findEnabledArena(it) != null }
            .mapNotNull(::waitingMatch)
        if (candidates.isEmpty()) return ArenaResolution.Missing(ChallengeOutput.NoArenaAvailable)
        if (candidates.size > 1) return ArenaResolution.Missing(ChallengeOutput.ArenaUnspecified)
        return ArenaResolution.Found(candidates.first())
    }

    private fun waitingMatch(id: Arena.Id) = sessions.findMatch(id)?.takeIf { it.state is ArenaState.Waiting }

    private sealed interface ArenaResolution {
        data class Found(val match: ArenaMatch) : ArenaResolution
        data class Missing(val output: ChallengeOutput) : ArenaResolution
    }

    private companion object {
        const val TICKS_PER_SECOND = 20L
    }
}

data class ChallengePorts(
    val player: PlayerPort,
    val kit: KitPort,
    val scheduler: SchedulerPort,
    val presentation: PresentationPort,
)

sealed interface ChallengeOutput {
    data class Sent(
        val targetName: String,
        val arenaName: String,
        val requiredWins: RequiredWins,
        val hasKit: Boolean,
        val expirySeconds: Long,
    ) : ChallengeOutput
    data object ChallengerInMatch : ChallengeOutput
    data object TargetNotOnline : ChallengeOutput
    data object SelfChallenge : ChallengeOutput
    data object TargetInMatch : ChallengeOutput
    data object TargetAlreadyChallenged : ChallengeOutput
    data object ChallengerAlreadyPending : ChallengeOutput
    data object InvalidWins : ChallengeOutput
    data object ArenaNotFound : ChallengeOutput
    data object ArenaNotEnabled : ChallengeOutput
    data object ArenaBusy : ChallengeOutput
    data object ArenaUnspecified : ChallengeOutput
    data object NoArenaAvailable : ChallengeOutput
}

sealed interface AcceptOutput {
    data class Started(
        val challengerId: Uuid,
        val challengerName: String,
        val targetName: String,
        val arenaName: String,
    ) : AcceptOutput
    data class Failed(val cause: JoinPairError) : AcceptOutput
    data object NoChallenge : AcceptOutput
}

sealed interface DenyOutput {
    data class Denied(val challengerId: Uuid, val challengerName: String) : DenyOutput
    data object NoChallenge : DenyOutput
}

sealed interface CancelOutput {
    data class Cancelled(val targetId: Uuid, val targetName: String) : CancelOutput
    data object NoChallenge : CancelOutput
}
