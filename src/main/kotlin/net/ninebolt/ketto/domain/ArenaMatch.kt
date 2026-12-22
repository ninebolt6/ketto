package net.ninebolt.ketto.domain

import kotlin.uuid.Uuid

// One function per state-machine transition; splitting the class would fragment the transitions
@Suppress("TooManyFunctions")
data class ArenaMatch private constructor(
    val arenaId: Arena.Id,
    val state: ArenaState = ArenaState.Waiting,
    val epoch: Long = 0L,
) {
    companion object {
        fun new(arenaId: Arena.Id): ArenaMatch = ArenaMatch(arenaId)
    }

    val participants: List<Participant> get() = state.participants

    val resolvesVoidFall: Boolean get() = state is ArenaState.Active

    val paired: ArenaState.Paired? get() = state as? ArenaState.Paired

    fun matchup(): Pair<SlottedParticipant, SlottedParticipant>? = (state as? ArenaState.Active)?.slotted

    fun participant(id: Uuid): Participant? = participants.firstOrNull { it.id == id }

    fun winsOf(id: Uuid): Int = (state as? ArenaState.Active)?.winsOf(id) ?: 0

    // Advancing the epoch invalidates running countdowns and pending resolution callbacks.
    private fun advance(next: ArenaState) = copy(state = next, epoch = epoch + 1)

    fun join(participant: Participant, requiredWins: RequiredWins): Transition<JoinOutcome> = when (val s = state) {
        ArenaState.Waiting ->
            Transition(advance(ArenaState.OneMore(participant)), JoinOutcome.FirstJoined)

        is ArenaState.OneMore ->
            if (s.participant.id == participant.id) {
                Transition(this, JoinOutcome.Rejected)
            } else {
                Transition(
                    advance(ArenaState.Countdown.of(s.participant, participant, requiredWins)),
                    JoinOutcome.MatchReady,
                )
            }

        else -> Transition(this, JoinOutcome.Rejected)
    }

    fun joinConsentedPair(
        first: Participant,
        second: Participant,
        requiredWins: RequiredWins,
    ): Transition<JoinOutcome> {
        if (state !is ArenaState.Waiting) return Transition(this, JoinOutcome.Rejected)
        return Transition(advance(ArenaState.Countdown.consented(first, second, requiredWins)), JoinOutcome.MatchReady)
    }

    fun leave(id: Uuid): Transition<LeaveOutcome> {
        val participant = participant(id) ?: return Transition(this, LeaveOutcome.NotParticipant)
        return when (val s = state) {
            is ArenaState.OneMore ->
                Transition(advance(ArenaState.Waiting), LeaveOutcome.Left(participant))

            is ArenaState.Countdown -> {
                val opponent = if (s.first.id == id) s.second else s.first
                val next = if (s.consentLocked) ArenaState.Waiting else ArenaState.OneMore(opponent)
                val outcome = LeaveOutcome.CountdownCancelled(
                    leaver = participant,
                    opponent = opponent,
                    opponentReturnedToWaiting = !s.consentLocked,
                )
                Transition(advance(next), outcome)
            }

            is ArenaState.Active -> {
                val winner = s.participants.first { it.id != id }
                Transition(finished(), LeaveOutcome.Forfeited(winner, participant))
            }

            ArenaState.Waiting -> Transition(this, LeaveOutcome.NotParticipant)
        }
    }

    // COUNTDOWN is still pre-match (no teleport, backup, or scoring), so quitting unregisters instead of forfeiting.
    fun forfeit(id: Uuid): Transition<ForfeitOutcome> {
        val participant = participant(id) ?: return Transition(this, ForfeitOutcome.NotParticipant)
        return when (val s = state) {
            is ArenaState.Active -> {
                val winner = s.participants.first { it.id != id }
                Transition(finished(), ForfeitOutcome.MatchEnded(winner, participant))
            }

            is ArenaState.Countdown -> {
                val next = if (s.consentLocked) {
                    ArenaState.Waiting
                } else {
                    ArenaState.OneMore(if (s.first.id == id) s.second else s.first)
                }
                Transition(advance(next), ForfeitOutcome.WaitingExit(participant))
            }

            else -> Transition(advance(ArenaState.Waiting), ForfeitOutcome.WaitingExit(participant))
        }
    }

    fun recordDefeat(id: Uuid, cause: DefeatCause): Transition<DefeatOutcome> = when (val s = state) {
        is ArenaState.InGame -> defeat(id, s)

        is ArenaState.RoundCountdown ->
            if (cause == DefeatCause.FALL) {
                defeat(id, s)
            } else {
                Transition(this, DefeatOutcome.Rejected)
            }

        is ArenaState.Countdown ->
            if (cause == DefeatCause.DEATH) {
                countdownDeath(id, s)
            } else {
                Transition(this, DefeatOutcome.Rejected)
            }

        else -> Transition(this, DefeatOutcome.Rejected)
    }

    // COUNTDOWN is still pre-match, so a death aborts instead of scoring: both participants return to waiting.
    private fun countdownDeath(id: Uuid, state: ArenaState.Countdown): Transition<DefeatOutcome> {
        val dead = state.participants.firstOrNull { it.id == id }
            ?: return Transition(this, DefeatOutcome.Rejected)
        val opponent = state.participants.first { it.id != id }
        return Transition(advance(ArenaState.Waiting), DefeatOutcome.CountdownAborted(dead, opponent))
    }

    private fun defeat(id: Uuid, state: ArenaState.Active): Transition<DefeatOutcome> {
        val slotted = state.slotted.toList()
        val loser = slotted.firstOrNull { it.id == id }
            ?: return Transition(this, DefeatOutcome.Rejected)
        val winner = slotted.first { it.id != id }
        // End is judged on the win count before adding; the final kill is not added to the count.
        if (state.winsOf(winner.id) >= state.requiredWins.count - 1) {
            return Transition(finished(), DefeatOutcome.MatchEnded(winner.participant, loser.participant))
        }
        val next = ArenaState.RoundCountdown.of(
            first = state.first,
            second = state.second,
            firstWins = state.firstWins + if (state.first.id == winner.id) 1 else 0,
            secondWins = state.secondWins + if (state.second.id == winner.id) 1 else 0,
            requiredWins = state.requiredWins,
        )
        return Transition(
            advance(next),
            DefeatOutcome.RoundWon(
                round = next.firstWins + next.secondWins,
                winner = winner,
                loser = loser,
            ),
        )
    }

    fun beginMatch(): Transition<Boolean> = when (val s = state) {
        is ArenaState.Countdown ->
            Transition(
                advance(
                    ArenaState.InGame.of(
                        first = s.first,
                        second = s.second,
                        firstWins = 0,
                        secondWins = 0,
                        requiredWins = s.requiredWins,
                    ),
                ),
                true,
            )

        else -> Transition(this, false)
    }

    fun resumeRound(): Transition<Boolean> = when (val s = state) {
        is ArenaState.RoundCountdown ->
            Transition(
                advance(
                    ArenaState.InGame.of(
                        first = s.first,
                        second = s.second,
                        firstWins = s.firstWins,
                        secondWins = s.secondWins,
                        requiredWins = s.requiredWins,
                    ),
                ),
                true,
            )

        else -> Transition(this, false)
    }

    fun abort(): Transition<List<Participant>> = Transition(advance(ArenaState.Waiting), participants)

    private fun finished(): ArenaMatch = advance(ArenaState.Waiting)
}
