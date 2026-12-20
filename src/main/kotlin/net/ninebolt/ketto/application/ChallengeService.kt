package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.Cancellation
import net.ninebolt.ketto.application.port.PlayerPort
import net.ninebolt.ketto.application.port.PresentationPort
import net.ninebolt.ketto.application.port.SchedulerPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaState
import kotlin.uuid.Uuid

class ChallengeService(
    private val sessions: ArenaSessions,
    private val playerPort: PlayerPort,
    private val participation: MatchParticipationService,
    private val schedulerPort: SchedulerPort,
    private val presentationPort: PresentationPort,
    private val timeoutSeconds: Long,
) {
    private data class Pending(
        val challengerId: Uuid,
        val challengerName: String,
        val targetId: Uuid,
        val targetName: String,
        val arenaId: Arena.Id,
        val expiry: Cancellation,
    )

    private val byTarget = mutableMapOf<Uuid, Pending>()

    fun challenge(challengerId: Uuid, challengerName: String, targetName: String, arenaName: String?): ChallengeOutput {
        return when {
            sessions.isJoined(challengerId) -> ChallengeOutput.ChallengerInMatch

            else -> when (val target = playerPort.findVisibleOnline(challengerId, targetName)) {
                null -> ChallengeOutput.TargetNotOnline

                else -> when {
                    target.id == challengerId -> ChallengeOutput.SelfChallenge

                    sessions.isJoined(target.id) -> ChallengeOutput.TargetInMatch

                    byTarget.containsKey(target.id) -> ChallengeOutput.TargetAlreadyChallenged

                    byTarget.values.any { it.challengerId == challengerId } -> ChallengeOutput.ChallengerAlreadyPending

                    else -> when (val resolution = resolveArena(arenaName)) {
                        is ArenaResolution.Missing -> resolution.output

                        is ArenaResolution.Found -> {
                            val arenaId = resolution.id
                            val expiry = schedulerPort.schedule(timeoutSeconds * TICKS_PER_SECOND) {
                                val current = byTarget.remove(target.id) ?: return@schedule
                                presentationPort.challengeExpired(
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
                                arenaId,
                                expiry,
                            )
                            ChallengeOutput.Sent(target.name, arenaId.name, timeoutSeconds)
                        }
                    }
                }
            }
        }
    }

    fun accept(targetId: Uuid, targetName: String): AcceptOutput = when (val pending = byTarget[targetId]) {
        null -> AcceptOutput.NoChallenge

        else -> {
            val error = participation.joinConsentedPair(
                pending.challengerId,
                pending.challengerName,
                targetId,
                targetName,
                pending.arenaId,
            )
            if (error != null) {
                AcceptOutput.Failed(error)
            } else {
                cancel(pending)
                AcceptOutput.Started(pending.challengerId, pending.challengerName, targetName, pending.arenaId.name)
            }
        }
    }

    fun deny(targetId: Uuid): DenyOutput {
        val pending = byTarget[targetId] ?: return DenyOutput.NoChallenge
        cancel(pending)
        return DenyOutput.Denied(pending.challengerId, pending.challengerName)
    }

    fun cancelInvolving(playerId: Uuid) {
        byTarget.values.filter { it.challengerId == playerId || it.targetId == playerId }.forEach(::cancel)
    }

    private fun cancel(pending: Pending) {
        byTarget.remove(pending.targetId)
        pending.expiry.cancel()
    }

    private fun resolveArena(arenaName: String?): ArenaResolution = if (arenaName != null) {
        when (val id = sessions.findArenaId(arenaName)) {
            null -> ArenaResolution.Missing(ChallengeOutput.ArenaNotFound)

            else -> when {
                sessions.findEnabledArena(id) == null -> ArenaResolution.Missing(ChallengeOutput.ArenaNotEnabled)
                !joinable(id) -> ArenaResolution.Missing(ChallengeOutput.ArenaBusy)
                else -> ArenaResolution.Found(id)
            }
        }
    } else {
        val candidates = sessions.arenaIds().filter { sessions.findEnabledArena(it) != null && joinable(it) }
        when {
            candidates.isEmpty() -> ArenaResolution.Missing(ChallengeOutput.NoArenaAvailable)
            candidates.size > 1 -> ArenaResolution.Missing(ChallengeOutput.ArenaUnspecified)
            else -> ArenaResolution.Found(candidates.first())
        }
    }

    private fun joinable(id: Arena.Id): Boolean = sessions.findMatch(id)?.state is ArenaState.Waiting

    private sealed interface ArenaResolution {
        data class Found(val id: Arena.Id) : ArenaResolution
        data class Missing(val output: ChallengeOutput) : ArenaResolution
    }

    private companion object {
        const val TICKS_PER_SECOND = 20L
    }
}

sealed interface ChallengeOutput {
    data class Sent(val targetName: String, val arenaName: String, val expirySeconds: Long) : ChallengeOutput
    data object ChallengerInMatch : ChallengeOutput
    data object TargetNotOnline : ChallengeOutput
    data object SelfChallenge : ChallengeOutput
    data object TargetInMatch : ChallengeOutput
    data object TargetAlreadyChallenged : ChallengeOutput
    data object ChallengerAlreadyPending : ChallengeOutput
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
