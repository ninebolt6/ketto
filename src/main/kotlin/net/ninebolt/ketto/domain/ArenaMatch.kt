package net.ninebolt.ketto.domain

import kotlin.uuid.Uuid

data class ArenaMatch private constructor(
    val arenaId: Arena.Id,
    val requiredWins: Int,
    val state: ArenaState = ArenaState.Waiting,
    val epoch: Long = 0L,
) {
    init {
        require(requiredWins >= 1) { "requiredWins must be >= 1 (was $requiredWins)" }
    }

    companion object {
        fun new(arenaId: Arena.Id, requiredWins: Int): ArenaMatch = ArenaMatch(arenaId, requiredWins)
    }

    val participants: List<Participant> get() = state.participants

    val resolvesVoidFall: Boolean get() = state is ArenaState.Active

    val keepsInventoryOnDeath: Boolean get() = state is ArenaState.Paired

    val paired: ArenaState.Paired? get() = state as? ArenaState.Paired

    fun matchup(): Pair<SlottedParticipant, SlottedParticipant>? = (state as? ArenaState.Active)?.slotted

    fun participant(id: Uuid): Participant? = participants.firstOrNull { it.id == id }

    fun winsOf(id: Uuid): Int = (state as? ArenaState.Active)?.winsOf(id) ?: 0

    // Advancing the epoch invalidates running countdowns and pending resolution callbacks.
    private fun advance(next: ArenaState) = copy(state = next, epoch = epoch + 1)

    fun join(participant: Participant): Transition<JoinOutcome> = when (val s = state) {
        ArenaState.Waiting ->
            Transition(advance(ArenaState.OneMore(participant)), JoinOutcome.FirstJoined)

        is ArenaState.OneMore ->
            if (s.participant.id == participant.id) {
                Transition(this, JoinOutcome.Rejected)
            } else {
                Transition(
                    advance(ArenaState.Countdown.of(s.participant, participant)),
                    JoinOutcome.MatchReady,
                )
            }

        else -> Transition(this, JoinOutcome.Rejected)
    }

    fun joinConsentedPair(first: Participant, second: Participant): Transition<JoinOutcome> {
        if (state !is ArenaState.Waiting) return Transition(this, JoinOutcome.Rejected)
        return Transition(advance(ArenaState.Countdown.consented(first, second)), JoinOutcome.MatchReady)
    }

    fun leave(id: Uuid): Transition<LeaveOutcome> = when (val s = state) {
        is ArenaState.OneMore ->
            if (s.participant.id == id) {
                Transition(advance(ArenaState.Waiting), LeaveOutcome.Left(s.participant))
            } else {
                Transition(this, LeaveOutcome.NotWaiting)
            }

        is ArenaState.Countdown -> {
            val leaver = s.participants.firstOrNull { it.id == id }
            if (leaver == null) {
                Transition(this, LeaveOutcome.NotWaiting)
            } else {
                val opponent = if (s.first.id == id) s.second else s.first
                val next = if (s.consentLocked) ArenaState.Waiting else ArenaState.OneMore(opponent)
                val outcome = LeaveOutcome.CountdownCancelled(
                    leaver = leaver,
                    opponent = opponent,
                    opponentReturnedToWaiting = !s.consentLocked,
                )
                Transition(advance(next), outcome)
            }
        }

        else -> Transition(this, LeaveOutcome.NotWaiting)
    }

    fun forfeitActive(id: Uuid): Transition<ForfeitOutcome> {
        val participant = participant(id) ?: return Transition(this, ForfeitOutcome.NotParticipant)
        return when (val s = state) {
            is ArenaState.Active -> {
                val winner = s.participants.first { it.id != id }
                Transition(finished(), ForfeitOutcome.MatchEnded(winner, participant))
            }

            else -> Transition(this, ForfeitOutcome.NotActive)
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

        else -> Transition(this, DefeatOutcome.Rejected)
    }

    private fun defeat(id: Uuid, state: ArenaState.Active): Transition<DefeatOutcome> {
        val slotted = state.slotted.toList()
        val loser = slotted.firstOrNull { it.id == id }
            ?: return Transition(this, DefeatOutcome.Rejected)
        val winner = slotted.first { it.id != id }
        // End is judged on the win count before adding; the final kill is not added to the count.
        if (state.winsOf(winner.id) >= requiredWins - 1) {
            return Transition(finished(), DefeatOutcome.MatchEnded(winner.participant, loser.participant))
        }
        val next = ArenaState.RoundCountdown.of(
            first = state.first,
            second = state.second,
            firstWins = state.firstWins + if (state.first.id == winner.id) 1 else 0,
            secondWins = state.secondWins + if (state.second.id == winner.id) 1 else 0,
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
            Transition(advance(ArenaState.InGame.of(s.first, s.second, 0, 0)), true)

        else -> Transition(this, false)
    }

    fun resumeRound(): Transition<Boolean> = when (val s = state) {
        is ArenaState.RoundCountdown ->
            Transition(advance(ArenaState.InGame.of(s.first, s.second, s.firstWins, s.secondWins)), true)

        else -> Transition(this, false)
    }

    fun abort(): Transition<List<Participant>> = Transition(advance(ArenaState.Waiting), participants)

    private fun finished(): ArenaMatch = advance(ArenaState.Waiting)
}
