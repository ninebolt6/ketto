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
import org.bukkit.event.entity.EntityShootBowEvent
import org.bukkit.event.entity.PlayerLeashEntityEvent
import org.bukkit.event.entity.ProjectileLaunchEvent
import org.bukkit.event.player.PlayerArmorStandManipulateEvent
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEntityEvent
import org.bukkit.inventory.InventoryHolder
import org.bukkit.inventory.ItemStack
import kotlin.uuid.toKotlinUuid

class ArenaEntityGuardListener(
    private val participation: MatchParticipationService,
    private val restrictions: RestrictionLookup,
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
    fun onInteractEntity(event: PlayerInteractEntityEvent) {
        val handItem = event.player.inventory.getItem(event.hand)
        if (restrictions.of(event.player)?.inventoryTransferCancelled == true ||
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
        if (restrictions.of(event.player)?.inventoryTransferCancelled == true ||
            KitOwnership.arenaOf(event.playerItem) != null ||
            KitOwnership.arenaOf(event.armorStandItem) != null
        ) {
            event.isCancelled = true
        }
    }

    @EventHandler
    fun onLeashEntity(event: PlayerLeashEntityEvent) {
        val handItem = event.player.inventory.getItem(event.hand)
        if (restrictions.of(event.player)?.inventoryTransferCancelled == true ||
            KitOwnership.arenaOf(handItem) != null ||
            carriesTaggedItem(event.entity)
        ) {
            event.isCancelled = true
        }
    }
}
