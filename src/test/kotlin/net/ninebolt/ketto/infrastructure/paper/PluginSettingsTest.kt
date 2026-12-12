package net.ninebolt.ketto.infrastructure.paper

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
        assertEquals(LanguageCode.of("en"), settings.fallbackLanguage)
        assertEquals(LanguageSetting.Auto, settings.language)
        assertTrue(logger.warnings.isEmpty())
    }

    @Test
    fun `valid values parse into typed settings`() {
        val settings = settings(
            """
            language: JA
            fallback-language: ja
            required-wins: 5
            """.trimIndent(),
        )
        assertEquals(5, settings.requiredWins)
        assertEquals(LanguageCode.of("ja"), settings.fallbackLanguage)
        assertEquals(LanguageSetting.Fixed(LanguageCode.of("ja")), settings.language)
        assertTrue(logger.warnings.isEmpty())
    }

    @Test
    fun `auto language is case insensitive`() {
        assertEquals(LanguageSetting.Auto, settings("language: AUTO").language)
    }

    @Test
    fun `invalid language codes fall back to auto with a warning`() {
        val settings = settings("language: 'j a'\n")
        assertEquals(LanguageSetting.Auto, settings.language)
        assertEquals(1, logger.warnings.size)
    }

    @Test
    fun `wrong scalar types fall back to defaults with a warning`() {
        val settings = settings(
            """
            language: 7
            fallback-language: 12
            required-wins: lots
            """.trimIndent(),
        )
        assertEquals(3, settings.requiredWins)
        assertEquals(LanguageCode.of("en"), settings.fallbackLanguage)
        assertEquals(LanguageSetting.Auto, settings.language)
        assertEquals(3, logger.warnings.size)
    }

    @Test
    fun `out of range numbers fall back to defaults with a warning`() {
        val settings = settings("required-wins: 0\n")
        assertEquals(3, settings.requiredWins)
        assertEquals(1, logger.warnings.size)
    }
}
