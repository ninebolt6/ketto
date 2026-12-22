package net.ninebolt.ketto.infrastructure.paper

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.fixtures.arenaId
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.itemEntity
import net.ninebolt.ketto.infrastructure.paper.fixtures.mob
import net.ninebolt.ketto.infrastructure.paper.fixtures.placeBlock
import net.ninebolt.ketto.infrastructure.paper.fixtures.plainBlock
import net.ninebolt.ketto.infrastructure.paper.fixtures.simulation
import net.ninebolt.ketto.infrastructure.paper.fixtures.spawn
import net.ninebolt.ketto.infrastructure.paper.fixtures.twoPlayerIngame
import org.bukkit.Material
import org.bukkit.block.BlockFace
import org.bukkit.entity.AbstractArrow
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.EntityType
import org.bukkit.entity.Item
import org.bukkit.entity.ItemFrame
import org.bukkit.entity.Projectile
import org.bukkit.entity.Zombie
import org.bukkit.event.block.BlockDispenseArmorEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.EntityPlaceEvent
import org.bukkit.event.entity.EntityShootBowEvent
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.event.entity.PlayerLeashEntityEvent
import org.bukkit.event.entity.ProjectileLaunchEvent
import org.bukkit.event.hanging.HangingPlaceEvent
import org.bukkit.event.player.PlayerArmorStandManipulateEvent
import org.bukkit.event.player.PlayerAttemptPickupItemEvent
import org.bukkit.event.player.PlayerBucketEmptyEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.player.PlayerPickupArrowEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArenaGuardOwnershipTest {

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
    fun `tagged entity interactions are cancelled outside a match`() {
        val arena = env.newArena()
        val outsider = env.player("Outsider")
        val pig = env.spawn(EntityType.PIG)

        outsider.inventory.setItemInMainHand(tagged(Material.DIAMOND_SWORD, arena))
        val held = PlayerInteractEntityEvent(outsider, pig, EquipmentSlot.HAND)
        env.fire(held)
        assertTrue(held.isCancelled)

        outsider.inventory.clear()
        val zombie = env.spawn(EntityType.ZOMBIE) as Zombie
        zombie.equipment.setItemInMainHand(tagged(Material.DIAMOND_SWORD, arena))
        val carried = PlayerInteractEntityEvent(outsider, zombie, EquipmentSlot.HAND)
        env.fire(carried)
        assertTrue(carried.isCancelled)
    }

    @Test
    fun `tagged armor stand exchanges are cancelled outside a match`() {
        val arena = env.newArena()
        val outsider = env.player("Outsider")
        val stand = env.spawn(EntityType.ARMOR_STAND) as ArmorStand
        val event = PlayerArmorStandManipulateEvent(
            outsider,
            stand,
            tagged(Material.DIAMOND_CHESTPLATE, arena),
            ItemStack.empty(),
            EquipmentSlot.CHEST,
            EquipmentSlot.HAND,
        )

        env.fire(event)

        assertTrue(event.isCancelled)
    }

    @Test
    fun `untagged projectiles pass outside a match`() {
        val arrow = env.spawn(EntityType.ARROW) as AbstractArrow
        arrow.shooter = env.player("Outsider")

        env.fire(ProjectileLaunchEvent(arrow))

        assertNull(KitOwnership.arenaOf(arrow))
        assertFalse(arrow.isDead)
    }

    @Test
    fun `tagged bow shots by a non player are removed`() {
        val arena = env.newArena()
        val arrow = env.spawn(EntityType.ARROW) as AbstractArrow
        val event = EntityShootBowEvent(
            env.mob(),
            tagged(Material.BOW, arena),
            env.item(Material.ARROW),
            arrow,
            EquipmentSlot.HAND,
            1.0f,
            false,
        )

        env.fire(event)

        assertTrue(arrow.isDead)
    }

    @Test
    fun `tagged armor cannot be dispensed onto a player outside a match`() {
        val arena = env.newArena()
        val outsider = env.player("Outsider")
        val event = BlockDispenseArmorEvent(env.plainBlock(), tagged(Material.IRON_HELMET, arena), outsider)

        env.fire(event)

        assertTrue(event.isCancelled)
    }

    @Test
    fun `taking tagged armor from a stand is cancelled outside a match`() {
        val arena = env.newArena()
        val outsider = env.player("Outsider")
        val event = PlayerArmorStandManipulateEvent(
            outsider,
            env.spawn(EntityType.ARMOR_STAND) as ArmorStand,
            ItemStack.empty(),
            tagged(Material.DIAMOND_CHESTPLATE, arena),
            EquipmentSlot.CHEST,
            EquipmentSlot.HAND,
        )

        env.fire(event)

        assertTrue(event.isCancelled)
    }

    @Test
    fun `leashing outside a match is cancelled only for an entity carrying tagged items`() {
        val arena = env.newArena()
        val outsider = env.player("Outsider")
        val holder = env.spawn(EntityType.CHICKEN)
        val zombie = env.spawn(EntityType.ZOMBIE) as Zombie

        val untagged = PlayerLeashEntityEvent(zombie, holder, outsider, EquipmentSlot.HAND)
        env.fire(untagged)
        assertFalse(untagged.isCancelled)

        zombie.equipment.setItemInMainHand(tagged(Material.DIAMOND_SWORD, arena))
        val carrying = PlayerLeashEntityEvent(zombie, holder, outsider, EquipmentSlot.HAND)
        env.fire(carrying)
        assertTrue(carrying.isCancelled)
    }

    @Test
    fun `leashing is cancelled while restricted or with tagged items`() {
        val arena = env.newArena()
        val (participant, _) = env.twoPlayerIngame()
        val holder = env.spawn(EntityType.CHICKEN)

        val restricted = PlayerLeashEntityEvent(
            env.spawn(EntityType.PIG),
            holder,
            participant,
            EquipmentSlot.HAND,
        )
        env.fire(restricted)
        assertTrue(restricted.isCancelled)

        val outsider = env.player("Outsider")
        outsider.inventory.setItemInMainHand(tagged(Material.LEAD, arena))
        val tagged = PlayerLeashEntityEvent(
            env.spawn(EntityType.PIG),
            holder,
            outsider,
            EquipmentSlot.HAND,
        )
        env.fire(tagged)
        assertTrue(tagged.isCancelled)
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

    @Test
    fun `player launch projectile inherits ownership`() {
        val arena = arenaId("arena1")
        val (player, _) = env.twoPlayerIngame()
        val projectile = env.spawn(EntityType.SNOWBALL) as Projectile
        val event = PlayerLaunchProjectileEvent(player, tagged(Material.SNOWBALL, arena), projectile)

        env.fire(event)

        assertEquals(arena.name, KitOwnership.arenaOf(projectile))
        assertFalse(projectile.isPersistent)
        assertFalse(projectile.isDead)
    }

    @Test
    fun `bow shots inherit ownership and forbid arrow pickup`() {
        val arena = arenaId("arena1")
        val (player, _) = env.twoPlayerIngame()
        val projectile = env.spawn(EntityType.ARROW) as AbstractArrow
        val event = EntityShootBowEvent(
            player,
            tagged(Material.BOW, arena),
            env.item(Material.ARROW),
            projectile,
            EquipmentSlot.HAND,
            1.0f,
            false,
        )

        env.fire(event)

        assertEquals(arena.name, KitOwnership.arenaOf(projectile))
        assertEquals(AbstractArrow.PickupStatus.DISALLOWED, projectile.pickupStatus)
        assertFalse(projectile.isDead)
    }

    @Test
    fun `marked tridents stay cancellable through pickup events`() {
        val trident = env.spawn(EntityType.TRIDENT) as AbstractArrow

        KitOwnership.mark(trident, "arena1")

        assertEquals(AbstractArrow.PickupStatus.ALLOWED, trident.pickupStatus)
    }

    @Test
    fun `participant projectiles are marked and forbid arrow pickup`() {
        val (participant, _) = env.twoPlayerIngame()
        val arrow = env.spawn(EntityType.ARROW) as AbstractArrow
        arrow.shooter = participant

        env.fire(ProjectileLaunchEvent(arrow))

        assertEquals("arena1", KitOwnership.arenaOf(arrow))
        assertEquals(AbstractArrow.PickupStatus.DISALLOWED, arrow.pickupStatus)
        assertFalse(arrow.isDead)
    }

    @Test
    fun `tagged player launches are removed outside a match`() {
        val arena = env.newArena()
        val outsider = env.player("Outsider")
        val projectile = env.spawn(EntityType.SNOWBALL) as Projectile
        val event = PlayerLaunchProjectileEvent(outsider, tagged(Material.SNOWBALL, arena), projectile)

        env.fire(event)

        assertTrue(projectile.isDead)
    }

    @Test
    fun `tagged projectiles are removed unless their shooter is in the owning arena`() {
        val arena = arenaId("arena1")
        val (participant, _) = env.twoPlayerIngame()
        val outsider = env.player("Outsider")

        val outsiderArrow = env.spawn(EntityType.ARROW) as AbstractArrow
        KitOwnership.inherit(outsiderArrow, tagged(Material.ARROW, arena))
        outsiderArrow.shooter = outsider
        env.fire(ProjectileLaunchEvent(outsiderArrow))
        assertTrue(outsiderArrow.isDead)

        val participantArrow = env.spawn(EntityType.ARROW) as AbstractArrow
        KitOwnership.inherit(participantArrow, tagged(Material.ARROW, arena))
        participantArrow.shooter = participant
        env.fire(ProjectileLaunchEvent(participantArrow))
        assertFalse(participantArrow.isDead)
    }

    @Test
    fun `tagged trident pickups are cancelled and removed`() {
        val arena = env.newArena()
        val outsider = env.player("Outsider")
        val trident = env.spawn(EntityType.TRIDENT) as AbstractArrow
        KitOwnership.inherit(trident, tagged(Material.TRIDENT, arena))
        val event = PlayerPickupArrowEvent(outsider, taggedItemEntity(Material.TRIDENT, arena), trident)

        env.fire(event)

        assertTrue(event.isCancelled)
        assertTrue(trident.isDead)
    }
}
