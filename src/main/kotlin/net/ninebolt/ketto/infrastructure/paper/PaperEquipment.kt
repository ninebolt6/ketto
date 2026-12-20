package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.InventoryBackupPort
import net.ninebolt.ketto.application.port.KitPort
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.ReturnState
import net.ninebolt.ketto.application.port.StoredBackup
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.PlayerMovement
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.infrastructure.persistence.InspectedBackup
import net.ninebolt.ketto.infrastructure.persistence.PersistedBackup
import net.ninebolt.ketto.infrastructure.persistence.PersistedPosition
import net.ninebolt.ketto.infrastructure.persistence.PersistedPotionEffect
import net.ninebolt.ketto.infrastructure.persistence.SqliteBackupStore
import net.ninebolt.ketto.infrastructure.persistence.SqliteKitStore
import org.bukkit.NamespacedKey
import org.bukkit.Registry
import org.bukkit.Server
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Item
import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.event.inventory.InventoryType
import org.bukkit.inventory.CraftingInventory
import org.bukkit.inventory.ItemStack
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType
import kotlin.uuid.Uuid

class PaperEquipment(
    private val backupStore: SqliteBackupStore,
    private val kitStore: SqliteKitStore,
    private val lookup: PaperPlayerLookup,
    private val server: Server,
    private val backupClock: BackupGameClock,
    private val runNextTick: (() -> Unit) -> Unit,
) : KitPort,
    InventoryBackupPort {

    private val kits = mutableMapOf<Arena.Id, PaperInventorySnapshot>()

    override fun forgetKit(arena: Arena.Id) {
        kits.remove(arena)
    }

    override fun backupBeforeMatch(match: MatchId, participants: List<Participant>): List<BackupRef> {
        val clockTick = backupClock.snapshot()
        val captured = participants.map { captureBackup(match, it, clockTick.restoreTick) }
        backupStore.saveBackups(captured, clockTick)
        backupClock.trackPendingBackups()
        return captured.map { it.ref }
    }

    private fun captureBackup(match: MatchId, participant: Participant, capturedAtTick: Long): PersistedBackup {
        val player = lookup.find(participant.id)
            ?: throw PersistenceException(
                "Player ${participant.name} (${participant.id}) is not available for inventory backup",
            )
        reclaimTransientItems(player)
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

    override fun restore(backup: BackupRef, onExactRestore: () -> Unit): ReturnState {
        val persisted = backupStore.backupFor(backup)
            ?: throw PersistenceException("No stored backup ${backup.backupId} for ${backup.playerName}")
        val player = lookup.find(backup.playerId)
            ?: throw PersistenceException("Player ${backup.playerName} is not available for restore")
        val potionEffects = restorablePotionEffects(persisted, backup)
        val returnState = restoredReturnState(persisted, backup)

        discardTransientItems(player)
        restoreEquipment(player, persisted)
        player.activePotionEffects.forEach { player.removePotionEffect(it.type) }
        potionEffects.forEach { player.addPotionEffect(it) }
        val restoredEffectTypes = potionEffects.map { it.type.key.asString() }.toSet()
        val cappedStateExact = restoreCappedState(player, persisted, restoredEffectTypes, onExactRestore)
        restoreVitals(player, persisted)
        if (cappedStateExact) onExactRestore()
        return returnState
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
        onExactRestore: () -> Unit,
    ): Boolean {
        if (player.isDead) return true
        val absorptionAmount = desiredAbsorption(persisted, restoredEffectTypes)
        val maxAbsorption = player.getAttribute(Attribute.MAX_ABSORPTION)?.value
        player.absorptionAmount = maxAbsorption?.let { minOf(absorptionAmount, it) } ?: absorptionAmount
        val maxHealth = player.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
        player.health = minOf(persisted.health, maxHealth)
        val absorptionExact = maxAbsorption == null || absorptionAmount <= maxAbsorption
        return if (absorptionExact && persisted.health <= maxHealth) {
            true
        } else {
            runNextTick {
                if (!player.isDead && player.isOnline && player.isValid) {
                    val settledMaxAbsorption = player.getAttribute(Attribute.MAX_ABSORPTION)?.value
                    player.absorptionAmount = settledMaxAbsorption
                        ?.let { minOf(absorptionAmount, it) }
                        ?: absorptionAmount
                    val settledMaxHealth = player.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
                    player.health = minOf(persisted.health, settledMaxHealth)
                    onExactRestore()
                }
            }
            false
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

    private fun restorablePotionEffects(
        persisted: PersistedBackup,
        backup: BackupRef,
    ): List<PotionEffect> = persisted.potionEffects.mapNotNull {
        restorablePotionEffect(it, persisted.capturedAtTick, backup)
    }

    private fun restorablePotionEffect(
        effect: PersistedPotionEffect,
        capturedAtTick: Long,
        backup: BackupRef,
    ): PotionEffect? {
        val remainingTicks = remainingTicks(effect, capturedAtTick)
        if (remainingTicks == 0) return null
        val type = potionEffectType(effect, backup)
        return try {
            PotionEffect(type, remainingTicks, effect.amplifier, effect.ambient, effect.particles, effect.icon)
        } catch (e: IllegalArgumentException) {
            throw PersistenceException("Invalid potion effect ${effect.type} in backup ${backup.backupId}", e)
        }
    }

    private fun potionEffectType(effect: PersistedPotionEffect, backup: BackupRef): PotionEffectType {
        val key = NamespacedKey.fromString(effect.type)
            ?: throw PersistenceException("Invalid potion effect type ${effect.type} in backup ${backup.backupId}")
        return Registry.POTION_EFFECT_TYPE.get(key)
            ?: throw PersistenceException("Unknown potion effect type ${effect.type} in backup ${backup.backupId}")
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

    private fun remainingTicks(effect: PersistedPotionEffect, capturedAtTick: Long): Int {
        if (effect.durationTicks < 0) return effect.durationTicks
        val elapsedTicks = maxOf(0L, backupClock.snapshot().restoreTick - capturedAtTick)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
        val remaining = effect.durationTicks - elapsedTicks
        return if (remaining > 0) remaining else 0
    }

    override fun discard(backup: BackupRef) {
        backupStore.deleteBackup(backup)
    }

    override fun findPending(playerId: Uuid): BackupRef? = backupStore.findPending(playerId)

    override fun pendingRefs(): List<BackupRef> = backupStore.pendingRefs()

    override fun inspectPending(): List<StoredBackup> = backupStore.inspectBackups().map { entry ->
        when (entry) {
            is InspectedBackup.Unreadable -> StoredBackup.Unreadable(
                backupId = entry.backupId,
                playerId = entry.playerId,
                playerName = entry.playerName,
            )

            is InspectedBackup.Decoded -> validateStored(entry.backup)
        }
    }

    private fun validateStored(persisted: PersistedBackup): StoredBackup = try {
        restorablePotionEffects(persisted, persisted.ref)
        restoredReturnState(persisted, persisted.ref)
        StoredBackup.Valid(persisted.ref)
    } catch (_: PersistenceException) {
        StoredBackup.Unreadable(
            backupId = persisted.ref.backupId.toString(),
            playerId = persisted.ref.playerId,
            playerName = persisted.ref.playerName,
        )
    }

    override fun hasKit(arena: Arena.Id): Boolean = kitStore.hasArenaKit(arena.name)

    override fun applyKit(arena: Arena.Id, playerId: Uuid) {
        val player = lookup.find(playerId)
            ?: throw PersistenceException("Player $playerId is not available for kit apply")
        discardTransientItems(player)
        KitOwnership.tag(kit(arena), arena).apply(player.inventory)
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
        discardTransientItems(player)
        player.inventory.clear()
    }

    private fun kit(arena: Arena.Id): PaperInventorySnapshot = kits.getOrPut(arena) {
        kitStore.loadArenaKit(arena.name)
    }

    @Suppress("UsePropertyAccessSyntax")
    private fun reclaimTransientItems(player: Player) {
        val inventory = player.inventory
        val cursor = player.itemOnCursor
        if (!cursor.isEmpty) {
            dropOverflow(player, inventory.addItem(cursor))
            player.setItemOnCursor(null)
        }
        craftingGrid(player)?.let { grid ->
            val matrix = grid.matrix
            matrix.forEach { item -> if (item != null) dropOverflow(player, inventory.addItem(item)) }
            // The result is derived from the matrix, so it is discarded instead of reclaimed
            grid.setMatrix(arrayOfNulls(matrix.size))
            grid.setResult(null)
        }
        player.closeInventory()
    }

    @Suppress("UsePropertyAccessSyntax")
    private fun discardTransientItems(player: Player) {
        player.setItemOnCursor(null)
        craftingGrid(player)?.clear()
        player.closeInventory()
    }

    // The view's top inventory is nullable only under MockBukkit, whose default CRAFTING view carries none
    private fun craftingGrid(player: Player): CraftingInventory? {
        val view = player.openInventory
        if (view.type != InventoryType.CRAFTING) return null
        return view.topInventory as? CraftingInventory
    }

    private fun dropOverflow(player: Player, leftovers: Map<Int, ItemStack>) {
        leftovers.values.forEach { player.world.dropItemNaturally(player.location, it) }
    }
}
