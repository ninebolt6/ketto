package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.MatchParticipationService
import org.bukkit.entity.Entity
import org.bukkit.entity.ItemFrame
import org.bukkit.entity.LivingEntity
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.PlayerLeashEntityEvent
import org.bukkit.event.player.PlayerArmorStandManipulateEvent
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack

class ArenaEntityGuardListener(
    private val participation: MatchParticipationService,
) : Listener {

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
}
