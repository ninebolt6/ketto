package net.ninebolt.ketto.infrastructure.paper

import org.bukkit.configuration.file.FileConfiguration
import java.util.logging.Logger

internal class PluginSettings private constructor(
    val requiredWins: Int,
    val defaultLanguage: LanguageCode,
    val language: LanguageSetting,
) {
    companion object {
        private const val DEFAULT_REQUIRED_WINS = 3
        private val DEFAULT_LANGUAGE = LanguageCode.of("en")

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

        private fun code(config: FileConfiguration, key: String, fallback: LanguageCode, logger: Logger): LanguageCode {
            val raw = config.getString(key)?.takeIf { config.isString(key) }
            val parsed = raw?.let(LanguageCode::parse)
            warnIfPresent(config, key, parsed != null, fallback.value, logger)
            return parsed ?: fallback
        }

        private fun language(config: FileConfiguration, logger: Logger): LanguageSetting {
            val raw = config.getString("language")?.takeIf { config.isString("language") }
            warnIfPresent(config, "language", raw != null, "auto", logger)
            return when {
                raw == null || raw.equals("auto", ignoreCase = true) -> LanguageSetting.Auto
                else -> LanguageSetting.Fixed(LanguageCode.of(raw))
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
