package net.ninebolt.ketto.infrastructure.paper

import com.destroystokyo.paper.event.player.PlayerPostRespawnEvent
import net.ninebolt.ketto.application.ChallengeService
import net.ninebolt.ketto.application.MatchParticipationService
import net.ninebolt.ketto.application.MatchProgressionService
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.CommandKind
import net.ninebolt.ketto.domain.DamageAdmission
import net.ninebolt.ketto.domain.DamagePolicy
import net.ninebolt.ketto.domain.DefeatCause
import net.ninebolt.ketto.domain.ParticipantRestrictions
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.PlayerDeathEvent
import org.bukkit.event.player.PlayerCommandPreprocessEvent
import org.bukkit.event.player.PlayerGameModeChangeEvent
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerQuitEvent
import kotlin.uuid.toKotlinUuid

class ArenaMatchListener(
    private val participation: MatchParticipationService,
    private val progression: MatchProgressionService,
    private val challenges: ChallengeService,
    private val lookup: PaperPlayerLookup,
    private val messenger: Messenger,
    private val restrictions: RestrictionLookup,
) : Listener {

    @EventHandler(priority = EventPriority.HIGH)
    fun onDeath(event: PlayerDeathEvent) {
        val player = event.entity
        val id = player.uniqueId.toKotlinUuid()
        val paired = participation.findMatchOf(id)?.state is ArenaState.Paired
        val custody = restrictions.custodyOutstanding(player)
        if (!paired && !custody) return
        if (custody) {
            event.keepInventory = true
            event.drops.clear()
            // keepInventory protects only items, not experience
            event.droppedExp = 0
            event.keepLevel = true
        }
        if (paired && !participation.defeat(id, DefeatCause.DEATH)) {
            participation.requestRespawn(id)
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    fun onPostRespawn(event: PlayerPostRespawnEvent) {
        participation.respawned(event.player.uniqueId.toKotlinUuid())
    }

    @EventHandler(priority = EventPriority.HIGH)
    fun onGameModeChange(event: PlayerGameModeChangeEvent) {
        if (event.cause != PlayerGameModeChangeEvent.Cause.HARDCORE_DEATH) return
        if (progression.consumeHardcoreSpectatorOverride(event.player.uniqueId.toKotlinUuid())) {
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    fun onDamage(event: EntityDamageEvent) {
        if (event is EntityDamageByEntityEvent) {
            onEntityDamage(event)
            return
        }
        val player = event.entity as? Player ?: return
        if (restrictions.of(player)?.damagePolicy == DamagePolicy.BLOCKED) {
            event.isCancelled = true
        }
    }

    private fun onEntityDamage(event: EntityDamageByEntityEvent) {
        val victim = event.entity as? Player
        if (victim != null && restrictions.of(victim)?.damagePolicy == DamagePolicy.BLOCKED) {
            event.isCancelled = true
            return
        }
        val allowed = DamageAdmission.allows(
            victim = sideOf(event.entity as? Player),
            attacker = sideOf(event.damageSource.causingEntity as? Player),
        )
        if (!allowed) event.isCancelled = true
    }

    private fun sideOf(player: Player?): DamageAdmission.Side? {
        val id = player?.uniqueId?.toKotlinUuid() ?: return null
        return participation.findMatchOf(id)?.let { DamageAdmission.Side(id, it) }
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        // A quitting player can no longer be fetched from Server, so the event's Player must be resolved synchronously
        lookup.scopeQuitting(event.player) {
            participation.quit(event.player.uniqueId.toKotlinUuid())
        }
        challenges.cancelInvolving(event.player.uniqueId.toKotlinUuid())
    }

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {
        participation.restorePending(event.player.uniqueId.toKotlinUuid())
    }

    @EventHandler
    fun onMove(event: PlayerMoveEvent) {
        // PlayerTeleportEvent has its own HandlerList and never reaches this handler
        val match = participation.findMatchOf(event.player.uniqueId.toKotlinUuid()) ?: return
        if (ParticipantRestrictions.forState(match.state.kind).horizontalMoveFrozen) {
            val from = event.from
            val to = event.to
            if (from.blockX != to.blockX || from.blockZ != to.blockZ) {
                event.setTo(from)
            }
        }
        // Since 1.18 a world's min height can be below y=0
        if (match.resolvesVoidFall && event.to.y <= (event.to.world?.minHeight ?: 0)) {
            participation.defeat(event.player.uniqueId.toKotlinUuid(), DefeatCause.FALL)
        }
    }

    @EventHandler
    fun onCommand(event: PlayerCommandPreprocessEvent) {
        val restrictions = restrictions.of(event.player) ?: return
        if (!restrictions.commandRestriction.allows(classifyCommand(event.message))) {
            event.isCancelled = true
            messenger.send(event.player, Message.CommandBlocked)
        }
    }
}

internal fun classifyCommand(rawMessage: String): CommandKind {
    val tokens = rawMessage.trim().removePrefix("/").split(WHITESPACE)
    val root = tokens.firstOrNull()?.lowercase()
    return when {
        tokens.size != 2 || (root != "ketto" && root != "ketto:ketto") -> CommandKind.OTHER
        tokens[1].equals("leave", ignoreCase = true) -> CommandKind.LEAVE
        else -> CommandKind.OTHER
    }
}

private val WHITESPACE = Regex("\\s+")
