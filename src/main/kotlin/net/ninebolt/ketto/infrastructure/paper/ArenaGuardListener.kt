package net.ninebolt.ketto.infrastructure.paper

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent
import net.ninebolt.ketto.application.MatchParticipationService
import net.ninebolt.ketto.domain.ParticipantRestrictions
import org.bukkit.entity.Entity
import org.bukkit.entity.ItemFrame
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockDispenseArmorEvent
import org.bukkit.event.entity.EntityPickupItemEvent
import org.bukkit.event.entity.EntityShootBowEvent
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.event.entity.PlayerLeashEntityEvent
import org.bukkit.event.entity.ProjectileLaunchEvent
import org.bukkit.event.player.PlayerArmorStandManipulateEvent
import org.bukkit.event.player.PlayerAttemptPickupItemEvent
import org.bukkit.event.player.PlayerBucketEntityEvent
import org.bukkit.event.player.PlayerBucketFillEvent
import org.bukkit.event.player.PlayerBucketFishEvent
import org.bukkit.event.player.PlayerDropItemEvent
import org.bukkit.event.player.PlayerHarvestBlockEvent
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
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
    fun onDrop(event: PlayerDropItemEvent) {
        if (KitOwnership.arenaOf(event.itemDrop.itemStack) != null ||
            participation.findRestrictions(event.player)?.itemDropCancelled == true
        ) {
            event.isCancelled = true
        }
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
