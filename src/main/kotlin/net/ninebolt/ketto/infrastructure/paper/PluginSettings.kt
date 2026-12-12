package net.ninebolt.ketto.infrastructure.paper

import org.bukkit.configuration.file.FileConfiguration
import java.util.logging.Logger

internal class PluginSettings private constructor(
    val requiredWins: Int,
    val fallbackLanguage: LanguageCode,
    val language: LanguageSetting,
) {
    companion object {
        private const val DEFAULT_REQUIRED_WINS = 3
        private val DEFAULT_FALLBACK_LANGUAGE = LanguageCode.of("en")

        fun load(config: FileConfiguration, logger: Logger): PluginSettings = PluginSettings(
            requiredWins = positiveInt(config, "required-wins", DEFAULT_REQUIRED_WINS, logger),
            fallbackLanguage = code(config, "fallback-language", DEFAULT_FALLBACK_LANGUAGE, logger),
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
            val fixed = raw?.takeUnless { it.equals("auto", ignoreCase = true) }?.let(LanguageCode::parse)
            val valid = raw != null && (fixed != null || raw.equals("auto", ignoreCase = true))
            warnIfPresent(config, "language", valid, "auto", logger)
            return fixed?.let(LanguageSetting::Fixed) ?: LanguageSetting.Auto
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
