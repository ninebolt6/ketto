package net.ninebolt.ketto.infrastructure.paper.command

import io.mockk.every
import io.mockk.mockk
import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.infrastructure.paper.PaperInventorySnapshot
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.drainMessages
import net.ninebolt.ketto.infrastructure.paper.fixtures.opPlayer
import net.ninebolt.ketto.infrastructure.paper.fixtures.runCommand
import net.ninebolt.ketto.infrastructure.paper.fixtures.tabComplete
import net.ninebolt.ketto.infrastructure.paper.fixtures.uuid
import net.ninebolt.ketto.infrastructure.paper.toWorldPosition
import net.ninebolt.ketto.infrastructure.persistence.InspectedBackup
import net.ninebolt.ketto.infrastructure.persistence.PersistedPosition
import net.ninebolt.ketto.infrastructure.persistence.SqliteBackupStore
import net.ninebolt.ketto.infrastructure.persistence.fixtures.countRows
import net.ninebolt.ketto.infrastructure.persistence.fixtures.persistedBackup
import org.bukkit.Material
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
        assertEquals(listOf("apply", "discard", "list"), env.tabComplete(op, "recovery", ""))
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

    @Test
    fun `apply restores the inventory and teleports for a valid backup of an online player`() {
        val op = env.opPlayer("Op")
        val player = env.player("Alice")
        val ref = BackupRef.new(MatchId.new(), player.uuid, player.name)
        val backup = persistedBackup(ref, PaperInventorySnapshot(items = listOf(env.item(Material.BREAD))))
            .copy(returnPosition = PersistedPosition("world", 3.0, 65.0, 3.0, 0f, 0f))
        env.backupStore.saveBackups(listOf(backup))

        env.runCommand(op, "recovery", "apply", ref.backupId.toString())

        assertTrue(op.drainMessages().any { it.contains("Applied backup ${ref.backupId}") })
        assertEquals(Material.BREAD, player.inventory.contents[0]?.type)
        assertEquals(WorldPosition.new("world", 3.0, 65.0, 3.0), player.toWorldPosition())
        assertEquals(0, countRows(env.store, "backups"))
        assertTrue(env.recovery.custodyOutstanding(player.uuid).not())
    }

    @Test
    fun `apply rejects offline unreadable and unknown backups with reasons`() {
        val op = env.opPlayer("Op")
        val offlineRef = BackupRef.new(MatchId.new(), Uuid.random(), "OfflineAlice")
        env.backupStore.saveBackups(listOf(persistedBackup(offlineRef, PaperInventorySnapshot())))
        env.store.exec(
            "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
            Uuid.random().toString(),
            Uuid.random().toString(),
            Uuid.random().toString(),
            "CorruptCharlie",
            "not: [valid",
        )
        val corruptId = env.backupStore.inspectBackups().last().let {
            (it as InspectedBackup.Unreadable).backupId
        }

        env.runCommand(op, "recovery", "apply", offlineRef.backupId.toString())
        assertTrue(op.drainMessages().any { it.contains("OfflineAlice is offline") })

        env.runCommand(op, "recovery", "apply", corruptId)
        assertTrue(op.drainMessages().any { it.contains("unreadable") })

        val unknown = Uuid.random().toString()
        env.runCommand(op, "recovery", "apply", unknown)
        assertTrue(op.drainMessages().any { it.contains("No pending recovery backup with id $unknown") })
    }

    @Test
    fun `listing then discarding a corrupt row lifts the returning-player restriction`() {
        val op = env.opPlayer("Op")
        val player = env.player("Alice")
        val corruptId = Uuid.random().toString()
        env.store.exec(
            "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
            corruptId,
            Uuid.random().toString(),
            player.uuid.toString(),
            "Alice",
            "not: [valid",
        )

        env.runCommand(op, "recovery", "list")
        assertTrue(op.drainMessages().any { it.contains("Alice") && it.contains("[unreadable]") })

        assertTrue(env.recovery.custodyOutstanding(player.uuid))
        env.runCommand(player, "stats")
        assertTrue(player.drainMessages().any { it.contains("cannot use commands") })

        env.runCommand(op, "recovery", "discard", corruptId)

        assertTrue(op.drainMessages().any { it.contains("Discarded recovery backup $corruptId") })
        assertEquals(0, countRows(env.store, "backups"))
        assertTrue(env.recovery.custodyOutstanding(player.uuid).not())

        env.runCommand(player, "stats")
        assertTrue(player.drainMessages().none { it.contains("cannot use commands") })
    }

    @Test
    fun `discard accepts a quoted corrupt id containing symbols and suggests it quoted`() {
        val op = env.opPlayer("Op")
        env.store.exec(
            "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
            "corrupt:id",
            Uuid.random().toString(),
            "not-a-uuid",
            "CorruptCharlie",
            "not: [valid",
        )

        assertEquals(listOf("\"corrupt:id\""), env.tabComplete(op, "recovery", "discard", ""))

        env.runCommand(op, "recovery", "discard", "\"corrupt:id\"")

        assertTrue(op.drainMessages().any { it.contains("Discarded recovery backup corrupt:id") })
        assertEquals(0, countRows(env.store, "backups"))
    }

    @Test
    fun `discard matches an uppercase stored id typed in lowercase`() {
        val op = env.opPlayer("Op")
        val ref = BackupRef.new(MatchId.new(), Uuid.random(), "UppercaseAlice")
        env.backupStore.saveBackups(listOf(persistedBackup(ref, PaperInventorySnapshot())))
        env.store.exec("UPDATE backups SET backup_id = ?", ref.backupId.toString().uppercase())

        env.runCommand(op, "recovery", "discard", ref.backupId.toString())

        assertTrue(op.drainMessages().any { it.contains("Discarded recovery backup ${ref.backupId}") })
        assertEquals(0, countRows(env.store, "backups"))
    }

    @Test
    fun `discard deletes only the exact row when case variants of the same id exist`() {
        val op = env.opPlayer("Op")
        fun insertCorrupt(id: String) = env.store.exec(
            "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
            id,
            Uuid.random().toString(),
            Uuid.random().toString(),
            "CorruptCharlie",
            "not: [valid",
        )
        insertCorrupt("corrupt-id")
        insertCorrupt("CORRUPT-ID")

        env.runCommand(op, "recovery", "discard", "Corrupt-Id")
        assertTrue(op.drainMessages().any { it.contains("No pending recovery backup with id Corrupt-Id") })
        assertEquals(2, countRows(env.store, "backups"))

        env.runCommand(op, "recovery", "discard", "corrupt-id")
        assertTrue(op.drainMessages().any { it.contains("Discarded recovery backup corrupt-id") })
        assertEquals(1, countRows(env.store, "backups"))
    }

    @Test
    fun `discard rejects an unknown backup id`() {
        val op = env.opPlayer("Op")
        val unknown = Uuid.random().toString()
        env.runCommand(op, "recovery", "discard", unknown)
        assertTrue(op.drainMessages().any { it.contains("No pending recovery backup with id $unknown") })
    }
}
