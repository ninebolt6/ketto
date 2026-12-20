package net.ninebolt.ketto.infrastructure.paper

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent
import net.ninebolt.ketto.application.MatchParticipationService
import net.ninebolt.ketto.domain.ParticipantRestrictions
import org.bukkit.Material
import org.bukkit.Tag
import org.bukkit.entity.Entity
import org.bukkit.entity.ItemFrame
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockDispenseArmorEvent
import org.bukkit.event.block.BlockFertilizeEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.block.SignChangeEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.EntityPlaceEvent
import org.bukkit.event.entity.EntityShootBowEvent
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.event.entity.PlayerLeashEntityEvent
import org.bukkit.event.entity.ProjectileLaunchEvent
import org.bukkit.event.hanging.HangingPlaceEvent
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryInteractEvent
import org.bukkit.event.inventory.InventoryMoveItemEvent
import org.bukkit.event.inventory.InventoryPickupItemEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.event.player.PlayerArmorStandManipulateEvent
import org.bukkit.event.player.PlayerAttemptPickupItemEvent
import org.bukkit.event.player.PlayerBucketEmptyEvent
import org.bukkit.event.player.PlayerBucketEntityEvent
import org.bukkit.event.player.PlayerBucketFillEvent
import org.bukkit.event.player.PlayerBucketFishEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerHarvestBlockEvent
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerPickupArrowEvent
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import kotlin.uuid.toKotlinUuid

