package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.RequiredWins
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.drainMessages
import net.ninebolt.ketto.infrastructure.paper.fixtures.fallIntoVoid
import net.ninebolt.ketto.infrastructure.paper.fixtures.runCommand
import net.ninebolt.ketto.infrastructure.paper.fixtures.twoPlayerIngame
import net.ninebolt.ketto.infrastructure.paper.fixtures.uuid
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LeaveCommandTest {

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
    fun `leave when not joined reports not joined`() {
        val p = env.player("Alice")
        env.runCommand(p, "leave")
        assertTrue(p.drainMessages().any { it.contains("You are not in an arena!") })
    }

    @Test
    fun `leave while waiting leaves and resets the arena`() {
        val arena = env.newArena()
        val p = env.player("Alice")
        env.join(p, arena)
        env.runCommand(p, "leave")
        assertTrue(p.drainMessages().any { it.contains("You left the arena") })
        assertEquals(ArenaState.Kind.WAITING, env.state("arena1"))
    }

    @Test
    fun `leave during countdown cancels match without penalty and returns opponent to waiting`() {
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        env.join(p1, arena)
        env.join(p2, arena)
        assertEquals(ArenaState.Kind.COUNTDOWN, env.state("arena1"))
        p1.drainMessages()
        p2.drainMessages()

        env.runCommand(p1, "leave")

        assertEquals(ArenaState.Kind.ONEMORE, env.state("arena1"))
        assertNull(env.sessions.findArenaIdOf(p1.uuid))
        assertEquals(arena, env.sessions.findArenaIdOf(p2.uuid))
        assertTrue(p1.drainMessages().any { it.contains("You left the arena") })
        assertTrue(
            p2.drainMessages().any {
                it.contains("Alice left during the countdown") && it.contains("Waiting for one more player")
            },
        )
        assertNull(env.statsRepository.find(p1.uuid))
        assertNull(env.statsRepository.find(p2.uuid))
        env.tick(6)
        assertEquals(ArenaState.Kind.ONEMORE, env.state("arena1"))
    }

    @Test
    fun `leave during consent-locked countdown notifies opponent and releases both`() {
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        assertNull(
            env.participation.joinConsentedPair(
                Participant.new(p1.uuid, p1.name),
                Participant.new(p2.uuid, p2.name),
                arena,
                RequiredWins.of(env.requiredWins),
            ),
        )
        p1.drainMessages()
        p2.drainMessages()

        env.runCommand(p1, "leave")

        assertEquals(ArenaState.Kind.WAITING, env.state("arena1"))
        assertNull(env.sessions.findArenaIdOf(p1.uuid))
        assertNull(env.sessions.findArenaIdOf(p2.uuid))
        assertTrue(p1.drainMessages().any { it.contains("You left the arena") })
        assertTrue(
            p2.drainMessages().any {
                it.contains("Alice left during the countdown") && it.contains("The match was cancelled")
            },
        )
        assertNull(env.statsRepository.find(p1.uuid))
        assertNull(env.statsRepository.find(p2.uuid))
    }

    @Test
    fun `leave while ingame forfeits with loss notice awards win and restores both players`() {
        val (p1, p2) = env.twoPlayerIngame()
        p1.drainMessages()
        p2.drainMessages()

        env.runCommand(p1, "leave")

        assertEquals(ArenaState.Kind.WAITING, env.state("arena1"))
        assertNull(env.sessions.findArenaIdOf(p1.uuid))
        assertNull(env.sessions.findArenaIdOf(p2.uuid))
        assertTrue(p1.drainMessages().any { it.contains("You left the match (counted as a loss)") })
        assertTrue(p2.drainMessages().any { it.contains("Bob won the match") })
        assertEquals(1, env.statsRepository.find(p2.uuid)?.wins)
        assertEquals(1, env.statsRepository.find(p1.uuid)?.losses)
    }

    @Test
    fun `leave while in roundcountdown cancels countdown forfeits with loss notice and restores both`() {
        val (p1, p2) = env.twoPlayerIngame()
        fallIntoVoid(p2)
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, env.state("arena1"))
        p1.drainMessages()
        p2.drainMessages()

        env.runCommand(p2, "leave")

        assertEquals(ArenaState.Kind.WAITING, env.state("arena1"))
        assertNull(env.sessions.findArenaIdOf(p1.uuid))
        assertNull(env.sessions.findArenaIdOf(p2.uuid))
        assertTrue(p2.drainMessages().any { it.contains("You left the match (counted as a loss)") })
        assertTrue(p1.drainMessages().any { it.contains("Alice won the match") })
        assertEquals(1, env.statsRepository.find(p1.uuid)?.wins)
        assertEquals(1, env.statsRepository.find(p2.uuid)?.losses)
    }
}
