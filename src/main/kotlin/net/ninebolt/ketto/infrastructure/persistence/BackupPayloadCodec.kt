package net.ninebolt.ketto.infrastructure.persistence

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import org.bukkit.GameMode
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration

internal object BackupPayloadCodec {

    fun encode(backup: PersistedBackup): String {
        val yaml = YamlConfiguration()
        InventoryPayloadCodec.writeSnapshot(yaml, backup.snapshot)
        yaml["game-mode"] = backup.gameMode.name
        yaml["allow-flight"] = backup.allowFlight
        yaml["health"] = backup.health
        yaml["food-level"] = backup.foodLevel
        yaml["xp-level"] = backup.xpLevel
        yaml["xp-progress"] = backup.xpProgress.toDouble()
        yaml["captured-at"] = backup.capturedAtMillis
        yaml["potion-effects"] = backup.potionEffects.map {
            mapOf(
                "type" to it.type,
                "duration" to it.durationTicks,
                "amplifier" to it.amplifier,
                "ambient" to it.ambient,
                "particles" to it.particles,
                "icon" to it.icon,
            )
        }
        backup.returnPosition.let {
            yaml["return-position.world"] = it.world
            yaml["return-position.x"] = it.x
            yaml["return-position.y"] = it.y
            yaml["return-position.z"] = it.z
            yaml["return-position.yaw"] = it.yaw.toDouble()
            yaml["return-position.pitch"] = it.pitch.toDouble()
        }
        return yaml.saveToString()
    }

    fun decode(payload: String, ref: BackupRef): PersistedBackup {
        try {
            val yaml = InventoryPayloadCodec.load(payload)
            return PersistedBackup(
                ref = ref,
                snapshot = InventoryPayloadCodec.readSnapshot(yaml),
                gameMode = decodeGameMode(yaml["game-mode"]),
                allowFlight = decodeBoolean("flight permission", yaml["allow-flight"]),
                health = decodeDouble("health", yaml["health"]),
                foodLevel = decodeInt("food level", yaml["food-level"]),
                xpLevel = decodeInt("xp level", yaml["xp-level"]),
                xpProgress = decodeDouble("xp progress", yaml["xp-progress"]).toFloat(),
                potionEffects = decodePotionEffects(yaml.getMapList("potion-effects")),
                capturedAtMillis = decodeLong("capture time", yaml["captured-at"]),
                returnPosition = decodePosition(yaml.getConfigurationSection("return-position")),
            )
        } catch (e: Exception) {
            throw PersistenceException("Could not decode backup payload", e)
        }
    }

    private fun decodeGameMode(value: Any?): GameMode = when (value) {
        is String -> GameMode.valueOf(value)
        else -> throw IllegalArgumentException("Unexpected backup game mode: $value")
    }

    private fun decodeBoolean(name: String, value: Any?): Boolean = when (value) {
        is Boolean -> value
        else -> throw IllegalArgumentException("Unexpected backup $name: $value")
    }

    private fun decodeInt(name: String, value: Any?): Int = when (value) {
        is Int -> value
        else -> throw IllegalArgumentException("Unexpected backup $name: $value")
    }

    private fun decodeLong(name: String, value: Any?): Long = when (value) {
        is Long -> value
        is Int -> value.toLong()
        else -> throw IllegalArgumentException("Unexpected backup $name: $value")
    }

    private fun decodeDouble(name: String, value: Any?): Double = when (value) {
        is Double -> value
        is Int -> value.toDouble()
        else -> throw IllegalArgumentException("Unexpected backup $name: $value")
    }

    private fun decodePotionEffects(rows: List<Map<*, *>>): List<PersistedPotionEffect> = rows.map { row ->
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
                ?: throw IllegalArgumentException(
                    "Unexpected backup potion effect particles flag: ${row["particles"]}",
                ),
            icon = row["icon"] as? Boolean
                ?: throw IllegalArgumentException("Unexpected backup potion effect icon flag: ${row["icon"]}"),
        )
    }

    private fun decodePosition(section: ConfigurationSection?): PersistedPosition {
        val position = requireNotNull(section) { "Missing backup return position" }
        return PersistedPosition(
            world = position.getString("world")
                ?: throw IllegalArgumentException("Unexpected backup return position world"),
            x = position.getDouble("x"),
            y = position.getDouble("y"),
            z = position.getDouble("z"),
            yaw = position.getDouble("yaw").toFloat(),
            pitch = position.getDouble("pitch").toFloat(),
        )
    }
}
