package net.ninebolt.ketto.infrastructure.persistence

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import org.bukkit.GameMode
import org.bukkit.configuration.file.YamlConfiguration

internal object BackupPayloadCodec {

    fun encode(backup: PersistedBackup): String {
        val yaml = YamlConfiguration()
        InventoryPayloadCodec.writeSnapshot(yaml, backup.snapshot)
        backup.gameMode?.let { yaml.set("game-mode", it.name) }
        backup.allowFlight?.let { yaml.set("allow-flight", it) }
        backup.health?.let { yaml.set("health", it) }
        backup.foodLevel?.let { yaml.set("food-level", it) }
        backup.xpLevel?.let { yaml.set("xp-level", it) }
        backup.xpProgress?.let { yaml.set("xp-progress", it.toDouble()) }
        backup.capturedAtMillis?.let { yaml.set("captured-at", it) }
        backup.potionEffects?.let { effects ->
            yaml.set(
                "potion-effects",
                effects.map {
                    mapOf(
                        "type" to it.type,
                        "duration" to it.durationTicks,
                        "amplifier" to it.amplifier,
                        "ambient" to it.ambient,
                        "particles" to it.particles,
                        "icon" to it.icon,
                    )
                },
            )
        }
        backup.returnPosition?.let {
            yaml.set("return-position.world", it.world)
            yaml.set("return-position.x", it.x)
            yaml.set("return-position.y", it.y)
            yaml.set("return-position.z", it.z)
            yaml.set("return-position.yaw", it.yaw.toDouble())
            yaml.set("return-position.pitch", it.pitch.toDouble())
        }
        return yaml.saveToString()
    }

    fun decode(payload: String, ref: BackupRef): PersistedBackup {
        try {
            val yaml = InventoryPayloadCodec.load(payload)
            return PersistedBackup(
                ref = ref,
                snapshot = InventoryPayloadCodec.readSnapshot(yaml),
                gameMode = decodeGameMode(yaml.get("game-mode")),
                allowFlight = decodeAllowFlight(yaml.get("allow-flight")),
                health = decodeHealth(yaml.get("health")),
                foodLevel = decodeFoodLevel(yaml.get("food-level")),
                xpLevel = decodeIntOrNull("xp-level", yaml.get("xp-level")),
                xpProgress = decodeDoubleOrNull("xp-progress", yaml.get("xp-progress"))?.toFloat(),
                potionEffects = decodePotionEffects(yaml.getMapList("potion-effects")),
                capturedAtMillis = decodeLongOrNull("captured-at", yaml.get("captured-at")),
                returnPosition = decodePosition(yaml.getConfigurationSection("return-position")),
            )
        } catch (e: Exception) {
            throw PersistenceException("Could not decode backup payload", e)
        }
    }

    private fun decodeGameMode(value: Any?): GameMode? = when (value) {
        null -> null
        is String -> GameMode.valueOf(value)
        else -> throw IllegalArgumentException("Unexpected backup game mode: $value")
    }

    private fun decodeAllowFlight(value: Any?): Boolean? = when (value) {
        null -> null
        is Boolean -> value
        else -> throw IllegalArgumentException("Unexpected backup flight permission: $value")
    }

    private fun decodeHealth(value: Any?): Double? = when (value) {
        null -> null
        is Double -> value
        is Int -> value.toDouble()
        else -> throw IllegalArgumentException("Unexpected backup health: $value")
    }

    private fun decodeFoodLevel(value: Any?): Int? = decodeIntOrNull("food level", value)

    private fun decodeIntOrNull(name: String, value: Any?): Int? = when (value) {
        null -> null
        is Int -> value
        else -> throw IllegalArgumentException("Unexpected backup $name: $value")
    }

    private fun decodeLongOrNull(name: String, value: Any?): Long? = when (value) {
        null -> null
        is Long -> value
        is Int -> value.toLong()
        else -> throw IllegalArgumentException("Unexpected backup $name: $value")
    }

    private fun decodeDoubleOrNull(name: String, value: Any?): Double? = when (value) {
        null -> null
        is Double -> value
        is Int -> value.toDouble()
        else -> throw IllegalArgumentException("Unexpected backup $name: $value")
    }

    private fun decodePotionEffects(rows: List<Map<*, *>>): List<PersistedPotionEffect>? {
        if (rows.isEmpty()) return null
        return rows.map { row ->
            PersistedPotionEffect(
                type = row["type"] as? String
                    ?: throw IllegalArgumentException("Unexpected backup potion effect type: ${row["type"]}"),
                durationTicks = row["duration"] as? Int
                    ?: throw IllegalArgumentException("Unexpected backup potion effect duration: ${row["duration"]}"),
                amplifier = row["amplifier"] as? Int
                    ?: throw IllegalArgumentException("Unexpected backup potion effect amplifier: ${row["amplifier"]}"),
                ambient = row["ambient"] as? Boolean
                    ?: throw IllegalArgumentException("Unexpected backup potion effect ambient flag: ${row["ambient"]}"),
                particles = row["particles"] as? Boolean
                    ?: throw IllegalArgumentException("Unexpected backup potion effect particles flag: ${row["particles"]}"),
                icon = row["icon"] as? Boolean
                    ?: throw IllegalArgumentException("Unexpected backup potion effect icon flag: ${row["icon"]}"),
            )
        }
    }

    private fun decodePosition(section: org.bukkit.configuration.ConfigurationSection?): PersistedPosition? {
        if (section == null) return null
        return PersistedPosition(
            world = section.getString("world")
                ?: throw IllegalArgumentException("Unexpected backup return position world"),
            x = section.getDouble("x"),
            y = section.getDouble("y"),
            z = section.getDouble("z"),
            yaw = section.getDouble("yaw").toFloat(),
            pitch = section.getDouble("pitch").toFloat(),
        )
    }
}
