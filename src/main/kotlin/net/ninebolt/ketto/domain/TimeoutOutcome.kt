package net.ninebolt.ketto.domain

sealed interface TimeoutOutcome {
    data object Rejected : TimeoutOutcome
    data class Draw(val first: Participant, val second: Participant) : TimeoutOutcome
    data class Won(val winner: Participant, val loser: Participant) : TimeoutOutcome
}