class ArenaGuardListener(
    private val participation: MatchParticipationService,
) : Listener {

    @EventHandler
    fun onPlayerLaunchProjectile(event: PlayerLaunchProjectileEvent) {
        KitOwnership.inherit(event.projectile, event.itemStack)
        validateProjectileOwnership(event.projectile, event.player)
    }

    @EventHandler
    fun onShootBow(event: EntityShootBowEvent) {
        val projectile = event.projectile as? Projectile ?: return
        KitOwnership.inherit(projectile, event.consumable, event.bow)
        validateProjectileOwnership(projectile, event.entity as? Player)
    }

    @EventHandler
    fun onProjectileLaunch(event: ProjectileLaunchEvent) {
        val projectile = event.entity
        val shooter = projectile.shooter as? Player
        if (KitOwnership.arenaOf(projectile) == null) {
            val arena = shooter?.let(::activeKitArena) ?: return
            KitOwnership.mark(projectile, arena)
        }
        validateProjectileOwnership(projectile, shooter)
    }

    private fun validateProjectileOwnership(projectile: Projectile, shooter: Player?) {
        val ownerArena = KitOwnership.arenaOf(projectile) ?: return
        if (ownerArena != shooter?.let(::activeKitArena)) {
            projectile.remove()
        }
    }

    private fun activeKitArena(player: Player): String? {
        val match = participation.findMatchOf(player.uniqueId.toKotlinUuid()) ?: return null
        val restrictions = ParticipantRestrictions.forState(match.state.kind)
        return if (restrictions.itemDropCancelled) match.arenaId.name else null
    }

    @EventHandler
    fun onItemSpawn(event: ItemSpawnEvent) {
        if (KitOwnership.arenaOf(event.entity.itemStack) != null) {
            event.entity.remove()
        }
    }

    @EventHandler
    fun onBreak(event: BlockBreakEvent) {
        if (participation.findRestrictions(event.player)?.blockBreakCancelled == true) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onPlace(event: BlockPlaceEvent) {
        // Flint and steel normally fires no BlockPlaceEvent, but some implementations do
        if (event.itemInHand.type == Material.FLINT_AND_STEEL) return
        if (KitOwnership.arenaOf(event.itemInHand) != null) {
            event.isCancelled = true
            return
        }
        val restrictions = participation.findRestrictions(event.player) ?: return
        if (!restrictions.blockPlaceCancelled) return
        event.isCancelled = true
    }

    @EventHandler
    fun onDrop(event: PlayerDropItemEvent) {
        if (KitOwnership.arenaOf(event.itemDrop.itemStack) != null ||
            participation.findRestrictions(event.player)?.itemDropCancelled == true
        ) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onInventoryClick(event: InventoryClickEvent) {
        if (foreignInventoryRestricted(event) || taggedForeignTransfer(event)) event.isCancelled = true
    }

    @EventHandler
    fun onInventoryDrag(event: InventoryDragEvent) {
        if (foreignInventoryRestricted(event) || taggedForeignTransfer(event)) event.isCancelled = true
    }

    private fun foreignInventoryRestricted(event: InventoryInteractEvent): Boolean {
        val top = event.view.topInventory.type
        if (top == InventoryType.CRAFTING || top == InventoryType.PLAYER) return false
        val player = event.whoClicked as? Player ?: return false
        return participation.findRestrictions(player)?.inventoryTransferCancelled == true
    }

    private fun foreignInventoryOpen(event: InventoryInteractEvent): Boolean {
        val top = event.view.topInventory.type
        return top != InventoryType.CRAFTING && top != InventoryType.PLAYER
    }

    private fun taggedForeignTransfer(event: InventoryClickEvent): Boolean {
        val player = event.whoClicked as? Player
        if (player == null || !foreignInventoryOpen(event)) return false
        val foreignSlot = event.rawSlot >= 0 && event.rawSlot < event.view.topInventory.size
        return taggedCurrentTransfer(event, foreignSlot) ||
            taggedCursorTransfer(event, foreignSlot) ||
            taggedIndirectTransfer(event, player, foreignSlot)
    }

    private fun taggedCurrentTransfer(event: InventoryClickEvent, foreignSlot: Boolean): Boolean {
        val tagged = KitOwnership.arenaOf(event.currentItem) != null
        return tagged && (foreignSlot || event.isShiftClick)
    }

    private fun taggedCursorTransfer(event: InventoryClickEvent, foreignSlot: Boolean): Boolean {
        val tagged = KitOwnership.arenaOf(event.cursor) != null
        val collects = event.click == ClickType.DOUBLE_CLICK
        return tagged && (foreignSlot || collects)
    }

    private fun taggedIndirectTransfer(event: InventoryClickEvent, player: Player, foreignSlot: Boolean): Boolean {
        val hotbarTagged = event.hotbarButton >= 0 &&
            KitOwnership.arenaOf(player.inventory.getItem(event.hotbarButton)) != null
        val offhandTagged = KitOwnership.arenaOf(player.inventory.itemInOffHand) != null
        val offhandSwap = event.click == ClickType.SWAP_OFFHAND && offhandTagged
        return foreignSlot && (hotbarTagged || offhandSwap)
    }

    private fun taggedForeignTransfer(event: InventoryDragEvent): Boolean {
        if (!foreignInventoryOpen(event)) return false
        val topSize = event.view.topInventory.size
        return event.newItems.any { (rawSlot, item) ->
            rawSlot < topSize && KitOwnership.arenaOf(item) != null
        }
    }

    @EventHandler
    fun onInventoryMoveItem(event: InventoryMoveItemEvent) {
        if (KitOwnership.arenaOf(event.item) != null) event.isCancelled = true
    }

    @EventHandler
    fun onInventoryPickupItem(event: InventoryPickupItemEvent) {
        if (KitOwnership.arenaOf(event.item.itemStack) != null) event.isCancelled = true
    }

    @EventHandler
    fun onInteract(event: PlayerInteractEvent) {
        val restrictions = participation.findRestrictions(event.player) ?: return
        if (!restrictions.blockPlaceCancelled) return
        val item = event.item
        if (event.clickedBlock != null && !ignites(item)) {
            event.setUseInteractedBlock(Event.Result.DENY)
        }
        if (event.action == Action.RIGHT_CLICK_BLOCK && modifiesBlock(item)) {
            event.setUseItemInHand(Event.Result.DENY)
        }
        if (item?.type?.name?.endsWith("_SPAWN_EGG") == true) {
            event.denyUse()
        }
    }

    // Ignition stays allowed by design, so these items keep the block interaction enabled
    private fun ignites(item: ItemStack?): Boolean {
        val type = item?.type
        return type == Material.FLINT_AND_STEEL || type == Material.FIRE_CHARGE
    }

    private fun modifiesBlock(item: ItemStack?): Boolean {
        val type = item?.type ?: return false
        return Tag.ITEMS_AXES.isTagged(type) ||
            Tag.ITEMS_SHOVELS.isTagged(type) ||
            Tag.ITEMS_HOES.isTagged(type) ||
            type == Material.HONEYCOMB ||
            type == Material.BRUSH
    }

    @EventHandler
    fun onInteractEntity(event: PlayerInteractEntityEvent) {
        val handItem = event.player.inventory.getItem(event.hand)
        if (participation.findRestrictions(event.player)?.inventoryTransferCancelled == true ||
            KitOwnership.arenaOf(handItem) != null ||
            carriesTaggedItem(event.rightClicked)
        ) {
            event.isCancelled = true
        }
    }

    private fun carriesTaggedItem(entity: Entity): Boolean {
        val carried = mutableListOf<ItemStack?>()
        if (entity is LivingEntity) {
            entity.equipment?.let { equipment ->
                carried += equipment.itemInMainHand
                carried += equipment.itemInOffHand
                carried += equipment.armorContents.toList()
            }
        }
        if (entity is ItemFrame) {
            carried += entity.item
        }
        if (entity is InventoryHolder) {
            carried += entity.inventory.contents.toList()
        }
        return carried.any { KitOwnership.arenaOf(it) != null }
    }

    // A subclass of PlayerInteractEntityEvent, but HandlerLists are split per event class
    @EventHandler
    fun onInteractAtEntity(event: PlayerInteractAtEntityEvent) {
        onInteractEntity(event)
    }

    @EventHandler
    fun onArmorStandManipulate(event: PlayerArmorStandManipulateEvent) {
        if (participation.findRestrictions(event.player)?.inventoryTransferCancelled == true ||
            KitOwnership.arenaOf(event.playerItem) != null ||
            KitOwnership.arenaOf(event.armorStandItem) != null
        ) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onLeashEntity(event: PlayerLeashEntityEvent) {
        val handItem = event.player.inventory.getItem(event.hand)
        if (participation.findRestrictions(event.player)?.inventoryTransferCancelled == true ||
            KitOwnership.arenaOf(handItem) != null ||
            carriesTaggedItem(event.entity)
        ) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onEntityPlace(event: EntityPlaceEvent) {
        val player = event.player ?: return
        val handItem = player.inventory.getItem(event.hand)
        if (KitOwnership.arenaOf(handItem) != null ||
            participation.findRestrictions(player)?.blockPlaceCancelled == true
        ) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onHangingPlace(event: HangingPlaceEvent) {
        val player = event.player ?: return
        if (KitOwnership.arenaOf(event.itemStack) != null ||
            participation.findRestrictions(player)?.blockPlaceCancelled == true
        ) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onBucketEmpty(event: PlayerBucketEmptyEvent) {
        if (taggedBucketInHand(event) ||
            participation.findRestrictions(event.player)?.blockPlaceCancelled == true
        ) {
            event.isCancelled = true
        }
    }

    private fun taggedBucketInHand(event: PlayerBucketEmptyEvent): Boolean {
        val handItem = event.player.inventory.getItem(event.hand)
        return KitOwnership.arenaOf(handItem) != null
    }

    @EventHandler
    fun onBucketFill(event: PlayerBucketFillEvent) {
        if (participation.findRestrictions(event.player)?.blockBreakCancelled == true) event.isCancelled = true
    }

    @EventHandler
    fun onBucketEntity(event: PlayerBucketEntityEvent) {
        if (participation.findRestrictions(event.player)?.blockBreakCancelled == true) event.isCancelled = true
    }

    // Deprecated event superseded by PlayerBucketEntityEvent. Kept for implementations that still fire it
    @Suppress("DEPRECATION")
    @EventHandler
    fun onBucketFish(event: PlayerBucketFishEvent) {
        if (participation.findRestrictions(event.player)?.blockBreakCancelled == true) event.isCancelled = true
    }

    @EventHandler
    fun onEntityPickupItem(event: EntityPickupItemEvent) {
        if (KitOwnership.arenaOf(event.item.itemStack) != null) {
            event.isCancelled = true
            return
        }
        val player = event.entity as? Player ?: return
        if (participation.findRestrictions(player)?.itemPickupCancelled == true) event.isCancelled = true
    }

    @EventHandler
    fun onAttemptPickupItem(event: PlayerAttemptPickupItemEvent) {
        if (KitOwnership.arenaOf(event.item.itemStack) != null ||
            participation.findRestrictions(event.player)?.itemPickupCancelled == true
        ) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onPickupArrow(event: PlayerPickupArrowEvent) {
        if (KitOwnership.arenaOf(event.arrow) != null) {
            event.isCancelled = true
            event.arrow.remove()
            return
        }
        if (participation.findRestrictions(event.player)?.itemPickupCancelled == true) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onHarvest(event: PlayerHarvestBlockEvent) {
        // Berry-type harvests go straight into the inventory without a pickup event
        if (participation.findRestrictions(event.player)?.itemPickupCancelled == true) event.isCancelled = true
    }

    @EventHandler
    fun onDispenseArmor(event: BlockDispenseArmorEvent) {
        if (KitOwnership.arenaOf(event.item) != null) {
            event.isCancelled = true
            return
        }
        val player = event.targetEntity as? Player ?: return
        if (participation.findRestrictions(player)?.itemPickupCancelled == true) event.isCancelled = true
    }

    @EventHandler
    fun onFertilize(event: BlockFertilizeEvent) {
        // Bone meal grows trees and crops, modifying arena blocks
        val player = event.player ?: return
        if (participation.findRestrictions(player)?.blockPlaceCancelled == true) event.isCancelled = true
    }

    @EventHandler
    fun onSignChange(event: SignChangeEvent) {
        // Anyone can rewrite an unwaxed sign
        if (participation.findRestrictions(event.player)?.blockPlaceCancelled == true) event.isCancelled = true
    }
}
