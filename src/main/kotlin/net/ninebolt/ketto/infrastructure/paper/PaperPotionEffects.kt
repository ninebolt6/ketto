package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.infrastructure.persistence.PersistedBackup
import net.ninebolt.ketto.infrastructure.persistence.PersistedPotionEffect
import org.bukkit.NamespacedKey
import org.bukkit.Registry
import org.bukkit.potion.PotionEffect
import org.bukkit.potion.PotionEffectType

internal class PaperPotionEffects(private val timeMillis: () -> Long) {

    fun restorable(
        persisted: PersistedBackup,
        backup: BackupRef,
    ): List<PotionEffect> = persisted.potionEffects.mapNotNull {
        restorableEffect(it, persisted.capturedAtMillis, backup)
    }

    private fun restorableEffect(
        effect: PersistedPotionEffect,
        capturedAtMillis: Long,
        backup: BackupRef,
    ): PotionEffect? {
        val remainingTicks = remainingTicks(effect, capturedAtMillis)
        if (remainingTicks == 0) return null
        val type = potionEffectType(effect, backup)
        return try {
            PotionEffect(type, remainingTicks, effect.amplifier, effect.ambient, effect.particles, effect.icon)
        } catch (e: IllegalArgumentException) {
            throw PersistenceException("Invalid potion effect ${effect.type} in backup ${backup.backupId}", e)
        }
    }

    private fun potionEffectType(effect: PersistedPotionEffect, backup: BackupRef): PotionEffectType {
        val key = try {
            NamespacedKey.minecraft(effect.type)
        } catch (e: IllegalArgumentException) {
            throw PersistenceException("Invalid potion effect type ${effect.type} in backup ${backup.backupId}", e)
        }
        return Registry.POTION_EFFECT_TYPE.get(key)
            ?: throw PersistenceException("Unknown potion effect type ${effect.type} in backup ${backup.backupId}")
    }

    private fun remainingTicks(effect: PersistedPotionEffect, capturedAtMillis: Long): Int {
        if (effect.durationTicks < 0) return effect.durationTicks
        val elapsedTicks = ((timeMillis() - capturedAtMillis) / 50).toInt()
        val remaining = effect.durationTicks - elapsedTicks
        return if (remaining > 0) remaining else 0
    }
}
