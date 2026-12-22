package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.drainMessages
import net.ninebolt.ketto.infrastructure.paper.fixtures.fallIntoVoid
import net.ninebolt.ketto.infrastructure.paper.fixtures.runCommand
import net.ninebolt.ketto.infrastructure.paper.fixtures.twoPlayerIngame
import net.ninebolt.ketto.infrastructure.paper.fixtures.uuid
import org.bukkit.Material
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ForfeitCommandTest {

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
    fun `forfeit when not joined reports not joined`() {
        val p = env.player("Alice")
        env.runCommand(p, "forfeit")
        assertTrue(p.drainMessages().any { it.contains("You are not in an arena!") })
    }

    @Test
    fun `forfeit while waiting reports not in an active match`() {
        val arena = env.newArena()
        val p = env.player("Alice")
        env.join(p, arena)
        p.drainMessages()

        env.runCommand(p, "forfeit")

        assertTrue(p.drainMessages().any { it.contains("You are not currently in an active match") })
        assertEquals(ArenaState.Kind.ONEMORE, env.state("arena1"))
    }

    @Test
    fun `forfeit during countdown is intercepted by the command guard`() {
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        env.join(p1, arena)
        env.join(p2, arena)
        p1.drainMessages()

        env.runCommand(p1, "forfeit")

        assertTrue(p1.drainMessages().any { it.contains("You cannot use commands") })
        assertEquals(ArenaState.Kind.COUNTDOWN, env.state("arena1"))
    }

    @Test
    fun `forfeit during ingame awards win to opponent and restores both players`() {
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        p1.inventory.setItem(0, env.item(Material.BREAD))
        p2.inventory.setItem(0, env.item(Material.APPLE))
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)
        assertEquals(ArenaState.Kind.INGAME, env.state("arena1"))
        p1.drainMessages()
        p2.drainMessages()

        env.runCommand(p1, "forfeit")

        assertEquals(ArenaState.Kind.WAITING, env.state("arena1"))
        assertNull(env.sessions.findArenaIdOf(p1.uuid))
        assertNull(env.sessions.findArenaIdOf(p2.uuid))
        assertEquals(Material.BREAD, p1.inventory.getItem(0)?.type)
        assertEquals(Material.APPLE, p2.inventory.getItem(0)?.type)
        assertEquals(1, env.statsRepository.find(p2.uuid)?.wins)
        assertEquals(1, env.statsRepository.find(p1.uuid)?.losses)
        val p1Messages = p1.drainMessages()
        assertTrue(p1Messages.any { it.contains("You forfeited the match") })
        assertTrue(p1Messages.any { it.contains("Bob won the match") })
        assertTrue(p2.drainMessages().any { it.contains("Bob won the match") })
    }

    @Test
    fun `forfeit during roundcountdown awards win to opponent and restores both players`() {
        val (p1, p2) = env.twoPlayerIngame()
        fallIntoVoid(p2)
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, env.state("arena1"))
        p1.drainMessages()
        p2.drainMessages()

        env.runCommand(p2, "forfeit")

        assertEquals(ArenaState.Kind.WAITING, env.state("arena1"))
        assertNull(env.sessions.findArenaIdOf(p1.uuid))
        assertNull(env.sessions.findArenaIdOf(p2.uuid))
        assertEquals(1, env.statsRepository.find(p1.uuid)?.wins)
        assertEquals(1, env.statsRepository.find(p2.uuid)?.losses)
        assertTrue(p2.drainMessages().any { it.contains("You forfeited the match") })
        assertTrue(p1.drainMessages().any { it.contains("Alice won the match") })
    }
}
