package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.fixtures.arenaId
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.itemEntity
import net.ninebolt.ketto.infrastructure.paper.fixtures.placeBlock
import net.ninebolt.ketto.infrastructure.paper.fixtures.plainBlock
import net.ninebolt.ketto.infrastructure.paper.fixtures.simulation
import net.ninebolt.ketto.infrastructure.paper.fixtures.spawn
import net.ninebolt.ketto.infrastructure.paper.fixtures.twoPlayerIngame
import org.bukkit.Material
import org.bukkit.block.BlockFace
import org.bukkit.entity.EntityType
import org.bukkit.entity.Item
import org.bukkit.entity.ItemFrame
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.EntityPlaceEvent
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.event.hanging.HangingPlaceEvent
import org.bukkit.event.player.PlayerAttemptPickupItemEvent
import org.bukkit.event.player.PlayerBucketEmptyEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArenaGuardListenerOwnershipTest {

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

    private fun tagged(type: Material, arena: Arena.Id): ItemStack = KitOwnership.tag(env.item(type), arena)!!

    private fun taggedItemEntity(type: Material, arena: Arena.Id): Item {
        val entity = env.itemEntity()
        entity.itemStack = tagged(type, arena)
        return entity
    }

    @Test
    fun `tagged item drops are cancelled even outside a match`() {
        val arena = env.newArena()
        val outsider = env.player("Outsider")
        val event = PlayerDropItemEvent(outsider, taggedItemEntity(Material.DIAMOND_SWORD, arena))

        env.fire(event)

        assertTrue(event.isCancelled)
    }

    @Test
    fun `tagged item entities are removed when they spawn`() {
        val arena = env.newArena()
        val entity = taggedItemEntity(Material.DIAMOND_SWORD, arena)

        env.fire(ItemSpawnEvent(entity))

        assertTrue(entity.isDead)
    }

    @Test
    fun `tagged world placements are cancelled outside a match`() {
        val arena = env.newArena()
        val outsider = env.player("Outsider")
        val block = env.plainBlock()

        outsider.inventory.setItemInMainHand(tagged(Material.STONE, arena))
        val place = outsider.simulation().placeBlock(Material.STONE, block.location)
        assertTrue(place.isCancelled)

        outsider.inventory.setItemInMainHand(tagged(Material.OAK_BOAT, arena))
        val entityPlace = EntityPlaceEvent(
            env.spawn(EntityType.OAK_BOAT),
            outsider,
            block,
            BlockFace.UP,
            EquipmentSlot.HAND,
        )
        env.fire(entityPlace)
        assertTrue(entityPlace.isCancelled)

        val hanging = HangingPlaceEvent(
            env.spawn(EntityType.ITEM_FRAME) as ItemFrame,
            outsider,
            block,
            BlockFace.EAST,
            EquipmentSlot.HAND,
            tagged(Material.ITEM_FRAME, arena),
        )
        env.fire(hanging)
        assertTrue(hanging.isCancelled)

        outsider.inventory.setItemInMainHand(tagged(Material.WATER_BUCKET, arena))
        val bucket = PlayerBucketEmptyEvent(
            outsider,
            block,
            block,
            BlockFace.UP,
            Material.WATER_BUCKET,
            env.item(Material.BUCKET),
            EquipmentSlot.HAND,
        )
        env.fire(bucket)
        assertTrue(bucket.isCancelled)
    }

    @Test
    fun `tagged flint and steel placement events stay allowed while restricted`() {
        val arena = arenaId("arena1")
        val (player, _) = env.twoPlayerIngame()
        player.inventory.setItemInMainHand(tagged(Material.FLINT_AND_STEEL, arena))

        val place = player.simulation().placeBlock(Material.STONE, env.plainBlock().location)

        assertFalse(place.isCancelled)
    }

    @Test
    fun `tagged item pickups are cancelled outside a match`() {
        val arena = env.newArena()
        val outsider = env.player("Outsider")

        val pickup = EntityPickupItemEvent(outsider, taggedItemEntity(Material.DIAMOND_SWORD, arena), 0)
        env.fire(pickup)
        assertTrue(pickup.isCancelled)

        val attempt = PlayerAttemptPickupItemEvent(outsider, taggedItemEntity(Material.DIAMOND_SWORD, arena), 0)
        env.fire(attempt)
        assertTrue(attempt.isCancelled)
    }
}
