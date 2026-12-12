package net.ninebolt.ketto.infrastructure.paper.message

import net.ninebolt.ketto.infrastructure.paper.LanguageCode
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.util.Locale
import java.util.logging.Logger

internal object LanguageFiles {

    val BUNDLED_LANGS = listOf("ja", "en")

    fun dir(dataFolder: File): File = File(dataFolder, "messages")

    private fun bundledYaml(lang: String): YamlConfiguration? = LanguageFiles::class.java
        .getResourceAsStream("/messages/$lang.yaml")
        ?.bufferedReader()?.use { YamlConfiguration.loadConfiguration(it) }

    fun syncBundled(dataFolder: File, logger: Logger, saveResource: (String) -> Unit) {
        BUNDLED_LANGS.forEach { lang ->
            val path = "messages/$lang.yaml"
            val bundled = bundledYaml(lang) ?: return@forEach
            val target = File(dataFolder, path)
            if (!target.exists()) saveResource(path)
            val added = backfill(target, bundled)
            if (added > 0) logger.info("$path: appended $added new message key(s)")
        }
    }

    fun loadBundles(messagesDir: File): Map<String, Map<String, String>> {
        val bundled = BUNDLED_LANGS.mapNotNull { lang ->
            bundledYaml(lang)?.let { lang to flatten(it) }
        }.toMap()
        val overrides = messagesDir.listFiles { f -> f.name.matches(Regex(".+\\.ya?ml")) }
            ?.groupBy { it.nameWithoutExtension.lowercase(Locale.ROOT) }
            ?.mapValues { (_, files) ->
                val selected = files.firstOrNull { it.extension == "yaml" } ?: files.first()
                flatten(YamlConfiguration.loadConfiguration(selected))
            }.orEmpty()
        return (bundled.keys + overrides.keys)
            .associateWith { bundled[it].orEmpty() + overrides[it].orEmpty() }
    }

    fun warnIncomplete(bundles: Map<String, Map<String, String>>, fallbackLang: LanguageCode, logger: Logger) {
        bundles[fallbackLang.value]?.keys.orEmpty().forEach { key ->
            bundles.filterKeys { it != fallbackLang.value }
                .filterValues { key !in it }
                .keys.forEach { lang ->
                    logger.warning("language '$lang' is missing key '$key' (falls back to '$fallbackLang')")
                }
        }
    }

    fun backfill(file: File, bundled: YamlConfiguration): Int {
        val existing = YamlConfiguration.loadConfiguration(file)
        val patch = YamlConfiguration()
        bundled.getKeys(true)
            .filter { bundled.isString(it) && !existing.contains(it) }
            .forEach { patch[it] = bundled.getString(it) }
        val added = patch.getKeys(true).count { patch.isString(it) }
        if (added > 0) file.appendText("\n" + patch.saveToString())
        return added
    }

    private fun flatten(config: YamlConfiguration): Map<String, String> = config.getValues(true)
        .mapNotNull { (key, value) -> (value as? String)?.let { key to it } }
        .toMap()
}
