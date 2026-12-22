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

internal val testRequiredWins = RequiredWins.of(3)

internal fun match() = ArenaMatch.new(arenaId("arena1"))

internal fun startedMatch(requiredWins: Int = 3): ArenaMatch {
    val wins = RequiredWins.of(requiredWins)
    var m = match()
    m = m.join(alice, wins).match
    m = m.join(bob, wins).match
    val began = m.beginMatch()
    check(began.outcome)
    return began.match
}

internal fun matchForKind(kind: ArenaState.Kind): ArenaMatch = when (kind) {
    ArenaState.Kind.WAITING -> match()
    ArenaState.Kind.ONEMORE -> match().join(alice, testRequiredWins).match
    ArenaState.Kind.COUNTDOWN -> match().join(alice, testRequiredWins).match.join(bob, testRequiredWins).match
    ArenaState.Kind.ROUNDCOUNTDOWN -> startedMatch().recordDefeat(bob.id, DefeatCause.FALL).match
    ArenaState.Kind.INGAME -> startedMatch()
}
