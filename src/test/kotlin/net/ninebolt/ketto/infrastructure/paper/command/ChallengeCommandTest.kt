package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.drainMessages
import net.ninebolt.ketto.infrastructure.paper.fixtures.runCommand
import net.ninebolt.ketto.infrastructure.paper.fixtures.tabComplete
import net.ninebolt.ketto.infrastructure.paper.fixtures.uuid
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ChallengeCommandTest {

    @TempDir
    lateinit var folder: File

    private lateinit var env: TestEnv

    @BeforeEach
    fun setup() {
        env = TestEnv(folder)
    }

    @AfterEach
    fun tearDown() {
        env.close()
    }

    @Test
    fun `challenge without arguments shows usage`() {
        val p = env.player("Alice")
        env.runCommand(p, "challenge")
        assertTrue(p.drainMessages().any { it.contains("/ketto challenge <player> [arena]") })
    }

    @Test
    fun `challenge notifies both players`() {
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")

        env.runCommand(alice, "challenge", "Bob", "arena1")

        assertTrue(alice.drainMessages().any { it.contains("Challenge sent to Bob in arena arena1") })
        assertTrue(bob.drainMessages().any { it.contains("Alice has challenged you in arena arena1 (first to 3)!") })
    }

    @Test
    fun `challenge received message reflects configured required wins`() {
        env.close()
        env = TestEnv(folder, requiredWins = 5)
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")

        env.runCommand(alice, "challenge", "Bob", "arena1")

        assertTrue(bob.drainMessages().any { it.contains("Alice has challenged you in arena arena1 (first to 5)!") })
    }

    @Test
    fun `challenge without arena uses the only joinable arena`() {
        env.newArena()
        val alice = env.player("Alice")
        env.player("Bob")

        env.runCommand(alice, "challenge", "Bob")
        assertTrue(alice.drainMessages().any { it.contains("Challenge sent to Bob in arena arena1") })
    }

    @Test
    fun `challenge rejects offline targets and self`() {
        env.newArena()
        val alice = env.player("Alice")

        env.runCommand(alice, "challenge", "Ghost")
        assertTrue(alice.drainMessages().any { it.contains("That player is not online") })

        env.runCommand(alice, "challenge", "Alice")
        assertTrue(alice.drainMessages().any { it.contains("You cannot challenge yourself") })
    }

    @Test
    fun `completion quotes arena names with spaces and the quoted form runs`() {
        env.newArena("my arena")
        val alice = env.player("Alice")
        env.player("Bob")

        assertEquals(listOf("\"my arena\""), env.tabComplete(alice, "challenge", "Bob", ""))

        env.runCommand(alice, "challenge", "Bob", "\"my arena\"")
        assertTrue(alice.drainMessages().any { it.contains("Challenge sent to Bob in arena my arena") })
    }

    @Test
    fun `challenge rejects an unknown arena`() {
        env.newArena()
        val alice = env.player("Alice")
        env.player("Bob")

        env.runCommand(alice, "challenge", "Bob", "ghost")
        assertTrue(alice.drainMessages().any { it.contains("That arena does not exist") })
    }

    @Test
    fun `accept starts the countdown and notifies both players`() {
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")
        env.runCommand(alice, "challenge", "Bob", "arena1")
        alice.drainMessages()
        bob.drainMessages()

        env.runCommand(bob, "accept")

        assertTrue(bob.drainMessages().any { it.contains("You accepted Alice's challenge!") })
        assertTrue(alice.drainMessages().any { it.contains("Bob accepted your challenge!") })
        assertEquals(ArenaState.Kind.COUNTDOWN, env.state("arena1"))
    }

    @Test
    fun `accept and deny without a challenge report none`() {
        val bob = env.player("Bob")

        env.runCommand(bob, "accept")
        assertTrue(bob.drainMessages().any { it.contains("You have no pending challenge") })

        env.runCommand(bob, "deny")
        assertTrue(bob.drainMessages().any { it.contains("You have no pending challenge") })
    }

    @Test
    fun `deny notifies both players and keeps the arena waiting`() {
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")
        env.runCommand(alice, "challenge", "Bob", "arena1")
        alice.drainMessages()
        bob.drainMessages()

        env.runCommand(bob, "deny")

        assertTrue(bob.drainMessages().any { it.contains("You denied Alice's challenge") })
        assertTrue(alice.drainMessages().any { it.contains("Bob denied your challenge") })
        assertEquals(ArenaState.Kind.WAITING, env.state("arena1"))

        env.runCommand(bob, "accept")
        assertTrue(bob.drainMessages().any { it.contains("You have no pending challenge") })
    }

    @Test
    fun `a quitting challenger cancels the challenge`() {
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")
        env.runCommand(alice, "challenge", "Bob", "arena1")

        alice.disconnect()

        env.runCommand(bob, "accept")
        assertTrue(bob.drainMessages().any { it.contains("You have no pending challenge") })
        assertEquals(ArenaState.Kind.WAITING, env.state("arena1"))
    }

    @Test
    fun `a disconnect before a challenged match starts releases both players`() {
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")
        env.runCommand(alice, "challenge", "Bob", "arena1")
        env.runCommand(bob, "accept")
        assertEquals(ArenaState.Kind.COUNTDOWN, env.state("arena1"))

        alice.disconnect()

        assertEquals(ArenaState.Kind.WAITING, env.state("arena1"))
        assertNull(env.participation.findMatchOf(bob.uuid))
    }

    @Test
    fun `challenge tab completion suggests online players`() {
        env.player("Alice")
        env.player("Bob")
        val carol = env.player("Carol")

        assertEquals(listOf("Alice", "Bob"), env.tabComplete(carol, "challenge", "").sorted())
    }

    @Test
    fun `challenge hides players the challenger cannot see`() {
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")
        alice.hidePlayer(env.plugin, bob)

        env.runCommand(alice, "challenge", "Bob", "arena1")
        assertTrue(alice.drainMessages().any { it.contains("That player is not online") })
        assertTrue(env.tabComplete(alice, "challenge", "").none { it == "Bob" })
    }
}
