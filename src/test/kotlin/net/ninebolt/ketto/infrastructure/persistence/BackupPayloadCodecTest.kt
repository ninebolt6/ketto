package net.ninebolt.ketto.infrastructure.persistence

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.fixtures.newParticipant
import net.ninebolt.ketto.infrastructure.paper.PaperInventorySnapshot
import net.ninebolt.ketto.infrastructure.persistence.fixtures.persistedBackup
import org.bukkit.configuration.file.YamlConfiguration
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class BackupPayloadCodecTest {

    private val ref = newParticipant("Alice").let { BackupRef.new(MatchId.new(), it.id, it.name) }
    private val valid = persistedBackup(ref, PaperInventorySnapshot()).copy(
        potionEffects = listOf(
            PersistedPotionEffect("minecraft:speed", 300, 1, ambient = true, particles = false, icon = true),
        ),
    )

    private fun payloadWith(key: String, value: Any?): String {
        val yaml = YamlConfiguration()
        yaml.loadFromString(BackupPayloadCodec.encode(valid))
        yaml[key] = value
        return yaml.saveToString()
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("invalidScalars")
    fun `a scalar that is missing or of the wrong type or range is rejected`(key: String, value: Any?) {
        assertFailsWith<PersistenceException> { BackupPayloadCodec.decode(payloadWith(key, value), ref) }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("potionEffectKeys")
    fun `a potion effect with a wrongly typed field is rejected`(key: String) {
        val row = mapOf(
            "type" to "minecraft:speed",
            "duration" to 300,
            "amplifier" to 1,
            "ambient" to true,
            "particles" to false,
            "icon" to true,
        )
        val payload = payloadWith("potion-effects", listOf(row + (key to 1.5)))

        assertFailsWith<PersistenceException> { BackupPayloadCodec.decode(payload, ref) }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("returnPositionKeys")
    fun `a payload without a usable return position is rejected`(key: String) {
        assertFailsWith<PersistenceException> { BackupPayloadCodec.decode(payloadWith(key, null), ref) }
    }

    @Test
    fun `whole numbers are accepted for decimal fields`() {
        assertEquals(valid.copy(health = 7.0), BackupPayloadCodec.decode(payloadWith("health", 7), ref))
    }

    @Test
    fun `the capture tick accepts values beyond the int range`() {
        val expected = valid.copy(capturedAtTick = Int.MAX_VALUE + 1L)

        assertEquals(expected, BackupPayloadCodec.decode(BackupPayloadCodec.encode(expected), ref))
    }

    private companion object {
        @JvmStatic
        fun invalidScalars() = listOf(
            Arguments.of("game-mode", 1),
            Arguments.of("game-mode", "UNKNOWN"),
            Arguments.of("allow-flight", null),
            Arguments.of("allow-flight", "yes"),
            Arguments.of("health", "full"),
            Arguments.of("food-level", 1.5),
            Arguments.of("captured-at-tick", "now"),
            Arguments.of("selected-slot", -1),
            Arguments.of("selected-slot", 9),
        )

        @JvmStatic
        fun potionEffectKeys() = listOf("type", "duration", "amplifier", "ambient", "particles", "icon")

        @JvmStatic
        fun returnPositionKeys() = listOf("return-position", "return-position.world")
    }
}
