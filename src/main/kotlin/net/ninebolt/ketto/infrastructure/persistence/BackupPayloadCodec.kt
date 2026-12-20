package net.ninebolt.ketto.infrastructure.persistence

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import org.bukkit.GameMode
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.InvalidConfigurationException
import org.bukkit.configuration.file.YamlConfiguration

internal object BackupPayloadCodec {

    fun encode(backup: PersistedBackup): String {
        val yaml = YamlConfiguration()
        InventoryPayloadCodec.writeSnapshot(yaml, backup.snapshot)
        yaml["game-mode"] = backup.gameMode.name
        yaml["allow-flight"] = backup.allowFlight
        yaml["flying"] = backup.flying
        yaml["fly-speed"] = backup.flySpeed.toDouble()
        yaml["walk-speed"] = backup.walkSpeed.toDouble()
        yaml["health"] = backup.health
        yaml["absorption-amount"] = backup.absorptionAmount
        yaml["food-level"] = backup.foodLevel
        yaml["saturation"] = backup.saturation.toDouble()
        yaml["exhaustion"] = backup.exhaustion.toDouble()
        yaml["xp-level"] = backup.xpLevel
        yaml["xp-progress"] = backup.xpProgress.toDouble()
        yaml["total-experience"] = backup.totalExperience
        yaml["captured-at-tick"] = backup.capturedAtTick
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
        yaml["velocity-x"] = backup.velocityX
        yaml["velocity-y"] = backup.velocityY
        yaml["velocity-z"] = backup.velocityZ
        yaml["fall-distance"] = backup.fallDistance.toDouble()
        yaml["remaining-air"] = backup.remainingAir
        yaml["fire-ticks"] = backup.fireTicks
        yaml["freeze-ticks"] = backup.freezeTicks
        yaml["arrows-in-body"] = backup.arrowsInBody
        yaml["bee-stingers-in-body"] = backup.beeStingersInBody
        yaml["selected-slot"] = backup.selectedSlot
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
                flying = decodeBoolean("flying state", yaml["flying"]),
                flySpeed = decodeFloat("fly speed", yaml["fly-speed"]),
                walkSpeed = decodeFloat("walk speed", yaml["walk-speed"]),
                health = decodeDouble("health", yaml["health"]),
                absorptionAmount = decodeDouble("absorption amount", yaml["absorption-amount"]),
                foodLevel = decodeInt("food level", yaml["food-level"]),
                saturation = decodeFloat("saturation", yaml["saturation"]),
                exhaustion = decodeFloat("exhaustion", yaml["exhaustion"]),
                xpLevel = decodeInt("xp level", yaml["xp-level"]),
                xpProgress = decodeFloat("xp progress", yaml["xp-progress"]),
                totalExperience = decodeInt("total experience", yaml["total-experience"]),
                potionEffects = decodePotionEffects(yaml.getMapList("potion-effects")),
                capturedAtTick = decodeLong("capture tick", yaml["captured-at-tick"]),
                returnPosition = decodePosition(yaml.getConfigurationSection("return-position")),
                velocityX = decodeDouble("velocity x", yaml["velocity-x"]),
                velocityY = decodeDouble("velocity y", yaml["velocity-y"]),
                velocityZ = decodeDouble("velocity z", yaml["velocity-z"]),
                fallDistance = decodeFloat("fall distance", yaml["fall-distance"]),
                remainingAir = decodeInt("remaining air", yaml["remaining-air"]),
                fireTicks = decodeInt("fire ticks", yaml["fire-ticks"]),
                freezeTicks = decodeInt("freeze ticks", yaml["freeze-ticks"]),
                arrowsInBody = decodeInt("arrows in body", yaml["arrows-in-body"]),
                beeStingersInBody = decodeInt("bee stingers in body", yaml["bee-stingers-in-body"]),
                selectedSlot = decodeSelectedSlot(yaml["selected-slot"]),
            )
        } catch (e: InvalidConfigurationException) {
            throw PersistenceException("Could not decode backup payload", e)
        } catch (e: IllegalArgumentException) {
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

    private fun decodeFloat(name: String, value: Any?): Float = decodeDouble(name, value).toFloat()

    private fun decodeSelectedSlot(value: Any?): Int {
        val slot = decodeInt("selected slot", value)
        require(slot in 0..LAST_HOTBAR_SLOT) { "Unexpected backup selected slot: $slot" }
        return slot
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

    private const val LAST_HOTBAR_SLOT = 8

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
