package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.ReturnState
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.PlayerMovement
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.infrastructure.persistence.PersistedBackup
import net.ninebolt.ketto.infrastructure.persistence.PersistedPosition
import net.ninebolt.ketto.infrastructure.persistence.PersistedPotionEffect
import net.ninebolt.ketto.infrastructure.persistence.SqliteBackupStore
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Player
import org.bukkit.potion.PotionEffectType

class PaperBackupCodec(
    private val backupStore: SqliteBackupStore,
    private val lookup: PaperPlayerLookup,
    backupClock: BackupGameClock,
    private val runNextTick: (() -> Unit) -> Unit,
) {

    private val persistedPotionEffects = PaperPotionEffects(backupClock)

    fun capture(match: MatchId, participant: Participant, capturedAtTick: Long): PersistedBackup {
        val player = lookup.find(participant.id)
            ?: throw PersistenceException(
                "Player ${participant.name} (${participant.id}) is not available for inventory backup",
            )
        PaperTransientItems.reclaim(player)
        val velocity = player.velocity
        return PersistedBackup(
            ref = BackupRef.new(
                matchId = match,
                playerId = participant.id,
                playerName = participant.name,
            ),
            snapshot = PaperInventorySnapshot.capture(player.inventory),
            gameMode = player.gameMode,
            allowFlight = player.allowFlight,
            flying = player.isFlying,
            flySpeed = player.flySpeed,
            walkSpeed = player.walkSpeed,
            health = player.health,
            absorptionAmount = player.absorptionAmount,
            foodLevel = player.foodLevel,
            saturation = player.saturation,
            exhaustion = player.exhaustion,
            xpLevel = player.level,
            xpProgress = player.exp,
            totalExperience = player.totalExperience,
            potionEffects = capturePotionEffects(player),
            capturedAtTick = capturedAtTick,
            returnPosition = capturePosition(player),
            velocityX = velocity.x,
            velocityY = velocity.y,
            velocityZ = velocity.z,
            fallDistance = player.fallDistance,
            remainingAir = player.remainingAir,
            fireTicks = player.fireTicks,
            freezeTicks = player.freezeTicks,
            arrowsInBody = player.arrowsInBody,
            beeStingersInBody = player.beeStingersInBody,
            selectedSlot = player.inventory.heldItemSlot,
        )
    }

    private fun capturePotionEffects(player: Player): List<PersistedPotionEffect> = player.activePotionEffects.map {
        PersistedPotionEffect(
            type = it.type.key.asString(),
            durationTicks = it.duration,
            amplifier = it.amplifier,
            ambient = it.isAmbient,
            particles = it.hasParticles(),
            icon = it.hasIcon(),
        )
    }

    private fun capturePosition(player: Player): PersistedPosition = PersistedPosition(
        world = player.world.name,
        x = player.location.x,
        y = player.location.y,
        z = player.location.z,
        yaw = player.location.yaw,
        pitch = player.location.pitch,
    )

    fun restore(backup: BackupRef): ReturnState {
        val persisted = backupStore.backupFor(backup)
            ?: throw PersistenceException("No stored backup ${backup.backupId} for ${backup.playerName}")
        val player = lookup.find(backup.playerId)
            ?: throw PersistenceException("Player ${backup.playerName} is not available for restore")
        val potionEffects = persistedPotionEffects.restorable(persisted, backup)
        val returnState = restoredReturnState(persisted, backup)

        PaperTransientItems.discard(player)
        restoreEquipment(player, persisted)
        player.activePotionEffects.forEach { player.removePotionEffect(it.type) }
        potionEffects.forEach { player.addPotionEffect(it) }
        val restoredEffectTypes = potionEffects.map { it.type.key.asString() }.toSet()
        restoreCappedState(player, persisted, restoredEffectTypes)
        restoreVitals(player, persisted)
        return returnState
    }

    fun validate(persisted: PersistedBackup) {
        persistedPotionEffects.restorable(persisted, persisted.ref)
        restoredReturnState(persisted, persisted.ref)
    }

    private fun restoreEquipment(player: Player, persisted: PersistedBackup) {
        persisted.snapshot.apply(player.inventory)
        player.inventory.heldItemSlot = persisted.selectedSlot
        player.gameMode = persisted.gameMode
        player.allowFlight = persisted.allowFlight
        player.flySpeed = persisted.flySpeed
        player.walkSpeed = persisted.walkSpeed
        player.isFlying = persisted.flying
    }

    private fun desiredAbsorption(persisted: PersistedBackup, restoredEffectTypes: Set<String>): Double {
        val absorptionKey = PotionEffectType.ABSORPTION.key.asString()
        val backedUpAbsorption = persisted.potionEffects.any { it.type == absorptionKey }
        return if (!backedUpAbsorption || absorptionKey in restoredEffectTypes) {
            persisted.absorptionAmount
        } else {
            0.0
        }
    }

    private fun restoreCappedState(
        player: Player,
        persisted: PersistedBackup,
        restoredEffectTypes: Set<String>,
    ) {
        if (player.isDead) return
        val absorptionAmount = desiredAbsorption(persisted, restoredEffectTypes)
        val maxAbsorption = player.getAttribute(Attribute.MAX_ABSORPTION)?.value
        player.absorptionAmount = maxAbsorption?.let { minOf(absorptionAmount, it) } ?: absorptionAmount
        val maxHealth = player.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
        player.health = minOf(persisted.health, maxHealth)
        val absorptionExact = maxAbsorption == null || absorptionAmount <= maxAbsorption
        if (absorptionExact && persisted.health <= maxHealth) return
        runNextTick {
            if (!player.isDead && player.isOnline && player.isValid) {
                val settledMaxAbsorption = player.getAttribute(Attribute.MAX_ABSORPTION)?.value
                player.absorptionAmount = settledMaxAbsorption
                    ?.let { minOf(absorptionAmount, it) }
                    ?: absorptionAmount
                val settledMaxHealth = player.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
                player.health = minOf(persisted.health, settledMaxHealth)
            }
        }
    }

    private fun restoreVitals(player: Player, persisted: PersistedBackup) {
        player.foodLevel = persisted.foodLevel
        player.saturation = persisted.saturation
        player.exhaustion = persisted.exhaustion
        player.totalExperience = persisted.totalExperience
        player.level = persisted.xpLevel
        player.exp = persisted.xpProgress
        player.remainingAir = persisted.remainingAir
        player.fireTicks = persisted.fireTicks
        player.freezeTicks = persisted.freezeTicks
        player.arrowsInBody = persisted.arrowsInBody
        player.beeStingersInBody = persisted.beeStingersInBody
    }

    private fun restoredReturnState(persisted: PersistedBackup, backup: BackupRef): ReturnState = try {
        ReturnState(
            position = WorldPosition.new(
                persisted.returnPosition.world,
                persisted.returnPosition.x,
                persisted.returnPosition.y,
                persisted.returnPosition.z,
                persisted.returnPosition.yaw,
                persisted.returnPosition.pitch,
            ),
            movement = PlayerMovement(
                velocityX = persisted.velocityX,
                velocityY = persisted.velocityY,
                velocityZ = persisted.velocityZ,
                fallDistance = persisted.fallDistance,
            ),
        )
    } catch (e: IllegalArgumentException) {
        throw PersistenceException("Invalid return position in backup ${backup.backupId}", e)
    }
}
