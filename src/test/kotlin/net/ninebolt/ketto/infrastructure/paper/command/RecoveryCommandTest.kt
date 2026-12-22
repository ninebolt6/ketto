package net.ninebolt.ketto.infrastructure.paper.command

import io.mockk.every
import io.mockk.mockk
import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.infrastructure.paper.PaperInventorySnapshot
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.drainMessages
import net.ninebolt.ketto.infrastructure.paper.fixtures.opPlayer
import net.ninebolt.ketto.infrastructure.paper.fixtures.runCommand
import net.ninebolt.ketto.infrastructure.paper.fixtures.tabComplete
import net.ninebolt.ketto.infrastructure.paper.fixtures.uuid
import net.ninebolt.ketto.infrastructure.persistence.SqliteBackupStore
import net.ninebolt.ketto.infrastructure.persistence.fixtures.persistedBackup
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class RecoveryCommandTest {

    @TempDir
    lateinit var folder: File

    private lateinit var env: TestEnv

    @BeforeEach
    fun setup() {
        env = TestEnv(folder)
    }

    @AfterEach
    fun tearDown() {
        env.close()
    }

    @Test
    fun `lists empty when no pending recoveries exist for op and console`() {
        val op = env.opPlayer("Op")
        env.runCommand(op, "recovery", "list")
        assertTrue(op.drainMessages().any { it.contains("No pending recoveries") })

        val console = env.server.consoleSender
        env.runCommand(console, "recovery", "list")
        assertTrue(console.drainMessages().any { it.contains("No pending recoveries") })
    }

    @Test
    fun `lists pending recoveries with status for op and console`() {
        val op = env.opPlayer("Op")
        val offlineRef = BackupRef.new(MatchId.new(), Uuid.random(), "OfflineAlice")
        val onlinePlayer = env.player("OnlineBob")
        val onlineRef = BackupRef.new(MatchId.new(), onlinePlayer.uuid, onlinePlayer.name)
        env.backupStore.saveBackups(
            listOf(
                persistedBackup(offlineRef, PaperInventorySnapshot()),
                persistedBackup(onlineRef, PaperInventorySnapshot()),
            ),
        )
        env.store.exec(
            "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
            "corrupt-id",
            Uuid.random().toString(),
            "not-a-uuid",
            "CorruptCharlie",
            "not: [valid",
        )

        env.runCommand(op, "recovery", "list")
        val opMsgs = op.drainMessages()
        assertTrue(opMsgs.any { it.contains("Pending recoveries (3):") })
        assertTrue(
            opMsgs.any {
                it.contains("OfflineAlice") && it.contains("[offline]") && it.contains(offlineRef.backupId.toString())
            },
        )
        assertTrue(
            opMsgs.any {
                it.contains("OnlineBob") && it.contains("[online]") && it.contains(onlineRef.backupId.toString())
            },
        )
        assertTrue(
            opMsgs.any {
                it.contains("CorruptCharlie") && it.contains("[unreadable]") && it.contains("corrupt-id")
            },
        )

        val console = env.server.consoleSender
        env.runCommand(console, "recovery", "list")
        val consoleMsgs = console.drainMessages()
        assertTrue(consoleMsgs.any { it.contains("Pending recoveries (3):") })
        assertTrue(consoleMsgs.any { it.contains("OfflineAlice") && it.contains("[offline]") })
    }

    @Test
    fun `rejects non admin player and allows explicit ketto admin permission`() {
        val player = env.player("Alice")
        env.runCommand(player, "recovery", "list")
        assertTrue(player.drainMessages().any { it.contains("Incorrect argument") })

        player.addAttachment(env.plugin, ADMIN_PERMISSION, true)
        env.runCommand(player, "recovery", "list")
        assertTrue(player.drainMessages().any { it.contains("No pending recoveries") })
    }

    @Test
    fun `bare recovery shows usage and tab completion suggests list`() {
        val op = env.opPlayer("Op")
        env.runCommand(op, "recovery")
        assertTrue(op.drainMessages().any { it.contains("/ketto recovery list") })
        assertEquals(listOf("list"), env.tabComplete(op, "recovery", ""))
    }

    @Test
    fun `reports unavailable when inspection fails`() {
        val failingBackupStore = mockk<SqliteBackupStore>(relaxed = true)
        every { failingBackupStore.inspectBackups() } throws PersistenceException("disk error")
        every { failingBackupStore.findPending(any<Uuid>()) } returns null
        env.rebuildWith(backupStore = failingBackupStore)

        val op = env.opPlayer("Op")
        env.runCommand(op, "recovery", "list")
        assertTrue(op.drainMessages().any { it.contains("Could not inspect pending recoveries") })
    }
}
