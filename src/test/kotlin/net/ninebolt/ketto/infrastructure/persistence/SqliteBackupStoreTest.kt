package net.ninebolt.ketto.infrastructure.persistence

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.VitalsCorrection
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.fixtures.newParticipant
import net.ninebolt.ketto.infrastructure.paper.PaperInventorySnapshot
import net.ninebolt.ketto.infrastructure.persistence.fixtures.persistedBackup
import net.ninebolt.ketto.infrastructure.persistence.fixtures.withStore
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.uuid.Uuid

class SqliteBackupStoreTest {

    @TempDir
    lateinit var folder: File

    @Test
    fun `backup round trip and delete by backup id`() = withStore(folder) { store ->
        val backups = SqliteBackupStore(store)
        val p = newParticipant("Alice")
        val ref = BackupRef.new(MatchId.new(), p.id, p.name)
        backups.saveBackups(listOf(persistedBackup(ref, PaperInventorySnapshot(items = listOf(null)))))

        backups.deleteBackup(BackupRef.new(MatchId.new(), p.id, p.name))
        assertEquals(1, backups.pendingRefs().size)

        backups.deleteBackup(ref)
        assertEquals(0, backups.pendingRefs().size)
        assertNull(backups.backupFor(ref))
    }

    @Test
    fun `vitals correction round trip and delete by player`() = withStore(folder) { store ->
        val backups = SqliteBackupStore(store)
        val p = newParticipant("Alice")

        assertNull(backups.vitalsCorrectionFor(p.id))

        backups.saveVitalsCorrection(p.id, VitalsCorrection(health = 30.0, absorption = 6.0))
        assertEquals(VitalsCorrection(health = 30.0, absorption = 6.0), backups.vitalsCorrectionFor(p.id))

        backups.saveVitalsCorrection(p.id, VitalsCorrection(health = 25.0, absorption = 0.0))
        assertEquals(VitalsCorrection(health = 25.0, absorption = 0.0), backups.vitalsCorrectionFor(p.id))

        backups.deleteVitalsCorrection(p.id)
        assertNull(backups.vitalsCorrectionFor(p.id))
    }

    @Test
    fun `backup payload round trips the complete player state`() = withStore(folder) { store ->
        val backups = SqliteBackupStore(store)
        val p = newParticipant("Alice")
        val ref = BackupRef.new(MatchId.new(), p.id, p.name)
        val expected = persistedBackup(ref, PaperInventorySnapshot()).copy(
            flying = true,
            flySpeed = 0.2f,
            walkSpeed = 0.15f,
            health = 13.5,
            absorptionAmount = 6.0,
            foodLevel = 13,
            saturation = 2.5f,
            exhaustion = 1.25f,
            xpLevel = 7,
            xpProgress = 0.4f,
            totalExperience = 123,
            potionEffects = listOf(
                PersistedPotionEffect("minecraft:speed", 300, 1, ambient = true, particles = false, icon = true),
            ),
            capturedAtTick = 456L,
            velocityX = 0.3,
            velocityY = 0.4,
            velocityZ = -0.5,
            fallDistance = 2.5f,
            remainingAir = 123,
            fireTicks = 40,
            freezeTicks = 60,
            arrowsInBody = 2,
            beeStingersInBody = 1,
            selectedSlot = 4,
        )

        backups.saveBackups(listOf(expected))

        assertEquals(expected, backups.backupFor(ref))
    }

    @Test
    fun `same name backups coexist because backup_id is the identity`() = withStore(folder) { store ->
        val backups = SqliteBackupStore(store)
        val first = newParticipant("Alice")
        val second = newParticipant("Alice")
        val match = MatchId.new()
        backups.saveBackups(
            listOf(
                persistedBackup(BackupRef.new(match, first.id, first.name), PaperInventorySnapshot()),
                persistedBackup(BackupRef.new(match, second.id, second.name), PaperInventorySnapshot()),
            ),
        )
        assertEquals(2, backups.pendingRefs().size)
    }

