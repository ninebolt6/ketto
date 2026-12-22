package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.VitalsCorrection
import net.ninebolt.ketto.infrastructure.persistence.SqliteBackupStore
import org.bukkit.attribute.Attribute
import org.bukkit.entity.Player
import kotlin.uuid.Uuid
import kotlin.uuid.toKotlinUuid

class PaperVitalsSettle(
    private val backupStore: SqliteBackupStore,
    private val lookup: PaperPlayerLookup,
    private val runNextTick: (() -> Unit) -> Unit,
) {

    fun restoreVitalsCorrection(playerId: Uuid) {
        val correction = backupStore.vitalsCorrectionFor(playerId) ?: return
        val player = lookup.find(playerId)?.takeIf { it.isOnline && !it.isDead } ?: return
        settle(player, correction.health, correction.absorption)
    }

    // A newer restore supersedes any correction a previous restore still owed
    fun settle(player: Player, health: Double, absorption: Double) {
        val maxAbsorption = player.getAttribute(Attribute.MAX_ABSORPTION)?.value
        player.absorptionAmount = maxAbsorption?.let { minOf(absorption, it) } ?: absorption
        val maxHealth = player.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
        player.health = minOf(health, maxHealth)
        val absorptionExact = maxAbsorption == null || absorption <= maxAbsorption
        val playerId = player.uniqueId.toKotlinUuid()
        if (absorptionExact && health <= maxHealth) {
            backupStore.deleteVitalsCorrection(playerId)
            return
        }
        backupStore.saveVitalsCorrection(playerId, VitalsCorrection(health, absorption))
        runNextTick {
            if (!player.isDead && player.isOnline && player.isValid) {
                val settledMaxAbsorption = player.getAttribute(Attribute.MAX_ABSORPTION)?.value
                player.absorptionAmount = settledMaxAbsorption
                    ?.let { minOf(absorption, it) }
                    ?: absorption
                val settledMaxHealth = player.getAttribute(Attribute.MAX_HEALTH)?.value ?: 20.0
                player.health = minOf(health, settledMaxHealth)
                backupStore.deleteVitalsCorrection(playerId)
            }
        }
    }
}
