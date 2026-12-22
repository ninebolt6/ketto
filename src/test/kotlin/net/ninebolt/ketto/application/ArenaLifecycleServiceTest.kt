package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.fixtures.TestApp
import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.StoredBackup
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.domain.fixtures.arenaId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class ArenaLifecycleServiceTest {

    @Test
    fun `load skips every arena when definitions are unreadable`() {
        val app = TestApp()
        app.arenaRepository.save(
            Arena.Enabled.restored(
                arenaId("a1"),
                WorldPosition.new("world", 1.0, 64.0, 1.0),
                WorldPosition.new("world", 2.0, 64.0, 2.0),
            ),
        )
        app.arenaRepository.failOnLoad = true
        app.lifecycle.load()
        assertTrue(app.sessions.arenaIds().isEmpty())
        assertTrue(app.logger.warnings.any { it.contains("unreadable") })
    }

    @Test
    fun `sign refresh failure during load does not block the arena install`() {
        val app = TestApp()
        app.arenaRepository.save(
            Arena.Enabled.restored(
                arenaId("a1"),
                WorldPosition.new("world", 1.0, 64.0, 1.0),
                WorldPosition.new("world", 2.0, 64.0, 2.0),
            ),
        )
        app.arenaRepository.failOnSignRead = true
        app.lifecycle.load()
        assertTrue(arenaId("a1") in app.sessions.arenaIds())
        assertTrue(app.logger.reports.any { it.message.contains("refresh the sign") })
    }

    @Test
    fun `shutdown aborts matches and restores online pendings`() {
        val app = TestApp()
        val (p1, _) = app.startMatch()
        app.lifecycle.shutdown()
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(app.sessions.findArena("arena1")!!.enabled)
        assertNull(app.sessions.findArenaIdOf(p1.id))
        assertEquals(listOf(arenaId("arena1")), app.equipment.discardedResidues)
        assertEquals(2, app.equipment.restored.size)
    }

    @Test
    fun `load warns when pending recoveries remain after startup restore`() {
        val app = TestApp()
        app.equipment.seedBackup(BackupRef.new(MatchId.new(), Uuid.random(), "OfflineAlice"))
        app.equipment.unreadableBackups += StoredBackup.Unreadable("corrupt-1", null, "CorruptBob")

        app.lifecycle.load()

        assertTrue(
            app.logger.warnings.any {
                it.contains("2 pending recovery record(s) remain (1 unreadable)") && it.contains("/ketto recovery list")
            },
        )
    }

    @Test
    fun `load stays quiet about recoveries when none remain`() {
        val app = TestApp()

        app.lifecycle.load()

        assertTrue(app.logger.warnings.none { it.contains("pending recovery") })
    }
}