    @Test
    fun `a second backup for the same player replaces the pending row`() = withStore(folder) { store ->
        val backups = SqliteBackupStore(store)
        val p = newParticipant("Alice")
        val first = BackupRef.new(MatchId.new(), p.id, p.name)
        val second = BackupRef.new(MatchId.new(), p.id, p.name)
        backups.saveBackups(listOf(persistedBackup(first, PaperInventorySnapshot())))
        backups.saveBackups(listOf(persistedBackup(second, PaperInventorySnapshot())))

        assertEquals(second, backups.findPending(p.id))
        assertEquals(listOf(second), backups.pendingRefs())
        assertNull(backups.backupFor(first))
    }

    @Test
    fun `codec failure surfaces as PersistenceException`() {
        withStore(folder) { store ->
            store.exec(
                "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
                Uuid.random().toString(),
                Uuid.random().toString(),
                Uuid.random().toString(),
                "Alice",
                "not: [valid",
            )
            val ref = SqliteBackupStore(store).pendingRefs().single()
            assertFailsWith<PersistenceException> { SqliteBackupStore(store).backupFor(ref) }
        }
    }

    @Test
    fun `a payload missing required keys fails the decode`() {
        withStore(folder) { store ->
            store.exec(
                "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
                Uuid.random().toString(),
                Uuid.random().toString(),
                Uuid.random().toString(),
                "Alice",
                "game-mode: SURVIVAL\nhealth: 20.0\n",
            )
            val ref = SqliteBackupStore(store).pendingRefs().single()
            assertFailsWith<PersistenceException> { SqliteBackupStore(store).backupFor(ref) }
        }
    }

    @Test
    fun `pendingRefs skips a row with an unparseable backup id and keeps valid rows`() = withStore(folder) { store ->
        store.exec(
            "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
            "not-a-uuid",
            Uuid.random().toString(),
            Uuid.random().toString(),
            "Alice",
            InventoryPayloadCodec.encode(PaperInventorySnapshot()),
        )
        val backups = SqliteBackupStore(store)
        val p = newParticipant("Bob")
        val ref = BackupRef.new(MatchId.new(), p.id, p.name)
        backups.saveBackups(listOf(persistedBackup(ref, PaperInventorySnapshot())))

        assertEquals(listOf(ref), backups.pendingRefs())
    }

    @Test
    fun `pendingFor surfaces a corrupt row as PersistenceException`() {
        withStore(folder) { store ->
            val playerId = Uuid.random()
            store.exec(
                "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
                Uuid.random().toString(),
                "bad",
                playerId.toString(),
                "Alice",
                InventoryPayloadCodec.encode(PaperInventorySnapshot()),
            )
            assertFailsWith<PersistenceException> { SqliteBackupStore(store).findPending(playerId) }
        }
    }

    @Test
    fun `backup rows with an unparseable player uuid are skipped`() = withStore(folder) { store ->
        store.exec(
            "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
            Uuid.random().toString(),
            Uuid.random().toString(),
            "not-a-uuid",
            "Alice",
            InventoryPayloadCodec.encode(PaperInventorySnapshot()),
        )
        assertEquals(0, SqliteBackupStore(store).pendingRefs().size)
    }

    @Test
    fun `inspectBackups classifies valid and unreadable rows without dropping them`() = withStore(folder) { store ->
        val backups = SqliteBackupStore(store)
        val validPlayer = newParticipant("Alice")
        val validRef = BackupRef.new(MatchId.new(), validPlayer.id, validPlayer.name)
        val validBackup = persistedBackup(validRef, PaperInventorySnapshot())
        backups.saveBackups(listOf(validBackup))

        val badPayloadId = Uuid.random()
        val badPayloadPlayerId = Uuid.random()
        store.exec(
            "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
            badPayloadId.toString(),
            Uuid.random().toString(),
            badPayloadPlayerId.toString(),
            "Bob",
            "not: [valid",
        )
        store.exec(
            "INSERT INTO backups(backup_id, match_id, player_uuid, player_name, payload) VALUES (?, ?, ?, ?, ?)",
            "bad-backup-id",
            Uuid.random().toString(),
            "not-a-uuid",
            "Charlie",
            InventoryPayloadCodec.encode(PaperInventorySnapshot()),
        )

        assertEquals(
            listOf(
                InspectedBackup.Decoded(validBackup),
                InspectedBackup.Unreadable(badPayloadId.toString(), badPayloadPlayerId, "Bob"),
                InspectedBackup.Unreadable("bad-backup-id", null, "Charlie"),
            ),
            backups.inspectBackups(),
        )
    }
}
