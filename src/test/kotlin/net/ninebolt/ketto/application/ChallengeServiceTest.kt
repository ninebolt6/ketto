package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.fixtures.TestApp
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.fixtures.arenaId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ChallengeServiceTest {

    @Test
    fun `challenge sends and schedules expiry`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        app.players.add("Bob")

        val output = app.challenges.challenge(alice.id, alice.name, "Bob", "arena1")
        assertEquals(ChallengeOutput.Sent("Bob", "arena1", app.challengeTimeoutTicks / 20), output)
        assertEquals(1, app.scheduler.oneShots.size)
        assertTrue(app.scheduler.oneShots.none { it.cancelled })
    }

    @Test
    fun `challenge without arena resolves the only joinable arena`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        app.players.add("Bob")

        assertEquals(
            ChallengeOutput.Sent("Bob", "arena1", app.challengeTimeoutTicks / 20),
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
    fun `accept fails while the arena is busy but the challenge survives`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")
        val carol = app.players.add("Carol")
        app.challenges.challenge(alice.id, alice.name, "Bob", "arena1")

        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(carol.id, carol.name, arenaId("arena1")))
        val output = app.challenges.accept(bob.id, bob.name)
        assertEquals(AcceptOutput.Failed(JoinOutput.Rejected), output)
        assertEquals(ArenaState.Kind.ONEMORE, app.state())

        assertEquals(null, app.participation.leave(carol.id))
        assertIs<AcceptOutput.Started>(app.challenges.accept(bob.id, bob.name))
        assertEquals(ArenaState.Kind.COUNTDOWN, app.state())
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
    }

    @Test
    fun `rechallenge after expiry is allowed and only the latest expires`() {
        val app = TestApp()
        app.newArena()
        val alice = app.players.add("Alice")
        val bob = app.players.add("Bob")
        app.challenges.challenge(alice.id, alice.name, "Bob", "arena1")
        app.scheduler.runOneShots()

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
