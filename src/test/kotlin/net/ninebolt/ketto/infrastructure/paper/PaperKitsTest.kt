package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.spawn
import net.ninebolt.ketto.infrastructure.paper.fixtures.uuid
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.AbstractArrow
import org.bukkit.entity.EntityType
import org.bukkit.entity.Item
import org.bukkit.inventory.EquipmentSlot
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class PaperKitsTest {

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
    fun `apply kit fails when the player is offline`() {
        val arena = env.newArena()
        assertFailsWith<PersistenceException> { env.kits.applyKit(arena, Uuid.random()) }
    }

    @Test
    fun `save kit fails when the player is offline`() {
        val arena = env.newArena()
        assertFailsWith<PersistenceException> { env.kits.saveKit(arena, Uuid.random()) }
    }

    @Test
    fun `apply kit loads the stored kit when none is cached`() {
        val arena = env.newArena()
        val p = env.player("Alice")
        env.kitStore.saveArenaKit(arena.name, PaperInventorySnapshot(items = listOf(env.item(Material.DIAMOND_SWORD))))
        env.kits.applyKit(arena, p.uuid)
        assertEquals(Material.DIAMOND_SWORD, p.inventory.getItem(0)?.type)
    }

    @Test
    fun `apply kit tags items and armor without changing the stored template`() {
        val arena = env.newArena()
        val p = env.player("Alice")
        val template = PaperInventorySnapshot(
            armor = listOf(null, null, env.item(Material.DIAMOND_CHESTPLATE), null),
            items = listOf(env.item(Material.DIAMOND_SWORD)),
        )
        env.kitStore.saveArenaKit(arena.name, template)

        env.kits.applyKit(arena, p.uuid)

        assertEquals(arena.name, KitOwnership.arenaOf(p.inventory.getItem(0)))
        val armor = p.inventory.armorContents.filterNotNull().single()
        assertEquals(arena.name, KitOwnership.arenaOf(armor))
        val stored = env.kitStore.loadArenaKit(arena.name)
        assertNull(KitOwnership.arenaOf(stored.items[0]))
        assertNull(KitOwnership.arenaOf(stored.armor[2]))
    }

    @Test
    fun `discard arena kit residue removes only tagged world items and projectiles`() {
        val arena = env.newArena()
        val otherArena = env.newArena("arena2")
        val world = env.world()
        val location = Location(world, 0.0, 64.0, 0.0)
        fun placedItem(arena: Arena.Id?): Item {
            val entity = world.dropItem(location, env.item(Material.DIAMOND_SWORD))
            if (arena != null) {
                entity.itemStack = KitOwnership.tag(env.item(Material.DIAMOND_SWORD), arena)!!
            }
            return entity
        }

        val residue = placedItem(arena)
        val otherResidue = placedItem(otherArena)
        val untagged = placedItem(null)
        val projectile = env.spawn(EntityType.ARROW) as AbstractArrow
        KitOwnership.inherit(projectile, KitOwnership.tag(env.item(Material.ARROW), arena))
        val otherProjectile = env.spawn(EntityType.ARROW) as AbstractArrow
        KitOwnership.inherit(otherProjectile, KitOwnership.tag(env.item(Material.ARROW), otherArena))

        env.kits.discardArenaKitResidue(arena)

        assertTrue(residue.isDead)
        assertTrue(projectile.isDead)
        assertFalse(otherResidue.isDead)
        assertFalse(otherProjectile.isDead)
        assertFalse(untagged.isDead)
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

        env.kits.applyKit(arena, p.uuid)

        assertEquals(Material.DIAMOND_SWORD, p.inventory.getItem(0)?.type)
        assertTrue(p.itemOnCursor.isEmpty)
        assertTrue(grid.isEmpty())
    }

    @Test
    fun `strip kit fails when the player is offline`() {
        assertFailsWith<PersistenceException> { env.kits.stripKit(Uuid.random()) }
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

        env.kits.stripKit(p.uuid)

        assertTrue(p.inventory.isEmpty)
        assertTrue(p.inventory.getItem(EquipmentSlot.CHEST).isEmpty)
        assertTrue(p.itemOnCursor.isEmpty)
        assertTrue(grid.isEmpty())
    }
}
