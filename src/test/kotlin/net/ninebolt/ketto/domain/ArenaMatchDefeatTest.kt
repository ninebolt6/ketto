package net.ninebolt.ketto.domain

import net.ninebolt.ketto.domain.fixtures.alice
import net.ninebolt.ketto.domain.fixtures.bob
import net.ninebolt.ketto.domain.fixtures.carol
import net.ninebolt.ketto.domain.fixtures.match
import net.ninebolt.ketto.domain.fixtures.matchForKind
import net.ninebolt.ketto.domain.fixtures.startedMatch
import net.ninebolt.ketto.domain.fixtures.testRequiredWins
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ArenaMatchDefeatTest {

    @Test
    fun `nonfinal defeat awards round and enters ROUNDCOUNTDOWN`() {
        val m = startedMatch()
        val step = m.recordDefeat(bob.id, DefeatCause.FALL)
        assertTrue(step.outcome is DefeatOutcome.RoundWon)
        val outcome = step.outcome
        assertEquals(1, outcome.round)
        assertEquals(alice, outcome.winner.participant)
        assertEquals(bob, outcome.loser.participant)
        assertEquals(m.epoch + 1, step.match.epoch)
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, step.match.state.kind)
        assertEquals(1, step.match.winsOf(alice.id))
    }

    @Test
    fun `round won carries spawn slots for either winner`() {
        val firstWins = startedMatch().recordDefeat(bob.id, DefeatCause.FALL).outcome as DefeatOutcome.RoundWon
        val secondWins = startedMatch().recordDefeat(alice.id, DefeatCause.FALL).outcome as DefeatOutcome.RoundWon

        assertEquals(SpawnSlot.FIRST, firstWins.winner.slot)
        assertEquals(SpawnSlot.SECOND, firstWins.loser.slot)
        assertEquals(SpawnSlot.SECOND, secondWins.winner.slot)
        assertEquals(SpawnSlot.FIRST, secondWins.loser.slot)
    }

    @Test
    fun `requiredWins 3 ends on third defeat without counting final kill`() {
        var m = startedMatch()
        m = m.recordDefeat(bob.id, DefeatCause.FALL).match
        m = m.resumeRound().match
        m = m.recordDefeat(bob.id, DefeatCause.FALL).match
        m = m.resumeRound().match
        val step = m.recordDefeat(bob.id, DefeatCause.FALL)
        assertTrue(step.outcome is DefeatOutcome.MatchEnded)
        assertEquals(ArenaState.Kind.WAITING, step.match.state.kind)
        assertTrue(step.match.participants.isEmpty())
    }

    @Test
    fun `requiredWins 1 ends on first defeat`() {
        val m = startedMatch(requiredWins = 1)
        val step = m.recordDefeat(bob.id, DefeatCause.DEATH)
        assertTrue(step.outcome is DefeatOutcome.MatchEnded)
        assertEquals(alice, step.outcome.winner)
    }

    @Test
    fun `alternating winners reach match end at fifth round`() {
        var m = startedMatch()
        val sequence = listOf(bob.id, bob.id, alice.id, alice.id, bob.id)
        var outcome: DefeatOutcome = DefeatOutcome.Rejected
        sequence.withIndex().forEach { (i, loser) ->
            val step = m.recordDefeat(loser, DefeatCause.FALL)
            outcome = step.outcome
            if (i < 4) {
                assertTrue(outcome is DefeatOutcome.RoundWon)
                val resumed = step.match.resumeRound()
                assertTrue(resumed.outcome)
                m = resumed.match
            } else {
                m = step.match
            }
        }
        assertTrue(outcome is DefeatOutcome.MatchEnded)
        assertEquals(alice, outcome.winner)
    }

    @Test
    fun `each fall in ROUNDCOUNTDOWN scores but death is not`() {
        var m = startedMatch()
        var step = m.recordDefeat(bob.id, DefeatCause.FALL)
        m = step.match
        step = m.recordDefeat(bob.id, DefeatCause.FALL)
        assertTrue(step.outcome is DefeatOutcome.RoundWon)
        m = step.match
        val rejected = m.recordDefeat(alice.id, DefeatCause.DEATH)
        assertEquals(DefeatOutcome.Rejected, rejected.outcome)
        assertSame(m, rejected.match)
        assertEquals(2, m.winsOf(alice.id))
    }

    @Test
    fun `resumeRound returns to INGAME`() {
        var m = startedMatch()
        m = m.recordDefeat(bob.id, DefeatCause.FALL).match
        val resumed = m.resumeRound()
        assertTrue(resumed.outcome)
        m = resumed.match
        assertEquals(ArenaState.Kind.INGAME, m.state.kind)
        assertTrue(m.recordDefeat(bob.id, DefeatCause.DEATH).outcome is DefeatOutcome.RoundWon)
    }

    @Test
    fun `resumeRound is rejected outside ROUNDCOUNTDOWN`() {
        ArenaState.Kind.entries.filter { it != ArenaState.Kind.ROUNDCOUNTDOWN }.forEach { kind ->
            val match = matchForKind(kind)
            val step = match.resumeRound()
            assertFalse(step.outcome, kind.name)
            assertSame(match, step.match)
        }
    }

    @Test
    fun `defeat rejected when not paired`() {
        var m = match()
        assertEquals(DefeatOutcome.Rejected, m.recordDefeat(alice.id, DefeatCause.DEATH).outcome)
        m = m.join(alice, testRequiredWins).match
        assertEquals(DefeatOutcome.Rejected, m.recordDefeat(alice.id, DefeatCause.DEATH).outcome)
    }

    @Test
    fun `death during countdown aborts the match back to waiting`() {
        val m = match().join(alice, testRequiredWins).match.join(bob, testRequiredWins).match
        val step = m.recordDefeat(alice.id, DefeatCause.DEATH)

        val outcome = step.outcome
        assertTrue(outcome is DefeatOutcome.CountdownAborted)
        assertEquals(alice, outcome.dead)
        assertEquals(bob, outcome.opponent)
        assertEquals(m.epoch + 1, step.match.epoch)
        assertEquals(ArenaState.Kind.WAITING, step.match.state.kind)
        assertTrue(step.match.participants.isEmpty())
    }

    @Test
    fun `death of a non participant during countdown is rejected`() {
        val m = match().join(alice, testRequiredWins).match.join(bob, testRequiredWins).match
        val step = m.recordDefeat(carol.id, DefeatCause.DEATH)
        assertEquals(DefeatOutcome.Rejected, step.outcome)
        assertSame(m, step.match)
    }

    @Test
    fun `fall during countdown is rejected`() {
        val m = match().join(alice, testRequiredWins).match.join(bob, testRequiredWins).match
        val step = m.recordDefeat(alice.id, DefeatCause.FALL)
        assertEquals(DefeatOutcome.Rejected, step.outcome)
        assertSame(m, step.match)
    }

    @Test
    fun `defeat by non participant rejected`() {
        val m = startedMatch()
        assertEquals(DefeatOutcome.Rejected, m.recordDefeat(carol.id, DefeatCause.DEATH).outcome)
    }
}
