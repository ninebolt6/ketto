package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.domain.MatchTimeout
import net.ninebolt.ketto.domain.MatchTimeoutRule
import net.ninebolt.ketto.infrastructure.paper.fixtures.RecordingLogger
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PluginSettingsTest {

    private val logger = RecordingLogger()

    private fun settings(yaml: String): PluginSettings {
        val config = YamlConfiguration()
        config.loadFromString(yaml)
        return PluginSettings.load(config, logger)
    }

    @Test
    fun `missing keys fall back to defaults without warnings`() {
        val settings = settings("")
        assertEquals(3, settings.requiredWins)
        assertEquals(LanguageCode.of("en"), settings.serverLanguage)
        assertEquals(LanguageSetting.Auto, settings.playerLanguage)
        assertEquals(MatchTimeout.Enabled.of(300, MatchTimeoutRule.MOST_WINS), settings.matchTimeout)
        assertTrue(logger.warnings.isEmpty())
    }

    @Test
    fun `valid values parse into typed settings`() {
        val settings = settings(
            """
            player-language: JA
            server-language: ja
            required-wins: 5
            match-timeout-seconds: 120
            match-timeout-rule: draw
            """.trimIndent(),
        )
        assertEquals(5, settings.requiredWins)
        assertEquals(LanguageCode.of("ja"), settings.serverLanguage)
        assertEquals(LanguageSetting.Fixed(LanguageCode.of("ja")), settings.playerLanguage)
        assertEquals(MatchTimeout.Enabled.of(120, MatchTimeoutRule.DRAW), settings.matchTimeout)
        assertTrue(logger.warnings.isEmpty())
    }

    @Test
    fun `auto language is case insensitive`() {
        assertEquals(LanguageSetting.Auto, settings("player-language: AUTO").playerLanguage)
    }

    @Test
    fun `invalid language codes fall back to auto with a warning`() {
        val settings = settings("player-language: 'j a'\n")
        assertEquals(LanguageSetting.Auto, settings.playerLanguage)
        assertEquals(1, logger.warnings.size)
    }

    @Test
    fun `auto server language is rejected with a warning`() {
        val settings = settings("server-language: AUTO\n")
        assertEquals(LanguageCode.of("en"), settings.serverLanguage)
        assertEquals(1, logger.warnings.size)
    }

    @Test
    fun `wrong scalar types fall back to defaults with a warning`() {
        val settings = settings(
            """
            player-language: 7
            server-language: 12
            required-wins: lots
            """.trimIndent(),
        )
        assertEquals(3, settings.requiredWins)
        assertEquals(LanguageCode.of("en"), settings.serverLanguage)
        assertEquals(LanguageSetting.Auto, settings.playerLanguage)
        assertEquals(3, logger.warnings.size)
    }

    @Test
    fun `out of range numbers fall back to defaults with a warning`() {
        val settings = settings("required-wins: 0\n")
        assertEquals(3, settings.requiredWins)
        assertEquals(1, logger.warnings.size)
    }

    @Test
    fun `zero match timeout disables the time limit without a warning`() {
        val settings = settings("match-timeout-seconds: 0\n")
        assertEquals(MatchTimeout.Disabled, settings.matchTimeout)
        assertTrue(logger.warnings.isEmpty())
    }

    @Test
    fun `match timeout rule is case insensitive`() {
        assertEquals(
            MatchTimeout.Enabled.of(300, MatchTimeoutRule.DRAW),
            settings("match-timeout-rule: DRAW\n").matchTimeout,
        )
        assertEquals(
            MatchTimeout.Enabled.of(300, MatchTimeoutRule.MOST_WINS),
            settings("match-timeout-rule: MOST-WINS\n").matchTimeout,
        )
        assertTrue(logger.warnings.isEmpty())
    }

    @Test
    fun `invalid match timeout values fall back to defaults with warnings`() {
        val settings = settings(
            """
            match-timeout-seconds: -10
            match-timeout-rule: sudden-death
            """.trimIndent(),
        )
        assertEquals(MatchTimeout.Enabled.of(300, MatchTimeoutRule.MOST_WINS), settings.matchTimeout)
        assertEquals(2, logger.warnings.size)
    }

    @Test
    fun `invalid match timeout rule still warns when timeout is disabled`() {
        val settings = settings(
            """
            match-timeout-seconds: 0
            match-timeout-rule: unknown
            """.trimIndent(),
        )
        assertEquals(MatchTimeout.Disabled, settings.matchTimeout)
        assertEquals(1, logger.warnings.size)
    }
}
