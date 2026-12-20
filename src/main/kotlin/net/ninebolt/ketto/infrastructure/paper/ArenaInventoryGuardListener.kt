package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.MatchParticipationService
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryInteractEvent
import org.bukkit.event.inventory.InventoryMoveItemEvent
import org.bukkit.event.inventory.InventoryPickupItemEvent
import org.bukkit.event.inventory.InventoryType

class ArenaInventoryGuardListener(
    private val participation: MatchParticipationService,
) : Listener {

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
        val player = event.whoClicked as? Player
        return top != InventoryType.CRAFTING &&
            top != InventoryType.PLAYER &&
            player != null &&
            participation.findRestrictions(player)?.inventoryTransferCancelled == true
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
}
