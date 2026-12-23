package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.fixtures.TestApp
import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.DefeatCause
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.RequiredWins
import net.ninebolt.ketto.domain.fixtures.arenaId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ChallengeServiceTest {

    @Test
    fun `challenge sends and schedules expiry`() {
        val app = TestApp(requiredWins = 5)
        app.newArena()
        val alice = app.players.add("Alice")
        app.players.add("Bob")

        val output = app.challenges.challenge(alice.id, alice.name, "Bob", "arena1")
        assertEquals(
            ChallengeOutput.Sent("Bob", "arena1", app.requiredWins, false, app.challengeTimeoutSeconds),
            output,
        )
        assertEquals(1, app.scheduler.oneShots.size)
        assertTrue(app.scheduler.oneShots.none { it.cancelled })
    }

    @Test
    fun `challenge reports whether the arena has a kit`() {
        val app = TestApp()
        val id = app.newArena()
        app.equipment.configuredKits += id
        val alice = app.players.add("Alice")
        app.players.add("Bob")

        val output = app.challenges.challenge(alice.id, alice.name, "Bob", "arena1")

        assertEquals(ChallengeOutput.Sent("Bob", "arena1", app.requiredWins, true, app.challengeTimeoutSeconds), output)
    }

    @Test
    fun `challenge rejects a nonpositive first-to count`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")

        listOf(0, -1).forEach { wins ->
            assertEquals(
                ChallengeOutput.InvalidWins,
                app.challenges.challenge(alice.id, alice.name, "Bob", "arena1", wins),
            )
        }
        assertTrue(app.scheduler.oneShots.isEmpty())
        assertEquals(AcceptOutput.NoChallenge, app.challenges.accept(bob.id, bob.name))
    }

    @Test
    fun `challenge first-to count decides the accepted match`() {
        val app = TestApp(requiredWins = 3)
        app.newArena()
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")

        val output = app.challenges.challenge(alice.id, alice.name, "Bob", "arena1", requestedWins = 2)
        assertEquals(
            ChallengeOutput.Sent("Bob", "arena1", RequiredWins.of(2), false, app.challengeTimeoutSeconds),
            output,
        )
        assertIs<AcceptOutput.Started>(app.challenges.accept(bob.id, bob.name))
        assertEquals(2, app.participation.findMatchIn("arena1")!!.paired!!.requiredWins.count)

        app.scheduler.tick(6)
        assertEquals(ArenaState.Kind.INGAME, app.state())
        assertTrue(app.participation.defeat(bob.id, DefeatCause.FALL))
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, app.state())

        app.scheduler.tick(8)
        assertEquals(ArenaState.Kind.INGAME, app.state())
        assertTrue(app.participation.defeat(bob.id, DefeatCause.FALL))
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertEquals(1, app.statsRepository.stats[alice.id]?.wins)
        assertEquals(1, app.statsRepository.stats[bob.id]?.losses)

        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(alice.id, alice.name, arenaId("arena1")))
        assertEquals(JoinOutput.JoinedStarting, app.participation.join(bob.id, bob.name, arenaId("arena1")))
        assertEquals(3, app.participation.findMatchIn("arena1")!!.paired!!.requiredWins.count)
    }

    @Test
    fun `challenge without arena resolves the only joinable arena`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        app.players.add("Bob")

        assertEquals(
            ChallengeOutput.Sent("Bob", "arena1", app.requiredWins, false, app.challengeTimeoutSeconds),
            app.challenges.challenge(alice.id, alice.name, "Bob", null),
        )
    }

    @Test
    fun `challenge without arena fails when none or several are joinable`() {
        val app = TestApp()
        val alice = app.players.add("Alice")
        app.players.add("Bob")

        assertEquals(ChallengeOutput.NoArenaAvailable, app.challenges.challenge(alice.id, alice.name, "Bob", null))

        val busy = TestApp()
        busy.newArena("a1")
        busy.newArena("a2")
        val carol = busy.players.add("Carol")
        busy.players.add("Dave")
        assertEquals(ChallengeOutput.ArenaUnspecified, busy.challenges.challenge(carol.id, carol.name, "Dave", null))
    }

    @Test
    fun `challenge rejects invalid targets and arenas`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")

        assertEquals(ChallengeOutput.TargetNotOnline, app.challenges.challenge(alice.id, alice.name, "Ghost", "arena1"))
        assertEquals(ChallengeOutput.SelfChallenge, app.challenges.challenge(alice.id, alice.name, "Alice", "arena1"))
        assertEquals(ChallengeOutput.ArenaNotFound, app.challenges.challenge(alice.id, alice.name, "Bob", "ghost"))

        val disabled = TestApp()
        disabled.newArena(enabled = false)
        val carol = disabled.players.add("Carol")
        disabled.players.add("Dave")
        assertEquals(
            ChallengeOutput.ArenaNotEnabled,
            disabled.challenges.challenge(carol.id, carol.name, "Dave", "arena1"),
        )

        app.players.disconnect(bob)
        assertEquals(ChallengeOutput.TargetNotOnline, app.challenges.challenge(alice.id, alice.name, "Bob", "arena1"))
    }

    @Test
    fun `challenge rejects busy participants and arenas`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        app.players.add("Bob")
        val carol = app.players.add("Carol")

        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(carol.id, carol.name, arenaId("arena1")))
        assertEquals(ChallengeOutput.ArenaBusy, app.challenges.challenge(alice.id, alice.name, "Bob", "arena1"))
        assertEquals(ChallengeOutput.ChallengerInMatch, app.challenges.challenge(carol.id, carol.name, "Bob", null))
        assertEquals(ChallengeOutput.TargetInMatch, app.challenges.challenge(alice.id, alice.name, "Carol", null))
    }

    @Test
    fun `challenge treats a target hidden from the challenger as offline`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")
        app.players.hide(alice, bob)

        assertEquals(ChallengeOutput.TargetNotOnline, app.challenges.challenge(alice.id, alice.name, "Bob", "arena1"))
    }

    @Test
    fun `duplicate challenges are rejected`() {
        val app = TestApp()
        app.newArena("a1")
        app.newArena("a2")
        val alice = app.players.add("Alice")
        app.players.add("Bob")
        val carol = app.players.add("Carol")

        assertIs<ChallengeOutput.Sent>(app.challenges.challenge(alice.id, alice.name, "Bob", "a1"))
        assertEquals(
            ChallengeOutput.TargetAlreadyChallenged,
            app.challenges.challenge(carol.id, carol.name, "Bob", "a2"),
        )
        assertEquals(
            ChallengeOutput.ChallengerAlreadyPending,
            app.challenges.challenge(alice.id, alice.name, "Carol", "a2"),
        )
    }

    @Test
    fun `accept starts the match countdown for both players`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")
        app.challenges.challenge(alice.id, alice.name, "Bob", "arena1")

        val output = app.challenges.accept(bob.id, bob.name)
        assertEquals(AcceptOutput.Started(alice.id, "Alice", "Bob", "arena1"), output)
        assertEquals(ArenaState.Kind.COUNTDOWN, app.state())
        assertEquals(1, app.scheduler.timers.size)
        assertTrue(app.scheduler.oneShots.all { it.cancelled })
        assertEquals(AcceptOutput.NoChallenge, app.challenges.accept(bob.id, bob.name))
    }

    @Test
    fun `accept without a challenge reports none`() {
        val app = TestApp()
        val bob = app.players.add("Bob")
        assertEquals(AcceptOutput.NoChallenge, app.challenges.accept(bob.id, bob.name))
    }

    @Test
    fun `accept fails while the arena is busy and discards the challenge`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")
        val carol = app.players.add("Carol")
        app.challenges.challenge(alice.id, alice.name, "Bob", "arena1")

        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(carol.id, carol.name, arenaId("arena1")))
        val output = app.challenges.accept(bob.id, bob.name)
        assertEquals(AcceptOutput.Failed(JoinPairError.Busy), output)
        assertEquals(ArenaState.Kind.ONEMORE, app.state())
        assertTrue(app.scheduler.oneShots.all { it.cancelled })

        assertEquals(LeaveOutput.Left, app.participation.leave(carol.id))
        assertEquals(AcceptOutput.NoChallenge, app.challenges.accept(bob.id, bob.name))
    }

    @Test
    fun `joining an arena cancels the pending challenge`() {
        val app = TestApp()
        app.newArena("a1")
        app.newArena("a2")
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")
        app.challenges.challenge(alice.id, alice.name, "Bob", "a1")

        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(alice.id, alice.name, arenaId("a2")))

        assertTrue(app.scheduler.oneShots.all { it.cancelled })
        assertEquals(AcceptOutput.NoChallenge, app.challenges.accept(bob.id, bob.name))
    }

    @Test
    fun `accept frees players who challenged either participant`() {
        val app = TestApp()
        app.newArena("a1")
        app.newArena("a2")
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")
        val carol = app.players.add("Carol")
        app.players.add("Dave")
        app.challenges.challenge(carol.id, carol.name, "Alice", "a2")
        app.challenges.challenge(alice.id, alice.name, "Bob", "a1")

        assertIs<AcceptOutput.Started>(app.challenges.accept(bob.id, bob.name))

        assertTrue(app.scheduler.oneShots.all { it.cancelled })
        assertEquals(DenyOutput.NoChallenge, app.challenges.deny(alice.id))
        assertIs<ChallengeOutput.Sent>(app.challenges.challenge(carol.id, carol.name, "Dave", "a2"))
    }

    @Test
    fun `accept discards the challenge when the arena is unavailable`() {
        val disabled = TestApp()
        disabled.newArena("a1")
        val carol = disabled.players.add("Carol")
        val dave = disabled.players.add("Dave")
        disabled.challenges.challenge(carol.id, carol.name, "Dave", "a1")
        assertEquals(null, disabled.administration.disable("a1"))
        assertEquals(AcceptOutput.Failed(JoinPairError.NotEnabled), disabled.challenges.accept(dave.id, dave.name))
        assertTrue(disabled.scheduler.oneShots.all { it.cancelled })
        assertEquals(AcceptOutput.NoChallenge, disabled.challenges.accept(dave.id, dave.name))

        val removed = TestApp()
        removed.newArena("a1")
        val eve = removed.players.add("Eve")
        val frank = removed.players.add("Frank")
        removed.challenges.challenge(eve.id, eve.name, "Frank", "a1")
        assertEquals(null, removed.administration.remove("a1"))
        assertEquals(AcceptOutput.Failed(JoinPairError.NotFound), removed.challenges.accept(frank.id, frank.name))
        assertTrue(removed.scheduler.oneShots.all { it.cancelled })
        assertEquals(AcceptOutput.NoChallenge, removed.challenges.accept(frank.id, frank.name))
    }

    @Test
    fun `accept names the participant whose restore is pending and preserves the challenge`() {
        listOf("Alice", "Bob").forEach { pendingName ->
            val app = TestApp()
            app.newArena()
            val alice = app.players.add("Alice")
            val bob = app.players.add("Bob")
            app.challenges.challenge(alice.id, alice.name, "Bob", "arena1")
            val pending = listOf(alice, bob).single { it.name == pendingName }
            app.equipment.seedBackup(BackupRef.new(MatchId.new(), pending.id, pending.name))
            app.equipment.failOnRestore = true

            assertEquals(
                AcceptOutput.Failed(JoinPairError.RestorePending(Participant.new(pending.id, pending.name))),
                app.challenges.accept(bob.id, bob.name),
            )
            assertTrue(app.scheduler.oneShots.none { it.cancelled })

            app.equipment.failOnRestore = false
            assertIs<AcceptOutput.Started>(app.challenges.accept(bob.id, bob.name))
            assertEquals(ArenaState.Kind.COUNTDOWN, app.state())
        }
    }

    @Test
    fun `cancel cancels the outgoing challenge and its expiry`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")
        app.challenges.challenge(alice.id, alice.name, "Bob", "arena1")

        assertEquals(CancelOutput.NoChallenge, app.challenges.cancel(bob.id))
        assertEquals(CancelOutput.Cancelled(bob.id, "Bob"), app.challenges.cancel(alice.id))
        assertTrue(app.scheduler.oneShots.all { it.cancelled })
        assertEquals(CancelOutput.NoChallenge, app.challenges.cancel(alice.id))
        assertEquals(AcceptOutput.NoChallenge, app.challenges.accept(bob.id, bob.name))
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertIs<ChallengeOutput.Sent>(app.challenges.challenge(alice.id, alice.name, "Bob", "arena1"))
    }

    @Test
    fun `deny cancels the challenge and its expiry`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")
        app.challenges.challenge(alice.id, alice.name, "Bob", "arena1")

        assertEquals(DenyOutput.Denied(alice.id, "Alice"), app.challenges.deny(bob.id))
        assertTrue(app.scheduler.oneShots.all { it.cancelled })
        assertEquals(AcceptOutput.NoChallenge, app.challenges.accept(bob.id, bob.name))
        assertEquals(DenyOutput.NoChallenge, app.challenges.deny(bob.id))
        assertEquals(ArenaState.Kind.WAITING, app.state())
    }

    @Test
    fun `expiry removes the challenge and notifies both players`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")
        app.challenges.challenge(alice.id, alice.name, "Bob", "arena1")

        app.scheduler.runOneShots()

        assertEquals(1, app.presentation.expiredChallenges.size)
        val expired = app.presentation.expiredChallenges.first()
        assertEquals(alice.id, expired.challengerId)
        assertEquals(bob.id, expired.targetId)
        assertEquals(AcceptOutput.NoChallenge, app.challenges.accept(bob.id, bob.name))
        assertEquals(ArenaState.Kind.WAITING, app.state())

        assertIs<ChallengeOutput.Sent>(app.challenges.challenge(alice.id, alice.name, "Bob", "arena1"))
        assertIs<AcceptOutput.Started>(app.challenges.accept(bob.id, bob.name))
    }

    @Test
    fun `cancelInvolving drops challenges on either side`() {
        val app = TestApp()
        app.newArena("a1")
        app.newArena("a2")
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")
        val carol = app.players.add("Carol")
        app.challenges.challenge(alice.id, alice.name, "Bob", "a1")
        app.challenges.challenge(carol.id, carol.name, "Alice", "a2")

        app.challenges.cancelInvolving(alice.id)

        assertEquals(AcceptOutput.NoChallenge, app.challenges.accept(bob.id, bob.name))
        assertEquals(DenyOutput.NoChallenge, app.challenges.deny(alice.id))
        assertTrue(app.scheduler.oneShots.all { it.cancelled })
    }
}
