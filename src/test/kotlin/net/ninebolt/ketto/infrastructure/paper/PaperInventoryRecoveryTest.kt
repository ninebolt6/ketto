package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.domain.fixtures.newParticipant
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.backupByName
import net.ninebolt.ketto.infrastructure.paper.fixtures.genericDamage
import net.ninebolt.ketto.infrastructure.paper.fixtures.opPlayer
import net.ninebolt.ketto.infrastructure.paper.fixtures.runCommand
import net.ninebolt.ketto.infrastructure.paper.fixtures.uuid
import net.ninebolt.ketto.infrastructure.paper.fixtures.view
import net.ninebolt.ketto.infrastructure.persistence.PersistedPosition
import net.ninebolt.ketto.infrastructure.persistence.fixtures.persistedBackup
import org.bukkit.Material
import org.bukkit.attribute.Attribute
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.toKotlinUuid

class PaperInventoryRecoveryTest {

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
    fun `final death restores original inventory after respawn`() {
        env.close()
        env = TestEnv(folder, requiredWins = 1)
        val arena = env.newArena()
        env.setKit(arena, PaperInventorySnapshot(items = listOf(env.item(Material.IRON_SWORD))))
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        p1.inventory.setItem(0, env.item(Material.BREAD))
        p2.inventory.setItem(0, env.item(Material.APPLE))
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)
        assertEquals(Material.IRON_SWORD, p2.inventory.contents[0]?.type)

