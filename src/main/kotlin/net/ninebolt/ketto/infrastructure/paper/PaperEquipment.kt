package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.InventoryBackupPort
import net.ninebolt.ketto.application.port.KitPort
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.infrastructure.persistence.PersistedBackup
import net.ninebolt.ketto.infrastructure.persistence.PersistedPosition
import net.ninebolt.ketto.infrastructure.persistence.PersistedPotionEffect
import net.ninebolt.ketto.infrastructure.persistence.SqliteBackupStore
import net.ninebolt.ketto.infrastructure.persistence.SqliteKitStore
import org.bukkit.Server
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Item
import org.bukkit.entity.Projectile
import kotlin.uuid.Uuid

class PaperEquipment(
    private val backupStore: SqliteBackupStore,
    private val kitStore: SqliteKitStore,
    private val lookup: PaperPlayerLookup,
    private val server: Server,
    private val timeMillis: () -> Long = { System.currentTimeMillis() },
) : KitPort,
    InventoryBackupPort {

    private val persistedPotionEffects = PaperPotionEffects(timeMillis)
    private val kits = mutableMapOf<Arena.Id, PaperInventorySnapshot>()

    override fun forgetKit(arena: Arena.Id) {
        kits.remove(arena)
    }

    override fun backupBeforeMatch(match: MatchId, participants: List<Participant>): List<BackupRef> {
        val captured = participants.map { participant ->
            val player = lookup.find(participant.id)
                ?: throw PersistenceException(
                    "Player ${participant.name} (${participant.id}) is not available for inventory backup",
                )
            PaperTransientItems.reclaim(player)
            PersistedBackup(
                BackupRef.new(
                    matchId = match,
                    playerId = participant.id,
                    playerName = participant.name,
                ),
                PaperInventorySnapshot.capture(player.inventory),
                player.gameMode,
                player.allowFlight,
                player.isFlying,
                player.flySpeed,
                player.walkSpeed,
                player.health,
                player.foodLevel,
                player.saturation,
                player.exhaustion,
                player.level,
                player.exp,
                player.totalExperience,
                player.activePotionEffects.map {
                    PersistedPotionEffect(
                        type = it.type.key.key,
                        durationTicks = it.duration,
                        amplifier = it.amplifier,
                        ambient = it.isAmbient,
                        particles = it.hasParticles(),
                        icon = it.hasIcon(),
                    )
                },
                timeMillis(),
                PersistedPosition(
                    world = player.world.name,
                    x = player.location.x,
                    y = player.location.y,
                    z = player.location.z,
                    yaw = player.location.yaw,
                    pitch = player.location.pitch,
                ),
                player.inventory.heldItemSlot,
            )
        }
        backupStore.saveBackups(captured)
        return captured.map { it.ref }
    }

    override fun restore(backup: BackupRef): WorldPosition {
        val persisted = backupStore.backupFor(backup)
            ?: throw PersistenceException("No stored backup ${backup.backupId} for ${backup.playerName}")
        val player = lookup.find(backup.playerId)
            ?: throw PersistenceException("Player ${backup.playerName} is not available for restore")
        val potionEffects = persistedPotionEffects.restorable(persisted, backup)
        val returnPosition = restoredReturnPosition(persisted, backup)

        PaperTransientItems.discard(player)
        persisted.snapshot.apply(player.inventory)
        player.inventory.heldItemSlot = persisted.selectedSlot
        player.gameMode = persisted.gameMode
        player.allowFlight = persisted.allowFlight
        player.flySpeed = persisted.flySpeed
        player.walkSpeed = persisted.walkSpeed
        player.isFlying = persisted.flying
        potionEffects.forEach { player.addPotionEffect(it) }
        if (!player.isDead) {
            val maxHealth = player.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
            player.health = minOf(persisted.health, maxHealth)
        }
        player.foodLevel = persisted.foodLevel
        player.saturation = persisted.saturation
        player.exhaustion = persisted.exhaustion
        player.totalExperience = persisted.totalExperience
        player.level = persisted.xpLevel
        player.exp = persisted.xpProgress
        return returnPosition
    }

    private fun restoredReturnPosition(persisted: PersistedBackup, backup: BackupRef): WorldPosition = try {
        WorldPosition.new(
            persisted.returnPosition.world,
            persisted.returnPosition.x,
            persisted.returnPosition.y,
            persisted.returnPosition.z,
            persisted.returnPosition.yaw,
            persisted.returnPosition.pitch,
        )
    } catch (e: IllegalArgumentException) {
        throw PersistenceException("Invalid return position in backup ${backup.backupId}", e)
    }

    override fun discard(backup: BackupRef) {
        backupStore.deleteBackup(backup)
    }

    override fun findPending(playerId: Uuid): BackupRef? = backupStore.findPending(playerId)

    override fun pendingRefs(): List<BackupRef> = backupStore.pendingRefs()

    override fun applyKit(arena: Arena.Id, playerId: Uuid) {
        val player = lookup.find(playerId)
            ?: throw PersistenceException("Player $playerId is not available for kit apply")
        PaperTransientItems.discard(player)
        val kit = kits.getOrPut(arena) { kitStore.loadArenaKit(arena.name) }
        KitOwnership.tag(kit, arena).apply(player.inventory)
    }

    override fun discardArenaKitResidue(arena: Arena.Id) {
        server.worlds.forEach { world ->
            world.entities.forEach { entity ->
                val matches = when (entity) {
                    is Item -> KitOwnership.matches(entity.itemStack, arena)
                    is Projectile -> KitOwnership.matches(entity, arena)
                    else -> false
                }
                if (matches) entity.remove()
            }
        }
    }

    override fun saveKit(arena: Arena.Id, playerId: Uuid) {
        val player = lookup.find(playerId)
            ?: throw PersistenceException("Player $playerId is not available for kit capture")
        val kit = PaperInventorySnapshot.capture(player.inventory)
        kitStore.saveArenaKit(arena.name, kit)
        kits[arena] = kit
    }

    override fun stripKit(playerId: Uuid) {
        val player = lookup.find(playerId)
            ?: throw PersistenceException("Player $playerId is not available for kit strip")
        PaperTransientItems.discard(player)
        player.inventory.clear()
    }
}
