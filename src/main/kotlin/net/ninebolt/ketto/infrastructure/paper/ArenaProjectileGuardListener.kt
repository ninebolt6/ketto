package net.ninebolt.ketto.infrastructure.paper

import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent
import net.ninebolt.ketto.application.MatchParticipationService
import net.ninebolt.ketto.domain.ParticipantRestrictions
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityShootBowEvent
import org.bukkit.event.entity.ProjectileLaunchEvent
import kotlin.uuid.toKotlinUuid

class ArenaProjectileGuardListener(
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
}