        p2.simulateDamage(100.0, genericDamage())
        assertEquals(ArenaState.Kind.WAITING, env.view().state.kind)
        env.runOneShots()
        assertEquals(1, p2.respawnCount)
        assertNotEquals(Material.APPLE, p2.slotAtRespawn?.type)
        assertEquals(Material.APPLE, p2.inventory.contents[0]?.type)
        assertEquals(1, env.statsRepository.find(p1.uuid)!!.wins)
        assertEquals(1, env.statsRepository.find(p2.uuid)!!.losses)
    }

    @Test
    fun `manual respawn before the forced tick restores the final loser immediately`() {
        env.close()
        env = TestEnv(folder, requiredWins = 1)
        val arena = env.newArena()
        env.setKit(arena, PaperInventorySnapshot(items = listOf(env.item(Material.IRON_SWORD))))
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        p2.inventory.setItem(0, env.item(Material.APPLE))
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)

        p2.simulateDamage(100.0, genericDamage())
        p2.respawn()

        assertEquals(Material.APPLE, p2.inventory.contents[0]?.type)
        assertNull(env.backupByName("Bob"))

        env.runOneShots()
        assertEquals(Material.APPLE, p2.inventory.contents[0]?.type)
    }

    @Test
    fun `empty kit strips lobby items without granting new ones`() {
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        p1.inventory.setItem(0, env.item(Material.BREAD))
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)
        assertEquals(ArenaState.Kind.INGAME, env.view().state.kind)
        assertNull(p1.inventory.contents[0])
    }

    @Test
    fun `pending restore applied on join and discarded`() {
        val lobby = WorldPosition.new("world", 9.0, 64.0, 9.0)
        env.lobbyRepository.setLobby(lobby)
        val participant = newParticipant("Alice")
        val p = env.player("Alice", participant.id)
        p.disconnect()
        p.inventory.setItem(0, env.item(Material.STONE))

        val ref = BackupRef.new(MatchId.new(), participant.id, participant.name)
        val backedUp = PersistedPosition("world", 3.0, 65.0, 3.0, 0f, 0f)
        val backup = persistedBackup(ref, PaperInventorySnapshot()).copy(returnPosition = backedUp)
        env.backupStore.saveBackups(listOf(backup))
        env.lifecycle.load()

        p.reconnect()
        assertNull(p.inventory.contents[0])
        assertNull(env.backupByName("Alice"))
        assertEquals(WorldPosition.new("world", 3.0, 65.0, 3.0), p.toWorldPosition())
    }

    @Test
    fun `pending restore with an unloaded lobby world still restores inventory`() {
        env.lobbyRepository.setLobby(WorldPosition.new("unloaded", 9.0, 64.0, 9.0))
        val p = env.player("Alice")
        val location = p.toWorldPosition()
        p.disconnect()
        p.inventory.setItem(0, env.item(Material.STONE))
        val ref = BackupRef.new(MatchId.new(), p.uuid, p.name)
        env.backupStore.saveBackups(listOf(persistedBackup(ref, PaperInventorySnapshot())))

        p.reconnect()

        assertNull(p.inventory.contents[0])
        assertNull(env.backupByName("Alice"))
        assertEquals(location, p.toWorldPosition())
    }

    @Test
    fun `final death quit before respawn restores once on rejoin`() {
        env.close()
        env = TestEnv(folder, requiredWins = 1)
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        p2.inventory.setItem(0, env.item(Material.APPLE))
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)

        p2.simulateDamage(100.0, genericDamage())
        assertEquals(ArenaState.Kind.WAITING, env.view().state.kind)

        p2.disconnect()
        assertNotEquals(Material.APPLE, p2.inventory.contents[0]?.type)

        p2.reconnect()
        p2.inventory.setItem(0, env.item(Material.GOLDEN_APPLE))
        env.runOneShots()
        assertEquals(Material.APPLE, p2.inventory.contents[0]?.type)
        assertNull(env.backupByName("Bob"))
    }

    @Test
    fun `final death shutdown leaves the backup pending until rejoin respawn`() {
        env.close()
        env = TestEnv(folder, requiredWins = 1)
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        p2.inventory.setItem(0, env.item(Material.APPLE))
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)

        p2.simulateDamage(100.0, genericDamage())
        env.lifecycle.shutdown()

        assertNotEquals(Material.APPLE, p2.inventory.contents[0]?.type)
        assertEquals(p2.uniqueId.toString(), env.backupByName("Bob")!!.playerUuid)

        env.disconnectWithoutQuitHandler(p2)
        p2.reconnect()
        env.runOneShots()
        assertEquals(Material.APPLE, p2.inventory.contents[0]?.type)
        assertNull(env.backupByName("Bob"))
    }

    @Test
    fun `snapshot captured at match start reflects countdown window changes`() {
        val arena = env.newArena()
        env.setKit(arena, PaperInventorySnapshot(items = listOf(env.item(Material.IRON_SWORD))))
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        p1.inventory.setItem(0, env.item(Material.BREAD))
        env.join(p1, arena)
        env.join(p2, arena)
        p1.inventory.setItem(0, env.item(Material.APPLE))
        env.tick(5)
        assertNull(env.backupByName("Alice"))
        env.tick()
        assertEquals(ArenaState.Kind.INGAME, env.view().state.kind)
        assertEquals(Material.IRON_SWORD, p1.inventory.contents[0]?.type)
        assertEquals(p1.uniqueId.toString(), env.backupByName("Alice")!!.playerUuid)
        assertEquals(p2.uniqueId.toString(), env.backupByName("Bob")!!.playerUuid)
        env.runCommand(env.opPlayer("Op"), "arena", "arena1", "disable")
        assertEquals(Material.APPLE, p1.inventory.contents[0]?.type)
    }

    @Test
    fun `quit before vitals settle does not duplicate the restored inventory`() {
        env.close()
        env = TestEnv(folder, requiredWins = 1)
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        p1.inventory.setItem(0, env.item(Material.BREAD))
        val maxHealth = p1.getAttribute(Attribute.MAX_HEALTH)!!
        maxHealth.baseValue = 30.0
        p1.health = 30.0
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)
        maxHealth.baseValue = 20.0

        p2.simulateDamage(100.0, genericDamage())
        env.runOneShots()
        assertEquals(Material.BREAD, p1.inventory.contents[0]?.type)
        assertNull(env.backupByName("Alice"))

        p1.inventory.setItem(0, null)
        p1.disconnect()
        env.tick()
        p1.reconnect()

        assertNull(p1.inventory.contents[0])
        assertNull(env.backupByName("Alice"))
    }

    @Test
    fun `vitals clamped by unsettled attributes at restore complete on rejoin`() {
        val p1 = env.player("Alice")
        val maxHealth = p1.getAttribute(Attribute.MAX_HEALTH)!!
        maxHealth.baseValue = 30.0
        p1.health = 30.0
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p1.uuid, "Alice"))).single()

        maxHealth.baseValue = 20.0
        p1.health = 5.0
        env.equipment.restore(ref)
        env.equipment.discard(ref)
        assertEquals(20.0, p1.health)

        p1.disconnect()
        env.tick()
        assertEquals(20.0, p1.health)
        assertNotNull(env.backupStore.vitalsCorrectionFor(p1.uniqueId.toKotlinUuid()))

        p1.reconnect()
        assertEquals(20.0, p1.health)

        maxHealth.baseValue = 30.0
        env.tick()
        assertEquals(30.0, p1.health)
        assertNull(env.backupStore.vitalsCorrectionFor(p1.uniqueId.toKotlinUuid()))
    }

    @Test
    fun `forfeit by quit clears potion effects of the loser`() {
        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)
        p2.addPotionEffect(PotionEffect(PotionEffectType.STRENGTH, 20 * 60, 1))

        p2.disconnect()

        assertEquals(ArenaState.Kind.WAITING, env.view().state.kind)
        assertTrue(p2.activePotionEffects.isEmpty())
    }
}
