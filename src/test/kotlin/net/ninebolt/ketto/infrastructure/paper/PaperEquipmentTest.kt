package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.ReturnState
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.fixtures.newParticipant
import net.ninebolt.ketto.infrastructure.paper.fixtures.ArenaPlayerMock
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.uuid
import net.ninebolt.ketto.infrastructure.persistence.fixtures.persistedBackup
import org.bukkit.GameMode
import org.bukkit.Material
import org.bukkit.attribute.Attribute
import org.bukkit.attribute.AttributeInstance
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import org.bukkit.util.Vector
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.attribute.AttributeInstanceMock
import org.mockbukkit.mockbukkit.entity.LivingEntityMock
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class PaperEquipmentTest {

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

    private fun storeBackup(p: ArenaPlayerMock): BackupRef {
        p.inventory.setItem(0, env.item(Material.DIAMOND))
        p.inventory.setItem(EquipmentSlot.CHEST, env.item(Material.DIAMOND_CHESTPLATE))
        val snapshot = PaperInventorySnapshot.capture(p.inventory)
        p.inventory.clear()
        p.inventory.armorContents = arrayOfNulls(4)
        val ref = BackupRef.new(MatchId.new(), p.uuid, p.name)
        env.backupStore.saveBackups(listOf(persistedBackup(ref, snapshot)))
        return ref
    }

    private fun restore(ref: BackupRef, onExactRestore: () -> Unit = {}) = env.equipment.restore(ref, onExactRestore)

    @Test
    fun `backup fails when a participant is offline`() {
        assertFailsWith<PersistenceException> {
            env.equipment.backupBeforeMatch(MatchId.new(), listOf(newParticipant("Ghost")))
        }
    }

    @Test
    fun `restore fails when nothing is stored for the backup`() {
        val p = env.player("Alice")
        val ref = BackupRef.new(MatchId.new(), p.uuid, "Alice")
        assertFailsWith<PersistenceException> { restore(ref) }
    }

    @Test
    fun `restore fails when the backed up player is offline`() {
        val p = env.player("Alice")
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()
        env.disconnectWithoutQuitHandler(p)
        assertFailsWith<PersistenceException> { restore(ref) }
    }

    @Test
    fun `restore applies the persisted backup when no snapshot is pending`() {
        val p = env.player("Alice")
        val ref = storeBackup(p)
        restore(ref)
        assertEquals(Material.DIAMOND, p.inventory.getItem(0)?.type)
        assertEquals(Material.DIAMOND_CHESTPLATE, p.inventory.getItem(EquipmentSlot.CHEST).type)
    }

    @Test
    fun `restore returns the backed up game mode and flight permission`() {
        val p = env.player("Alice")
        p.gameMode = GameMode.CREATIVE
        p.allowFlight = true
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        p.gameMode = GameMode.SURVIVAL
        p.allowFlight = false
        restore(ref)

        assertEquals(GameMode.CREATIVE, p.gameMode)
        assertTrue(p.allowFlight)
    }

    @Test
    fun `restore returns flight permission independent of creative mode`() {
        val p = env.player("Alice")
        p.gameMode = GameMode.SURVIVAL
        p.allowFlight = true
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        p.allowFlight = false
        restore(ref)

        assertEquals(GameMode.SURVIVAL, p.gameMode)
        assertTrue(p.allowFlight)
    }

    @Test
    fun `restore clamps backed up health to the max health left after effects clear`() {
        val p = env.player("Alice")
        val maxHealth = p.getAttribute(Attribute.MAX_HEALTH)!!
        maxHealth.baseValue = 30.0
        p.health = 30.0
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        maxHealth.baseValue = 20.0
        p.health = 5.0
        restore(ref)

        assertEquals(20.0, p.health)
    }

    @Test
    fun `restore completes clamped health after max health attributes settle`() {
        val p = env.player("Alice")
        val maxHealth = p.getAttribute(Attribute.MAX_HEALTH)!!
        maxHealth.baseValue = 30.0
        p.health = 30.0
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        maxHealth.baseValue = 20.0
        p.health = 5.0
        var exactRestoreCompleted = false
        restore(ref) { exactRestoreCompleted = true }
        assertEquals(20.0, p.health)
        assertFalse(exactRestoreCompleted)

        maxHealth.baseValue = 30.0
        env.tick()

        assertEquals(30.0, p.health)
        assertTrue(exactRestoreCompleted)
    }

    @Test
    fun `restore completes clamped absorption after max absorption attributes settle`() {
        val p = env.player("Alice")
        val maxAbsorption = registerMaxAbsorption(p)
        maxAbsorption.baseValue = 8.0
        p.absorptionAmount = 6.0
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        maxAbsorption.baseValue = 0.0
        p.absorptionAmount = 0.0
        var exactRestoreCompleted = false
        restore(ref) { exactRestoreCompleted = true }
        assertEquals(0.0, p.absorptionAmount)
        assertFalse(exactRestoreCompleted)

        maxAbsorption.baseValue = 8.0
        env.tick()

        assertEquals(6.0, p.absorptionAmount)
        assertTrue(exactRestoreCompleted)
    }

    @Test
    fun `deferred health correction does not complete after the player disconnects`() {
        val p = env.player("Alice")
        val maxHealth = p.getAttribute(Attribute.MAX_HEALTH)!!
        maxHealth.baseValue = 30.0
        p.health = 30.0
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        maxHealth.baseValue = 20.0
        p.health = 5.0
        var exactRestoreCompleted = false
        restore(ref) { exactRestoreCompleted = true }
        env.disconnectWithoutQuitHandler(p)
        maxHealth.baseValue = 30.0
        env.tick()

        assertFalse(exactRestoreCompleted)
    }

    @Test
    fun `restore deducts match elapsed time from potion effect durations`() {
        val p = env.player("Alice")
        p.addPotionEffect(PotionEffect(PotionEffectType.SPEED, 6000, 1, true, false, true))
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        p.clearActivePotionEffects()
        env.gameTimeTicks += 200
        restore(ref)

        val speed = p.activePotionEffects.single()
        assertEquals(PotionEffectType.SPEED, speed.type)
        assertEquals(6000 - 200, speed.duration)
        assertEquals(1, speed.amplifier)
        assertTrue(speed.isAmbient)
        assertFalse(speed.hasParticles())
        assertTrue(speed.hasIcon())
    }

    @Test
    fun `restore uses the preserved clock when a crash rolls world time back`() {
        val p = env.player("Alice")
        p.addPotionEffect(PotionEffect(PotionEffectType.SPEED, 300, 0))
        p.addPotionEffect(PotionEffect(PotionEffectType.JUMP_BOOST, 100, 0))
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        p.clearActivePotionEffects()
        env.gameTimeTicks = 200
        env.tick()

        env.gameTimeTicks = 0
        env.rebuildWith()
        env.gameTimeTicks = 50
        restore(ref)

        val speed = p.activePotionEffects.single { it.type == PotionEffectType.SPEED }
        assertEquals(50, speed.duration)
        assertTrue(p.activePotionEffects.none { it.type == PotionEffectType.JUMP_BOOST })
    }

    @Test
    fun `restore drops potion effects that expired during the match`() {
        val p = env.player("Alice")
        p.addPotionEffect(PotionEffect(PotionEffectType.SPEED, 100, 0))
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        p.clearActivePotionEffects()
        env.gameTimeTicks += 200
        restore(ref)

        assertTrue(p.activePotionEffects.isEmpty())
    }

    @Test
    fun `restore drops absorption when its effect expired during the match`() {
        val p = env.player("Alice")
        p.addPotionEffect(PotionEffect(PotionEffectType.ABSORPTION, 100, 1))
        p.absorptionAmount = 6.0
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        p.clearActivePotionEffects()
        p.absorptionAmount = 0.0
        env.gameTimeTicks += 200
        restore(ref)

        assertEquals(0.0, p.absorptionAmount)
    }

    @Test
    fun `restore removes effects acquired during the match`() {
        val p = env.player("Alice")
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        p.addPotionEffect(PotionEffect(PotionEffectType.JUMP_BOOST, 600, 0))
        restore(ref)

        assertTrue(p.activePotionEffects.isEmpty())
    }

    @Test
    fun `restore reapplies xp level and progress`() {
        val p = env.player("Alice")
        p.level = 7
        p.exp = 0.4f
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        p.level = 0
        p.exp = 0.9f
        restore(ref)

        assertEquals(7, p.level)
        assertEquals(0.4f, p.exp)
    }

    @Test
    fun `restore reapplies the exact captured player state`() {
        val p = env.player("Alice")
        captureExactState(p)
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        mutateCapturedState(p)
        val returnState = restore(ref)

        assertExactState(p, returnState)
    }

    @Suppress("UNCHECKED_CAST")
    private fun registerMaxAbsorption(p: ArenaPlayerMock): AttributeInstance {
        val attributesField = LivingEntityMock::class.java.getDeclaredField("attributes")
        attributesField.isAccessible = true
        val attributes = attributesField.get(p) as MutableMap<Attribute, AttributeInstance>
        val attribute = AttributeInstanceMock(Attribute.MAX_ABSORPTION, 0.0)
        attributes[Attribute.MAX_ABSORPTION] = attribute
        return attribute
    }

    private fun captureExactState(p: ArenaPlayerMock) {
        p.gameMode = GameMode.SURVIVAL
        p.allowFlight = true
        p.isFlying = true
        p.flySpeed = 0.2f
        p.walkSpeed = 0.15f
        p.health = 13.5
        p.absorptionAmount = 6.0
        p.foodLevel = 13
        p.saturation = 2.5f
        p.exhaustion = 1.25f
        p.totalExperience = 123
        p.level = 7
        p.exp = 0.4f
        p.inventory.heldItemSlot = 4
        p.velocity = Vector(0.3, 0.4, -0.5)
        p.fallDistance = 2.5f
        p.remainingAir = 123
        p.fireTicks = 40
        p.freezeTicks = 60
        p.arrowsInBody = 2
        p.beeStingersInBody = 1
    }

    private fun mutateCapturedState(p: ArenaPlayerMock) {
        p.isFlying = false
        p.allowFlight = false
        p.flySpeed = 0.1f
        p.walkSpeed = 0.2f
        p.health = 20.0
        p.absorptionAmount = 0.0
        p.foodLevel = 20
        p.saturation = 5.0f
        p.exhaustion = 0.0f
        p.totalExperience = 0
        p.level = 0
        p.exp = 0.0f
        p.inventory.heldItemSlot = 0
        p.velocity = Vector(0.0, 0.0, 0.0)
        p.fallDistance = 0.0f
        p.remainingAir = 300
        p.fireTicks = 0
        p.freezeTicks = 0
        p.arrowsInBody = 0
        p.beeStingersInBody = 0
    }

    private fun assertExactState(p: ArenaPlayerMock, returnState: ReturnState) {
        assertTrue(p.allowFlight)
        assertTrue(p.isFlying)
        assertEquals(0.2f, p.flySpeed)
        assertEquals(0.15f, p.walkSpeed)
        assertEquals(13.5, p.health)
        assertEquals(6.0, p.absorptionAmount)
        assertEquals(13, p.foodLevel)
        assertEquals(2.5f, p.saturation)
        assertEquals(1.25f, p.exhaustion)
        assertEquals(123, p.totalExperience)
        assertEquals(7, p.level)
        assertEquals(0.4f, p.exp)
        assertEquals(4, p.inventory.heldItemSlot)
        assertEquals(123, p.remainingAir)
        assertEquals(40, p.fireTicks)
        assertEquals(60, p.freezeTicks)
        assertEquals(2, p.arrowsInBody)
        assertEquals(1, p.beeStingersInBody)
        assertEquals(0.3, returnState.movement.velocityX)
        assertEquals(0.4, returnState.movement.velocityY)
        assertEquals(-0.5, returnState.movement.velocityZ)
        assertEquals(2.5f, returnState.movement.fallDistance)
    }

    @Test
    fun `restore returns the captured pre match position`() {
        val p = env.player("Alice")
        p.teleport(org.bukkit.Location(p.world, 1.5, 64.0, 2.5, 90.0f, 10.0f))
        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        val position = restore(ref).position

        assertEquals("world", position.world)
        assertEquals(1.5, position.x)
        assertEquals(2.5, position.z)
        assertEquals(90.0f, position.yaw)
    }

    @Test
    fun `apply kit fails when the player is offline`() {
        val arena = env.newArena()
        assertFailsWith<PersistenceException> { env.equipment.applyKit(arena, Uuid.random()) }
    }

    @Test
    fun `save kit fails when the player is offline`() {
        val arena = env.newArena()
        assertFailsWith<PersistenceException> { env.equipment.saveKit(arena, Uuid.random()) }
    }

    @Test
    fun `apply kit loads the stored kit when none is cached`() {
        val arena = env.newArena()
        val p = env.player("Alice")
        env.kitStore.saveArenaKit(arena.name, PaperInventorySnapshot(items = listOf(env.item(Material.DIAMOND_SWORD))))
        env.equipment.applyKit(arena, p.uuid)
        assertEquals(Material.DIAMOND_SWORD, p.inventory.getItem(0)?.type)
    }

    @Test
    @Suppress("UsePropertyAccessSyntax")
    fun `backup reclaims the crafting matrix and discards the result`() {
        val p = env.player("Alice")
        val grid = env.openCraftingGrid(p)
        grid.matrix = arrayOf(env.item(Material.APPLE), null, null, null)
        grid.result = env.item(Material.STICK)
        p.setItemOnCursor(env.item(Material.GOLD_INGOT))

        val ref = env.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.uuid, "Alice"))).single()

        val snapshot = env.backupStore.backupFor(ref)!!.snapshot
        assertTrue(snapshot.items.any { it?.type == Material.APPLE })
        assertTrue(snapshot.items.any { it?.type == Material.GOLD_INGOT })
        assertTrue(snapshot.items.none { it?.type == Material.STICK })
        assertTrue(p.itemOnCursor.isEmpty)
        assertTrue(grid.isEmpty())
    }

    @Test
    @Suppress("UsePropertyAccessSyntax")
    fun `restore discards items on the cursor and in the crafting grid`() {
        val p = env.player("Alice")
        val ref = storeBackup(p)
        val grid = env.openCraftingGrid(p)
        grid.matrix = arrayOf(env.item(Material.IRON_SWORD), null, null, null)
        grid.result = env.item(Material.STICK)
        p.setItemOnCursor(env.item(Material.IRON_SWORD))

        restore(ref)

        assertEquals(Material.DIAMOND, p.inventory.getItem(0)?.type)
        assertTrue(p.itemOnCursor.isEmpty)
        assertTrue(grid.isEmpty())
    }

    @Test
    @Suppress("UsePropertyAccessSyntax")
    fun `apply kit discards items on the cursor and in the crafting grid`() {
        val arena = env.newArena()
        val p = env.player("Alice")
        env.kitStore.saveArenaKit(arena.name, PaperInventorySnapshot(items = listOf(env.item(Material.DIAMOND_SWORD))))
        val grid = env.openCraftingGrid(p)
        grid.matrix = arrayOf(env.item(Material.BREAD), null, null, null)
        p.setItemOnCursor(env.item(Material.BREAD))

        env.equipment.applyKit(arena, p.uuid)

        assertEquals(Material.DIAMOND_SWORD, p.inventory.getItem(0)?.type)
        assertTrue(p.itemOnCursor.isEmpty)
        assertTrue(grid.isEmpty())
    }

    @Test
    fun `strip kit fails when the player is offline`() {
        assertFailsWith<PersistenceException> { env.equipment.stripKit(Uuid.random()) }
    }

    @Test
    @Suppress("UsePropertyAccessSyntax")
    fun `strip kit clears contents armor and transient items`() {
        val p = env.player("Alice")
        p.inventory.setItem(0, env.item(Material.IRON_SWORD))
        p.inventory.setItem(EquipmentSlot.CHEST, env.item(Material.IRON_CHESTPLATE))
        val grid = env.openCraftingGrid(p)
        grid.matrix = arrayOf(env.item(Material.BREAD), null, null, null)
        p.setItemOnCursor(env.item(Material.BREAD))

        env.equipment.stripKit(p.uuid)

        assertTrue(p.inventory.isEmpty)
        assertTrue(p.inventory.getItem(EquipmentSlot.CHEST).isEmpty)
        assertTrue(p.itemOnCursor.isEmpty)
        assertTrue(grid.isEmpty())
    }
}
