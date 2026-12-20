package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.domain.MatchTimeout
import net.ninebolt.ketto.domain.MatchTimeoutRule
import org.bukkit.configuration.file.FileConfiguration
import java.util.Locale
import java.util.logging.Logger

internal class PluginSettings private constructor(
    val requiredWins: Int,
    val serverLanguage: LanguageCode,
    val playerLanguage: LanguageSetting,
    val challengeTimeoutSeconds: Long,
    val matchTimeout: MatchTimeout,
) {
    companion object {
        private const val DEFAULT_REQUIRED_WINS = 3
        private const val DEFAULT_CHALLENGE_TIMEOUT_SECONDS = 60L
        private const val DEFAULT_MATCH_TIMEOUT_SECONDS = 300L
        private const val DEFAULT_MATCH_TIMEOUT_RULE = "most-wins"
        private val DEFAULT_SERVER_LANGUAGE = LanguageCode.of("en")

        fun load(config: FileConfiguration, logger: Logger): PluginSettings = PluginSettings(
            requiredWins = positiveInt(config, "required-wins", DEFAULT_REQUIRED_WINS, logger),
            serverLanguage = serverLanguage(config, logger),
            playerLanguage = playerLanguage(config, logger),
            challengeTimeoutSeconds = positiveLong(
                config,
                "challenge-timeout-seconds",
                DEFAULT_CHALLENGE_TIMEOUT_SECONDS,
                logger,
            ),
            matchTimeout = matchTimeout(config, logger),
        )

        private fun positiveInt(config: FileConfiguration, key: String, fallback: Int, logger: Logger): Int {
            val valid = config.isInt(key) && config.getInt(key) >= 1
            warnIfPresent(config, key, valid, fallback, logger)
            return if (valid) config.getInt(key) else fallback
        }

        private fun positiveLong(config: FileConfiguration, key: String, fallback: Long, logger: Logger): Long {
            val valid = (config.isInt(key) || config.isLong(key)) && config.getLong(key) >= 1
            warnIfPresent(config, key, valid, fallback, logger)
            return if (valid) config.getLong(key) else fallback
        }

        private fun nonNegativeLong(config: FileConfiguration, key: String, fallback: Long, logger: Logger): Long {
            val valid = (config.isInt(key) || config.isLong(key)) && config.getLong(key) >= 0
            warnIfPresent(config, key, valid, fallback, logger)
            return if (valid) config.getLong(key) else fallback
        }

        private fun matchTimeout(config: FileConfiguration, logger: Logger): MatchTimeout {
            val seconds = nonNegativeLong(config, "match-timeout-seconds", DEFAULT_MATCH_TIMEOUT_SECONDS, logger)
            val rule = matchTimeoutRule(config, logger)
            return if (seconds == 0L) MatchTimeout.Disabled else MatchTimeout.Enabled.of(seconds, rule)
        }

        private fun matchTimeoutRule(config: FileConfiguration, logger: Logger): MatchTimeoutRule {
            val raw = config.getString("match-timeout-rule")?.takeIf { config.isString("match-timeout-rule") }
            val parsed = when (raw?.lowercase(Locale.ROOT)) {
                "most-wins" -> MatchTimeoutRule.MOST_WINS
                "draw" -> MatchTimeoutRule.DRAW
                else -> null
            }
            warnIfPresent(config, "match-timeout-rule", parsed != null, DEFAULT_MATCH_TIMEOUT_RULE, logger)
            return parsed ?: MatchTimeoutRule.MOST_WINS
        }

        private fun serverLanguage(config: FileConfiguration, logger: Logger): LanguageCode {
            val raw = config.getString("server-language")?.takeIf { config.isString("server-language") }
            val parsed = raw?.let(LanguageCode::parse)?.takeUnless { it.value == "auto" }
            warnIfPresent(config, "server-language", parsed != null, DEFAULT_SERVER_LANGUAGE.value, logger)
            return parsed ?: DEFAULT_SERVER_LANGUAGE
        }

        private fun playerLanguage(config: FileConfiguration, logger: Logger): LanguageSetting {
            val raw = config.getString("player-language")?.takeIf { config.isString("player-language") }
            val fixed = raw?.takeUnless { it.equals("auto", ignoreCase = true) }?.let(LanguageCode::parse)
            val valid = raw != null && (fixed != null || raw.equals("auto", ignoreCase = true))
            warnIfPresent(config, "player-language", valid, "auto", logger)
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
