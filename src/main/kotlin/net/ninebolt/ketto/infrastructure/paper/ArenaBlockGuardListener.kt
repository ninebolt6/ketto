package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.MatchParticipationService
import org.bukkit.Material
import org.bukkit.Tag
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockFertilizeEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.block.SignChangeEvent
import org.bukkit.event.entity.EntityPlaceEvent
import org.bukkit.event.hanging.HangingPlaceEvent
import org.bukkit.event.player.PlayerBucketEmptyEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.inventory.ItemStack

class ArenaBlockGuardListener(
    private val participation: MatchParticipationService,
) : Listener {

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
