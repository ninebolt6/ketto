package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.domain.RequiredWins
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
        assertEquals(RequiredWins.of(3), settings.requiredWins)
        assertEquals(LanguageCode.of("en"), settings.serverLanguage)
        assertEquals(LanguageSetting.Auto, settings.playerLanguage)
        assertTrue(logger.warnings.isEmpty())
    }

    @Test
    fun `valid values parse into typed settings`() {
        val settings = settings(
            """
            player-language: JA
            server-language: ja
            required-wins: 5
            """.trimIndent(),
        )
        assertEquals(RequiredWins.of(5), settings.requiredWins)
        assertEquals(LanguageCode.of("ja"), settings.serverLanguage)
        assertEquals(LanguageSetting.Fixed(LanguageCode.of("ja")), settings.playerLanguage)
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
        assertEquals(RequiredWins.of(3), settings.requiredWins)
        assertEquals(LanguageCode.of("en"), settings.serverLanguage)
        assertEquals(LanguageSetting.Auto, settings.playerLanguage)
        assertEquals(3, logger.warnings.size)
    }

    @Test
    fun `out of range numbers fall back to defaults with a warning`() {
        val settings = settings("required-wins: 0\n")
        assertEquals(RequiredWins.of(3), settings.requiredWins)
        assertEquals(1, logger.warnings.size)
    }
}
