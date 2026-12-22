package net.ninebolt.ketto.domain.fixtures

import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaMatch
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.DefeatCause
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.RequiredWins
import kotlin.uuid.Uuid

internal fun newParticipant(name: String): Participant = Participant.new(Uuid.random(), name)

internal val alice = newParticipant("Alice")
internal val bob = newParticipant("Bob")
internal val carol = newParticipant("Carol")
internal val dave = newParticipant("Dave")

internal fun arenaId(name: String): Arena.Id = Arena.Id.of(name) ?: error("invalid arena name: '$name'")

internal fun match(requiredWins: Int = 3) = ArenaMatch.new(arenaId("arena1"), RequiredWins.of(requiredWins))

internal fun startedMatch(requiredWins: Int = 3): ArenaMatch {
    var m = match(requiredWins)
    m = m.join(alice).match
    m = m.join(bob).match
    val began = m.beginMatch()
    check(began.outcome)
    return began.match
}

internal fun matchForKind(kind: ArenaState.Kind): ArenaMatch = when (kind) {
    ArenaState.Kind.WAITING -> match()
    ArenaState.Kind.ONEMORE -> match().join(alice).match
    ArenaState.Kind.COUNTDOWN -> match().join(alice).match.join(bob).match
    ArenaState.Kind.ROUNDCOUNTDOWN -> startedMatch().recordDefeat(bob.id, DefeatCause.FALL).match
    ArenaState.Kind.INGAME -> startedMatch()
}
