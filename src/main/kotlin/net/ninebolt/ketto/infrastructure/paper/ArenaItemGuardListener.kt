package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.MatchParticipationService
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockDispenseArmorEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.event.player.PlayerAttemptPickupItemEvent
import org.bukkit.event.player.PlayerBucketEntityEvent
import org.bukkit.event.player.PlayerBucketFillEvent
import org.bukkit.event.player.PlayerBucketFishEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerHarvestBlockEvent
import org.bukkit.event.player.PlayerPickupArrowEvent

class ArenaItemGuardListener(
    private val participation: MatchParticipationService,
) : Listener {

    @EventHandler
    fun onItemSpawn(event: ItemSpawnEvent) {
        if (KitOwnership.arenaOf(event.entity.itemStack) != null) {
            event.entity.remove()
        }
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
}
