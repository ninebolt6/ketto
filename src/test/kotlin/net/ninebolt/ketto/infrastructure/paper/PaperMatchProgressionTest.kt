package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.MatchTimeout
import net.ninebolt.ketto.domain.MatchTimeoutRule
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.drainMessages
import net.ninebolt.ketto.infrastructure.paper.fixtures.fallIntoVoid
import net.ninebolt.ketto.infrastructure.paper.fixtures.genericDamage
import net.ninebolt.ketto.infrastructure.paper.fixtures.uuid
import net.ninebolt.ketto.infrastructure.paper.fixtures.view
import org.bukkit.Material
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PaperMatchProgressionTest {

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
    fun `initial countdown messages then INGAME with equip teleport scoreboard`() {
        val arena = env.newArena()
        env.setKit(arena, PaperInventorySnapshot(items = listOf(env.item(Material.IRON_SWORD))))
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        env.join(p1, arena)
        env.join(p2, arena)

        (5 downTo 1).forEach { n ->
            env.tick()
            assertTrue(p1.drainMessages().any { it.contains("Teleporting in: ${n}s") })
        }
        assertEquals(ArenaState.Kind.COUNTDOWN, env.view().state.kind)

        env.tick()
        assertEquals(ArenaState.Kind.INGAME, env.view().state.kind)
        assertTrue(p1.drainMessages().any { it.contains("Game start!") })
        assertTrue(p1.hasTeleported())
        assertTrue(p2.hasTeleported())
        assertEquals(1.0, p1.location.x, 0.001)
        assertEquals(2.0, p2.location.x, 0.001)
        assertEquals(Material.IRON_SWORD, p1.inventory.contents[0]?.type)
        assertEquals(Material.IRON_SWORD, p2.inventory.contents[0]?.type)
    }

    @Test
    fun `nonfinal loss awards round then round countdown restarts INGAME`() {
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)
        assertEquals(ArenaState.Kind.INGAME, env.view().state.kind)

        fallIntoVoid(p2)
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, env.view().state.kind)
        assertEquals(1, env.view().winsOf(p1.uuid))
        val roundEnd = p1.drainMessages()
        assertTrue(roundEnd.any { it.contains("Round[") })
        assertTrue(roundEnd.any { it.contains("winner: Alice") })

        env.tick()
        env.tick()
        (5 downTo 1).forEach { n ->
            env.tick()
            assertTrue(p1.drainMessages().any { it.contains("Starting in: ${n}s") })
        }
        env.tick()
        assertEquals(ArenaState.Kind.INGAME, env.view().state.kind)
        // The round-start message is a substring of the game-start message, so distinguish by the prefix boundary
        assertTrue(p1.drainMessages().any { it.contains("] Go!") })
    }

    @Test
    fun `death schedules respawn before re-equip`() {
        val arena = env.newArena()
        env.setKit(arena, PaperInventorySnapshot(items = listOf(env.item(Material.IRON_SWORD))))
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)
        p2.inventory.setItem(0, null)

        p2.simulateDamage(100.0, genericDamage())
        env.runOneShots()
        assertEquals(1, p2.respawnCount)
        assertNull(p2.slotAtRespawn)
        assertEquals(Material.IRON_SWORD, p2.inventory.contents[0]?.type)
    }

    @Test
    fun `match start heals and finish restores pre match health and food`() {
        env.close()
        env = TestEnv(folder, requiredWins = 1)
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        env.join(p1, arena)
        env.join(p2, arena)
        p1.health = 4.0
        p1.foodLevel = 3
        val preMatchFireTicks = p1.fireTicks
        env.tick(6)
        assertEquals(20.0, p1.health)
        assertEquals(20, p1.foodLevel)
        p1.health = 10.0
        p1.foodLevel = 12
        p1.fireTicks = 100

        fallIntoVoid(p2)
        assertEquals(4.0, p1.health)
        assertEquals(3, p1.foodLevel)
        assertEquals(preMatchFireTicks, p1.fireTicks)
        assertSame(env.mainBoard, p1.scoreboard)
        assertSame(env.mainBoard, p2.scoreboard)
    }

    @Test
    fun `match start clears potion effects brought into the arena`() {
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        p1.addPotionEffect(PotionEffect(PotionEffectType.STRENGTH, 20 * 60, 1))
        env.join(p1, arena)
        env.join(p2, arena)

        env.tick(6)

        assertEquals(ArenaState.Kind.INGAME, env.view().state.kind)
        assertTrue(p1.activePotionEffects.isEmpty())
    }

    @Test
    fun `finish clears potion effects gained during the match`() {
        env.close()
        env = TestEnv(folder, requiredWins = 1)
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)
        p1.addPotionEffect(PotionEffect(PotionEffectType.STRENGTH, 20 * 60, 1))
        p2.addPotionEffect(PotionEffect(PotionEffectType.SPEED, 20 * 60, 1))

        fallIntoVoid(p2)

        assertEquals(ArenaState.Kind.WAITING, env.view().state.kind)
        assertTrue(p1.activePotionEffects.isEmpty())
        assertTrue(p2.activePotionEffects.isEmpty())
    }

    @Test
    fun `match timeout restores players and releases the arena`() {
        env.close()
        env = TestEnv(
            folder,
            requiredWins = 3,
            matchTimeout = MatchTimeout.Enabled.of(3, MatchTimeoutRule.DRAW),
        )
        val arena = env.newArena()
        env.setKit(arena, PaperInventorySnapshot(items = listOf(env.item(Material.IRON_SWORD))))
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        p1.inventory.setItem(0, env.item(Material.BREAD))
        p2.inventory.setItem(0, env.item(Material.APPLE))
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)
        assertEquals(ArenaState.Kind.INGAME, env.view().state.kind)
        p1.drainMessages()
        p2.drainMessages()

        env.tick(3)

        assertEquals(ArenaState.Kind.WAITING, env.view().state.kind)
        assertEquals(Material.BREAD, p1.inventory.getItem(0)?.type)
        assertEquals(Material.APPLE, p2.inventory.getItem(0)?.type)
        assertSame(env.mainBoard, p1.scoreboard)
        assertSame(env.mainBoard, p2.scoreboard)
        assertTrue(p1.drainMessages().any { it.contains("ended in a draw") })
        assertTrue(p2.drainMessages().any { it.contains("ended in a draw") })
    }

    @Test
    fun `normal match finish cancels the scheduled timeout`() {
        env.close()
        env = TestEnv(
            folder,
            requiredWins = 1,
            matchTimeout = MatchTimeout.Enabled.of(3, MatchTimeoutRule.MOST_WINS),
        )
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)

        fallIntoVoid(p2)
        assertEquals(ArenaState.Kind.WAITING, env.view().state.kind)
        p1.drainMessages()
        p2.drainMessages()

        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)
        assertEquals(ArenaState.Kind.INGAME, env.view().state.kind)
        assertTrue(p1.drainMessages().none { it.contains("Time is up") || it.contains("ended in a draw") })
    }
}
