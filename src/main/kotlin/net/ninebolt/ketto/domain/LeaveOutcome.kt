package net.ninebolt.ketto.domain

sealed interface LeaveOutcome {
    data class Left(val participant: Participant) : LeaveOutcome
    data class CountdownCancelled(
        val leaver: Participant,
        val opponent: Participant,
        val opponentReturnedToWaiting: Boolean,
    ) : LeaveOutcome
    data class Forfeited(val winner: Participant, val loser: Participant) : LeaveOutcome
    data object NotParticipant : LeaveOutcome
}
