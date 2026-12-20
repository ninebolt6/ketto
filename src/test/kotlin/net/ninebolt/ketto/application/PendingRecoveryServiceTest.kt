package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.fixtures.TestApp
import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.StoredBackup
import net.ninebolt.ketto.domain.MatchId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PendingRecoveryServiceTest {

    @Test
    fun `empty backup store yields an empty list`() {
        val app = TestApp()

        assertEquals(PendingRecoveryOutput.Listed(emptyList()), app.pendingRecovery.inspect())
    }

    @Test
    fun `active match participants are excluded from pending recoveries`() {
        val app = TestApp()
        app.startMatch()

        assertEquals(PendingRecoveryOutput.Listed(emptyList()), app.pendingRecovery.inspect())
    }

    @Test
    fun `classifies offline dead online and unreadable recoveries`() {
        val app = TestApp()
        val offline = app.players.add("OfflinePlayer")
        app.players.disconnect(offline)
        val offlineRef = BackupRef.new(MatchId.new(), offline.id, offline.name)
        app.equipment.seedBackup(offlineRef)

        val dead = app.players.add("DeadPlayer")
        dead.dead = true
        val deadRef = BackupRef.new(MatchId.new(), dead.id, dead.name)
        app.equipment.seedBackup(deadRef)

        val online = app.players.add("OnlinePlayer")
        val onlineRef = BackupRef.new(MatchId.new(), online.id, online.name)
        app.equipment.seedBackup(onlineRef)

        val unreadable = StoredBackup.Unreadable(
            backupId = "corrupt-row",
            playerId = null,
            playerName = "CorruptPlayer",
        )
        app.equipment.unreadableBackups += unreadable

        val output = app.pendingRecovery.inspect()

        assertEquals(
            PendingRecoveryOutput.Listed(
                listOf(
                    PendingRecovery(
                        backupId = offlineRef.backupId.toString(),
                        playerId = offline.id,
                        playerName = "OfflinePlayer",
                        status = PendingRecoveryStatus.OFFLINE,
                    ),
                    PendingRecovery(
                        backupId = deadRef.backupId.toString(),
                        playerId = dead.id,
                        playerName = "DeadPlayer",
                        status = PendingRecoveryStatus.DEAD,
                    ),
                    PendingRecovery(
                        backupId = onlineRef.backupId.toString(),
                        playerId = online.id,
                        playerName = "OnlinePlayer",
                        status = PendingRecoveryStatus.ONLINE,
                    ),
                    PendingRecovery(
                        backupId = "corrupt-row",
                        playerId = null,
                        playerName = "CorruptPlayer",
                        status = PendingRecoveryStatus.UNREADABLE,
                    ),
                ),
            ),
            output,
        )
    }

    @Test
    fun `persistence failure returns unavailable and logs a warning`() {
        val app = TestApp()
        app.equipment.failOnInspectPending = PersistenceException("db unreadable")

        assertEquals(PendingRecoveryOutput.Unavailable, app.pendingRecovery.inspect())
        assertTrue(app.logger.warnings.any { it.contains("Could not inspect pending recoveries") })
    }
}
