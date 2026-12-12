package net.ninebolt.ketto.infrastructure.paper

import org.bukkit.configuration.file.FileConfiguration
import java.util.logging.Logger

internal class PluginSettings private constructor(
    val requiredWins: Int,
    val defaultLanguage: String,
    val language: LanguageSetting,
) {
    companion object {
        private const val DEFAULT_REQUIRED_WINS = 3
        private const val DEFAULT_LANGUAGE = "en"

        fun load(config: FileConfiguration, logger: Logger): PluginSettings = PluginSettings(
            requiredWins = positiveInt(config, "required-wins", DEFAULT_REQUIRED_WINS, logger),
            defaultLanguage = code(config, "default-language", DEFAULT_LANGUAGE, logger),
            language = language(config, logger),
        )

        private fun positiveInt(config: FileConfiguration, key: String, fallback: Int, logger: Logger): Int {
            val valid = config.isInt(key) && config.getInt(key) >= 1
            warnIfPresent(config, key, valid, fallback, logger)
            return if (valid) config.getInt(key) else fallback
        }

        private fun code(config: FileConfiguration, key: String, fallback: String, logger: Logger): String {
            val value = config.getString(key)?.takeIf { config.isString(key) && it.isNotBlank() }?.lowercase()
            warnIfPresent(config, key, value != null, fallback, logger)
            return value ?: fallback
        }

        private fun language(config: FileConfiguration, logger: Logger): LanguageSetting {
            val value = config.getString("language")?.takeIf { config.isString("language") && it.isNotBlank() }
            warnIfPresent(config, "language", value != null, "auto", logger)
            return when {
                value == null || value.equals("auto", ignoreCase = true) -> LanguageSetting.Auto
                else -> LanguageSetting.Fixed(value.lowercase())
            }
        }

        private fun warnIfPresent(
            config: FileConfiguration,
            key: String,
            valid: Boolean,
            fallback: Any,
            logger: Logger,
        ) {
            if (!valid && config.contains(key)) {
                logger.warning("Invalid '$key' in config.yml; using $fallback")
            }
        }
    }
}
