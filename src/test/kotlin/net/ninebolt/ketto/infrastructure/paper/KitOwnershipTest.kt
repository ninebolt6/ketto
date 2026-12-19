package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import org.bukkit.Material
import org.bukkit.block.Container
import org.bukkit.inventory.meta.BlockStateMeta
import org.bukkit.inventory.meta.BundleMeta
import org.bukkit.inventory.meta.CrossbowMeta
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KitOwnershipTest {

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
    fun `tag recursively marks bundle contents`() {
        val arena = env.newArena()
        val bundle = env.item(Material.BUNDLE)
        val meta = bundle.itemMeta as BundleMeta
        meta.setItems(listOf(env.item(Material.DIAMOND)))
        bundle.itemMeta = meta

        val tagged = KitOwnership.tag(bundle, arena)!!

        val taggedMeta = tagged.itemMeta as BundleMeta
        assertEquals(arena.name, KitOwnership.arenaOf(taggedMeta.items.single()))
        val originalMeta = bundle.itemMeta as BundleMeta
        assertNull(KitOwnership.arenaOf(originalMeta.items.single()))
    }

    @Test
    fun `tag recursively marks crossbow projectiles`() {
        val arena = env.newArena()
        val crossbow = env.item(Material.CROSSBOW)
        val meta = crossbow.itemMeta as CrossbowMeta
        meta.addChargedProjectile(env.item(Material.ARROW))
        crossbow.itemMeta = meta

        val tagged = KitOwnership.tag(crossbow, arena)!!

        val taggedMeta = tagged.itemMeta as CrossbowMeta
        assertEquals(arena.name, KitOwnership.arenaOf(taggedMeta.chargedProjectiles.single()))
        val originalMeta = crossbow.itemMeta as CrossbowMeta
        assertNull(KitOwnership.arenaOf(originalMeta.chargedProjectiles.single()))
    }

    @Test
    fun `tag recursively marks container block contents`() {
        val arena = env.newArena()
        val box = env.item(Material.SHULKER_BOX)
        val meta = box.itemMeta as BlockStateMeta
        val container = meta.blockState as Container
        container.inventory.setItem(0, env.item(Material.DIAMOND))
        meta.blockState = container
        box.itemMeta = meta

        val tagged = KitOwnership.tag(box, arena)!!

        val taggedContainer = (tagged.itemMeta as BlockStateMeta).blockState as Container
        assertEquals(arena.name, KitOwnership.arenaOf(taggedContainer.inventory.getItem(0)))
        val originalContainer = (box.itemMeta as BlockStateMeta).blockState as Container
        assertNull(KitOwnership.arenaOf(originalContainer.inventory.getItem(0)))
    }
}
