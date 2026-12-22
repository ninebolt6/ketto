package net.ninebolt.ketto.domain

import net.ninebolt.ketto.domain.fixtures.alice
import net.ninebolt.ketto.domain.fixtures.arenaId
import net.ninebolt.ketto.domain.fixtures.bob
import net.ninebolt.ketto.domain.fixtures.carol
import net.ninebolt.ketto.domain.fixtures.match
import net.ninebolt.ketto.domain.fixtures.matchForKind
import net.ninebolt.ketto.domain.fixtures.startedMatch
import net.ninebolt.ketto.domain.fixtures.testRequiredWins
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ArenaMatchTest {

    @Test
    fun `join transitions WAITING to ONEMORE to COUNTDOWN`() {
        val m0 = match()
        assertEquals(ArenaState.Kind.WAITING, m0.state.kind)
        val s1 = m0.join(alice, testRequiredWins)
        assertEquals(JoinOutcome.FirstJoined, s1.outcome)
        assertEquals(ArenaState.Kind.ONEMORE, s1.match.state.kind)
        val s2 = s1.match.join(bob, testRequiredWins)
        assertEquals(JoinOutcome.MatchReady, s2.outcome)
        assertEquals(ArenaState.Kind.COUNTDOWN, s2.match.state.kind)
    }

    @Test
    fun `join rejects third player and duplicate`() {
        var m = match()
        m = m.join(alice, testRequiredWins).match
        m = m.join(bob, testRequiredWins).match
        assertEquals(JoinOutcome.Rejected, m.join(carol, testRequiredWins).outcome)
        assertEquals(JoinOutcome.Rejected, m.join(alice, testRequiredWins).outcome)
        assertEquals(2, m.participants.size)
    }

    @Test
    fun `rejected join returns the same instance`() {
        val m = match().join(alice, testRequiredWins).match
        val dup = m.join(alice, testRequiredWins)
        assertEquals(JoinOutcome.Rejected, dup.outcome)
        assertSame(m, dup.match)
    }

    @Test
    fun `join rejected while ingame`() {
        val m = startedMatch()
        assertEquals(JoinOutcome.Rejected, m.join(carol, testRequiredWins).outcome)
    }

    @Test
    fun `winsOf is zero for a foreign id and before the match starts`() {
        val m = match().join(alice, testRequiredWins).match.join(bob, testRequiredWins).match
        assertEquals(0, m.winsOf(alice.id))
        assertEquals(0, startedMatch().winsOf(carol.id))
    }

    @Test
    fun `leave while onemore resets to waiting`() {
        val waiting = match().join(alice, testRequiredWins).match
        val step = waiting.leave(alice.id)
        assertEquals(LeaveOutcome.Left(alice), step.outcome)
        assertEquals(ArenaState.Kind.WAITING, step.match.state.kind)
        assertEquals(0, step.match.participants.size)
    }

    @Test
    fun `leave during countdown cancels countdown and returns opponent to waiting`() {
        val countdown = match().join(alice, testRequiredWins).match.join(bob, testRequiredWins).match
        val step = countdown.leave(alice.id)
        assertEquals(
            LeaveOutcome.CountdownCancelled(alice, bob, opponentReturnedToWaiting = true),
            step.outcome,
        )
        assertEquals(ArenaState.Kind.ONEMORE, step.match.state.kind)
        assertEquals(listOf(bob), step.match.participants)
        assertTrue(step.match.epoch > countdown.epoch)

        val secondLeaves = countdown.leave(bob.id)
        assertEquals(
            LeaveOutcome.CountdownCancelled(bob, alice, opponentReturnedToWaiting = true),
            secondLeaves.outcome,
        )
        assertEquals(ArenaState.Kind.ONEMORE, secondLeaves.match.state.kind)
        assertEquals(listOf(alice), secondLeaves.match.participants)
    }

    @Test
    fun `leave during consent-locked countdown releases both sides`() {
        val countdown = match().joinConsentedPair(alice, bob, RequiredWins.of(3)).match
        val step = countdown.leave(alice.id)
        assertEquals(
            LeaveOutcome.CountdownCancelled(alice, bob, opponentReturnedToWaiting = false),
            step.outcome,
        )
        assertEquals(ArenaState.Kind.WAITING, step.match.state.kind)
        assertTrue(step.match.participants.isEmpty())
        assertTrue(step.match.epoch > countdown.epoch)
    }

    @Test
    fun `leave during active match forfeits and awards win to opponent`() {
        val ingame = startedMatch()
        val fromIngame = ingame.leave(alice.id)
        assertEquals(LeaveOutcome.Forfeited(bob, alice), fromIngame.outcome)
        assertEquals(ArenaState.Kind.WAITING, fromIngame.match.state.kind)
        assertTrue(fromIngame.match.participants.isEmpty())
        assertTrue(fromIngame.match.epoch > ingame.epoch)

        val roundCountdown = ingame.recordDefeat(bob.id, DefeatCause.FALL).match
        val fromRoundCountdown = roundCountdown.leave(bob.id)
        assertEquals(LeaveOutcome.Forfeited(alice, bob), fromRoundCountdown.outcome)
        assertEquals(ArenaState.Kind.WAITING, fromRoundCountdown.match.state.kind)
        assertTrue(fromRoundCountdown.match.participants.isEmpty())
        assertTrue(fromRoundCountdown.match.epoch > roundCountdown.epoch)
    }

    @Test
    fun `leave is rejected for a non participant`() {
        assertEquals(LeaveOutcome.NotParticipant, match().leave(alice.id).outcome)
        val countdown = match().join(alice, testRequiredWins).match.join(bob, testRequiredWins).match
        assertEquals(LeaveOutcome.NotParticipant, countdown.leave(carol.id).outcome)
        val ingame = startedMatch()
        assertEquals(LeaveOutcome.NotParticipant, ingame.leave(carol.id).outcome)
        assertEquals(2, ingame.participants.size)
    }

    @Test
    fun `beginMatch requires COUNTDOWN with two participants`() {
        var m = match()
        assertFalse(m.beginMatch().outcome)
        m = m.join(alice, testRequiredWins).match
        assertFalse(m.beginMatch().outcome)
        m = m.join(bob, testRequiredWins).match
        val began = m.beginMatch()
        assertTrue(began.outcome)
        assertEquals(ArenaState.Kind.INGAME, began.match.state.kind)
        assertFalse(began.match.beginMatch().outcome)
    }

    @Test
    fun `forfeit while waiting exits without match end`() {
        var m = match()
        m = m.join(alice, testRequiredWins).match
        val step = m.forfeit(alice.id)
        assertTrue(step.outcome is ForfeitOutcome.WaitingExit)
        assertEquals(ArenaState.Kind.WAITING, step.match.state.kind)
        assertEquals(0, step.match.participants.size)
        assertEquals(ForfeitOutcome.NotParticipant, step.match.forfeit(alice.id).outcome)
    }

    @Test
    fun `forfeit during initial countdown unregisters and keeps opponent waiting`() {
        var countdown = match()
        countdown = countdown.join(alice, testRequiredWins).match
        countdown = countdown.join(bob, testRequiredWins).match
        val step = countdown.forfeit(alice.id)
        assertTrue(step.outcome is ForfeitOutcome.WaitingExit)
        assertEquals(alice, step.outcome.participant)
        assertEquals(ArenaState.Kind.ONEMORE, step.match.state.kind)
        assertEquals(listOf(bob), step.match.participants)
        assertTrue(step.match.epoch > countdown.epoch)
    }

    @Test
    fun `forfeit by second participant during countdown keeps first waiting`() {
        var countdown = match()
        countdown = countdown.join(alice, testRequiredWins).match
        countdown = countdown.join(bob, testRequiredWins).match
        val step = countdown.forfeit(bob.id)
        assertTrue(step.outcome is ForfeitOutcome.WaitingExit)
        assertEquals(bob, step.outcome.participant)
        assertEquals(ArenaState.Kind.ONEMORE, step.match.state.kind)
        assertEquals(listOf(alice), step.match.participants)
    }

    @Test
    fun `forfeit during ingame ends match for opponent`() {
        val ingame = startedMatch()
        val finished = ingame.forfeit(alice.id)
        assertTrue(finished.outcome is ForfeitOutcome.MatchEnded)
        assertEquals(bob, finished.outcome.winner)
        assertEquals(0, finished.match.participants.size)
        assertEquals(ArenaState.Kind.WAITING, finished.match.state.kind)
    }

    @Test
    fun `abort clears state and returns participants`() {
        val m = startedMatch()
        val step = m.abort()
        assertEquals(listOf(alice, bob), step.outcome)
        assertEquals(ArenaState.Kind.WAITING, step.match.state.kind)
        assertEquals(0, step.match.participants.size)
    }

    @Test
    fun `epoch advances on transitions and abort`() {
        var m = match()
        var previousEpoch = m.epoch
        fun assertAdvanced() {
            assertTrue(m.epoch > previousEpoch)
            previousEpoch = m.epoch
        }

        m = m.join(alice, testRequiredWins).match
        assertAdvanced()
        m = m.join(bob, testRequiredWins).match
        assertAdvanced()
        m = m.beginMatch().match
        assertAdvanced()
        m = m.recordDefeat(bob.id, DefeatCause.FALL).match
        assertAdvanced()
        m = m.abort().match
        assertAdvanced()
    }

    @Test
    fun `epoch advances when resuming a round`() {
        val waiting = ArenaMatch.new(arenaId("a1"))
        val roundCountdown = waiting.join(alice, testRequiredWins).match
            .join(bob, testRequiredWins).match
            .beginMatch().match
            .recordDefeat(bob.id, DefeatCause.FALL).match

        val resumed = roundCountdown.resumeRound()

        assertTrue(resumed.outcome)
        assertTrue(resumed.match.epoch > roundCountdown.epoch)
    }

    @Test
    fun `held snapshot is not mutated by later transitions`() {
        val snapshot = startedMatch()
        val after = snapshot.recordDefeat(bob.id, DefeatCause.FALL).match
        assertEquals(ArenaState.Kind.INGAME, snapshot.state.kind)
        assertEquals(0, snapshot.winsOf(alice.id))
        assertEquals(2, snapshot.participants.size)
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, after.state.kind)
        assertEquals(1, after.winsOf(alice.id))
    }

    @Test
    fun `participant lookup and roster ordering follow join order`() {
        var m = match()
        m = m.join(alice, testRequiredWins).match
        m = m.join(bob, testRequiredWins).match

        assertEquals(alice, m.participant(alice.id))
        assertNull(m.participant(carol.id))
        assertEquals(alice, m.participants[SpawnSlot.FIRST.index])
        assertEquals(bob, m.participants[SpawnSlot.SECOND.index])
    }

    @Test
    fun `paired exposes slot-mapped participants`() {
        var m = match()
        assertNull(m.paired)
        m = m.join(alice, testRequiredWins).match
        m = m.join(bob, testRequiredWins).match
        val (first, second) = m.paired!!.slotted

        assertEquals(alice, first.participant)
        assertEquals(SpawnSlot.FIRST, first.slot)
        assertEquals(bob, second.participant)
        assertEquals(SpawnSlot.SECOND, second.slot)
    }

    @Test
    fun `void fall resolution and matchup are only available while a round is active`() {
        ArenaState.Kind.entries.forEach { kind ->
            val match = matchForKind(kind)
            val active = kind == ArenaState.Kind.ROUNDCOUNTDOWN || kind == ArenaState.Kind.INGAME
            assertEquals(active, match.resolvesVoidFall, "$kind.resolvesVoidFall")
            assertEquals(active, match.matchup() != null, "$kind.matchup")
        }
    }

    @Test
    fun `death keeps the inventory only while a pair is committed`() {
        ArenaState.Kind.entries.forEach { kind ->
            val match = matchForKind(kind)
            val paired = kind == ArenaState.Kind.COUNTDOWN ||
                kind == ArenaState.Kind.ROUNDCOUNTDOWN ||
                kind == ArenaState.Kind.INGAME
            assertEquals(paired, match.keepsInventoryOnDeath, "$kind.keepsInventoryOnDeath")
        }
    }

    @Test
    fun `leave rejects a non participant while onemore`() {
        val onemore = match().join(alice, testRequiredWins).match
        assertEquals(LeaveOutcome.NotParticipant, onemore.leave(bob.id).outcome)
        assertEquals(1, onemore.participants.size)
    }

    @Test
    fun `factories reject invalid construction`() {
        assertFailsWith<IllegalArgumentException> {
            ArenaState.Countdown.of(alice, alice, RequiredWins.of(3))
        }
        assertFailsWith<IllegalArgumentException> {
            ArenaState.InGame.of(alice, alice, 0, 0, RequiredWins.of(3))
        }
        assertFailsWith<IllegalArgumentException> {
            ArenaState.InGame.of(alice, bob, -1, 0, RequiredWins.of(3))
        }
        assertFailsWith<IllegalArgumentException> {
            ArenaState.InGame.of(alice, bob, 0, -1, RequiredWins.of(3))
        }
        assertFailsWith<IllegalArgumentException> {
            ArenaState.RoundCountdown.of(alice, alice, 0, 0, RequiredWins.of(3))
        }
        assertFailsWith<IllegalArgumentException> {
            ArenaState.RoundCountdown.of(alice, bob, -1, 0, RequiredWins.of(3))
        }
        assertFailsWith<IllegalArgumentException> {
            ArenaState.RoundCountdown.of(alice, bob, 0, -1, RequiredWins.of(3))
        }
    }
}
