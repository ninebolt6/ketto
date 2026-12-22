package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.fixtures.TestApp
import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.StoredBackup
import net.ninebolt.ketto.domain.MatchId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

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

    @Test
    fun `apply restores and teleports an online player and clears custody`() {
        val app = TestApp()
        val player = app.players.add("Alice")
        val ref = BackupRef.new(MatchId.new(), player.id, player.name)
        app.equipment.seedBackup(ref)

        assertNull(app.pendingRecovery.apply(ref.backupId.toString()))

        assertEquals(listOf(ref), app.equipment.restored)
        assertEquals(listOf(app.equipment.returnPosition), player.teleports)
        assertNull(app.equipment.findPending(player.id))
        assertTrue(app.logger.records.any { it.message.contains("Applied recovery backup") })
    }

    @Test
    fun `apply rejects an offline player with a reason`() {
        val app = TestApp()
        val player = app.players.add("Alice")
        app.players.disconnect(player)
        val ref = BackupRef.new(MatchId.new(), player.id, player.name)
        app.equipment.seedBackup(ref)

        assertEquals(RecoveryApplyError.Offline("Alice"), app.pendingRecovery.apply(ref.backupId.toString()))
        assertTrue(app.equipment.restored.isEmpty())
        assertEquals(ref, app.equipment.findPending(player.id))
    }

    @Test
    fun `apply rejects a dead player with a reason`() {
        val app = TestApp()
        val player = app.players.add("Alice")
        player.dead = true
        val ref = BackupRef.new(MatchId.new(), player.id, player.name)
        app.equipment.seedBackup(ref)

        assertEquals(RecoveryApplyError.Dead("Alice"), app.pendingRecovery.apply(ref.backupId.toString()))
        assertTrue(app.equipment.restored.isEmpty())
    }

    @Test
    fun `apply rejects unreadable and unknown backups with a reason`() {
        val app = TestApp()
        app.equipment.unreadableBackups += StoredBackup.Unreadable("corrupt-row", null, "CorruptPlayer")

        assertEquals(RecoveryApplyError.Unreadable, app.pendingRecovery.apply("corrupt-row"))
        assertEquals(RecoveryApplyError.NotFound, app.pendingRecovery.apply(Uuid.random().toString()))
        assertTrue(app.equipment.restored.isEmpty())
    }

    @Test
    fun `apply reports unavailable when inspection fails`() {
        val app = TestApp()
        app.equipment.failOnInspectPending = PersistenceException("db unreadable")

        assertEquals(RecoveryApplyError.Unavailable, app.pendingRecovery.apply("anything"))
    }

    @Test
    fun `discard removes a corrupt row and lifts custody`() {
        val app = TestApp()
        val player = app.players.add("Alice")
        val ref = BackupRef.new(MatchId.new(), player.id, player.name)
        app.equipment.seedBackup(ref)

        assertNull(app.pendingRecovery.discard(ref.backupId.toString()))

        assertNull(app.equipment.findPending(player.id))
        assertTrue(app.logger.records.any { it.message.contains("Discarded recovery backup") })
    }

    @Test
    fun `discard removes an unreadable row by its raw id`() {
        val app = TestApp()
        app.equipment.unreadableBackups += StoredBackup.Unreadable("corrupt-row", null, "CorruptPlayer")

        assertNull(app.pendingRecovery.discard("corrupt-row"))

        assertTrue(app.equipment.unreadableBackups.isEmpty())
        assertEquals(RecoveryDiscardError.NotFound, app.pendingRecovery.discard("corrupt-row"))
    }
}
