package net.ninebolt.ketto.infrastructure.paper

import org.bukkit.configuration.file.FileConfiguration
import java.util.logging.Logger

internal class PluginSettings private constructor(
    val requiredWins: Int,
    val defaultLanguage: String,
    val language: String,
    val challengeTimeoutSeconds: Long,
) {
    companion object {
        fun load(config: FileConfiguration, logger: Logger): PluginSettings {
            val wins = config.getInt("required-wins", 3)
            if (wins < 1) logger.warning("required-wins must be >= 1 (was $wins); using 1")
            val timeout = config.getLong("challenge-timeout-seconds", 60)
            if (timeout < 1) logger.warning("challenge-timeout-seconds must be >= 1 (was $timeout); using 60")
            return PluginSettings(
                requiredWins = wins.coerceAtLeast(1),
                defaultLanguage = config.getString("default-language") ?: "en",
                language = config.getString("language") ?: "auto",
                challengeTimeoutSeconds = if (timeout < 1) 60 else timeout,
            )
        }
    }
}
