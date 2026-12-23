package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.BlockPosition
import net.ninebolt.ketto.domain.fixtures.arenaId
import net.ninebolt.ketto.infrastructure.paper.PaperInventorySnapshot
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.drainMessages
import net.ninebolt.ketto.infrastructure.paper.fixtures.interact
import net.ninebolt.ketto.infrastructure.paper.fixtures.runCommand
import net.ninebolt.ketto.infrastructure.paper.fixtures.signBlock
import net.ninebolt.ketto.infrastructure.paper.fixtures.tabComplete
import net.ninebolt.ketto.infrastructure.paper.fixtures.uuid
import org.bukkit.Material
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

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
        assertTrue(p.drainMessages().any { it.contains("/ketto challenge <player> [arena] [wins]") })
    }

    @Test
    fun `challenge notifies both players`() {
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")

        env.runCommand(alice, "challenge", "Bob", "arena1")

        assertTrue(alice.drainMessages().any { it.contains("Challenge sent to Bob in arena arena1") })
        assertTrue(
            bob.drainMessages().any {
                it.contains("Alice has challenged you in arena arena1 (first to 3, no kit)!")
            },
        )
    }

    @Test
    fun `challenge received message reflects configured required wins`() {
        env.close()
        env = TestEnv(folder, requiredWins = 5)
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")

        env.runCommand(alice, "challenge", "Bob", "arena1")

        assertTrue(
            bob.drainMessages().any {
                it.contains("Alice has challenged you in arena arena1 (first to 5, no kit)!")
            },
        )
    }

    @Test
    fun `challenge with wins shows kit presence and applies the count on accept`() {
        val arena = env.newArena()
        env.setKit(arena, PaperInventorySnapshot(items = listOf(env.item(Material.IRON_SWORD))))
        val alice = env.player("Alice")
        val bob = env.player("Bob")

        env.runCommand(alice, "challenge", "Bob", "arena1", "2")

        assertTrue(
            bob.drainMessages().any {
                it.contains("Alice has challenged you in arena arena1 (first to 2, kit included)!")
            },
        )
        env.runCommand(bob, "accept")
        assertEquals(2, env.sessions.findMatch(arena)!!.paired!!.requiredWins.count)
        assertEquals(ArenaState.Kind.COUNTDOWN, env.state("arena1"))
    }

    @Test
    fun `challenge rejects a nonpositive first-to count`() {
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")

        env.runCommand(alice, "challenge", "Bob", "arena1", "0")

        assertTrue(alice.drainMessages().any { it.contains("The first-to count must be at least 1") })
        assertTrue(bob.drainMessages().isEmpty())
        assertEquals(ArenaState.Kind.WAITING, env.state("arena1"))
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
    fun `accept and deny and cancel without a challenge report none`() {
        val bob = env.player("Bob")

        env.runCommand(bob, "accept")
        assertTrue(bob.drainMessages().any { it.contains("You have no pending challenge") })

        env.runCommand(bob, "deny")
        assertTrue(bob.drainMessages().any { it.contains("You have no pending challenge") })

        env.runCommand(bob, "cancel")
        assertTrue(bob.drainMessages().any { it.contains("You have no pending challenge") })
    }

    @Test
    fun `cancel notifies both players and cancels the expiry timer`() {
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")
        env.runCommand(alice, "challenge", "Bob", "arena1")
        alice.drainMessages()
        bob.drainMessages()

        env.runCommand(bob, "cancel")
        assertTrue(bob.drainMessages().any { it.contains("You have no pending challenge") })

        env.runCommand(alice, "cancel")
        assertTrue(alice.drainMessages().any { it.contains("You cancelled your challenge to Bob") })
        assertTrue(bob.drainMessages().any { it.contains("Alice cancelled their challenge") })
        assertEquals(ArenaState.Kind.WAITING, env.state("arena1"))

        env.runCommand(bob, "accept")
        assertTrue(bob.drainMessages().any { it.contains("You have no pending challenge") })

        env.tick(TestEnv.CHALLENGE_TIMEOUT_TICKS.toInt() + 1)
        assertTrue(alice.drainMessages().isEmpty())
        assertTrue(bob.drainMessages().isEmpty())
    }

    @Test
    fun `accept failure reports its cause`() {
        val arena = env.newArena("a1")
        val other = env.newArena("a2")
        val alice = env.player("Alice")
        val bob = env.player("Bob")
        val carol = env.player("Carol")

        fun assertAcceptReports(expected: String, block: () -> Unit) {
            env.runCommand(alice, "challenge", "Bob", "a1")
            block()
            bob.drainMessages()
            env.runCommand(bob, "accept")
            assertContains(bob.drainMessages().single(), expected)
        }

        assertAcceptReports("That arena is busy right now") { env.join(carol, arena) }
        env.runCommand(carol, "leave")

        assertAcceptReports("You are already in another arena") { env.join(bob, other) }
        env.runCommand(bob, "leave")

        assertAcceptReports("That arena is not enabled") { env.administration.disable("a1") }
        env.administration.enable("a1")

        assertAcceptReports("That arena does not exist") { env.administration.remove("a1") }
    }

    @Test
    fun `accept names the challenger whose restore is pending`() {
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")
        env.runCommand(alice, "challenge", "Bob", "arena1")
        // A pending row whose payload cannot decode fails the restore, which reports RestorePending
        env.store.exec(
            "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
            Uuid.random().toString(),
            Uuid.random().toString(),
            alice.uuid.toString(),
            "Alice",
            "not: [valid",
        )
        bob.drainMessages()

        env.runCommand(bob, "accept")

        assertContains(
            bob.drainMessages().single(),
            "Alice cannot join until their previous inventory has been restored",
        )
    }

    @Test
    fun `an unanswered challenge expires and notifies both players`() {
        env.newArena()
        val alice = env.player("Alice")
        val bob = env.player("Bob")
        env.runCommand(alice, "challenge", "Bob", "arena1")
        alice.drainMessages()
        bob.drainMessages()

        env.tick(TestEnv.CHALLENGE_TIMEOUT_TICKS.toInt() + 1)

        assertContains(alice.drainMessages().single(), "Your challenge to Bob expired")
        assertContains(bob.drainMessages().single(), "Alice's challenge to you expired")
    }

    @Test
    fun `sign join discards pending challenges for either participant`() {
        env.newArena("a1")
        env.newArena("a2")
        env.signRepository.setSign(arenaId("a2"), BlockPosition.new("world", 3, 64, 3))
        val sign = env.signBlock(3, 64, 3)
        val alice = env.player("Alice")
        val bob = env.player("Bob")

        env.runCommand(alice, "challenge", "Bob", "a1")
        env.fire(interact(alice, sign))
        bob.drainMessages()
        env.runCommand(bob, "accept")
        assertTrue(bob.drainMessages().any { it.contains("You have no pending challenge") })

        env.runCommand(alice, "leave")
        env.runCommand(alice, "challenge", "Bob", "a1")
        env.fire(interact(bob, sign))
        bob.drainMessages()
        env.runCommand(bob, "accept")
        assertTrue(bob.drainMessages().any { it.contains("You have no pending challenge") })
    }

    @Test
    fun `failed sign join preserves a pending challenge`() {
        env.newArena("a1")
        env.newArena("a2", enabled = false)
        env.signRepository.setSign(arenaId("a2"), BlockPosition.new("world", 3, 64, 3))
        val alice = env.player("Alice")
        val bob = env.player("Bob")

        env.runCommand(alice, "challenge", "Bob", "a1")
        env.fire(interact(alice, env.signBlock(3, 64, 3)))
        bob.drainMessages()

        env.runCommand(bob, "accept")
        assertTrue(bob.drainMessages().any { it.contains("You accepted Alice's challenge!") })
        assertEquals(ArenaState.Kind.COUNTDOWN, env.state("a1"))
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
