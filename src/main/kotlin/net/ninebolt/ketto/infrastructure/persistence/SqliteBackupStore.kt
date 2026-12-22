package net.ninebolt.ketto.infrastructure.persistence

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.VitalsCorrection
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.infrastructure.paper.PaperInventorySnapshot
import org.bukkit.GameMode
import java.sql.ResultSet
import java.util.logging.Logger
import kotlin.uuid.Uuid

// match_id is forensic metadata only; the match aggregate has no durable identity to reference
class SqliteBackupStore(
    private val store: SqliteStore,
    private val logger: Logger = Logger.getLogger(SqliteBackupStore::class.java.name),
) {
    private val clockStore = SqliteBackupClockStore(store)

    fun saveBackups(backups: List<PersistedBackup>, clockTick: BackupClockTick? = null) {
        store.atomic {
            backups.forEach { backup ->
                store.exec(
                    "INSERT OR REPLACE INTO backups(backup_id, match_id, player_uuid, player_name, payload) " +
                        "VALUES (?, ?, ?, ?, ?)",
                    backup.ref.backupId.toString(),
                    backup.ref.matchId.value.toString(),
                    backup.ref.playerId.toString(),
                    backup.ref.playerName,
                    BackupPayloadCodec.encode(backup),
                )
            }
            clockTick?.let { clockStore.recordClockTick(it) }
        }
    }

    fun saveVitalsCorrection(playerId: Uuid, correction: VitalsCorrection) {
        store.exec(
            "INSERT OR REPLACE INTO vitals_corrections(player_uuid, health, absorption) VALUES(?, ?, ?)",
            playerId.toString(),
            correction.health,
            correction.absorption,
        )
    }

    fun vitalsCorrectionFor(playerId: Uuid): VitalsCorrection? = store.queryOne(
        "SELECT health, absorption FROM vitals_corrections WHERE player_uuid = ?",
        playerId.toString(),
    ) {
        VitalsCorrection(health = it.getDouble("health"), absorption = it.getDouble("absorption"))
    }

    fun deleteVitalsCorrection(playerId: Uuid) {
        store.exec("DELETE FROM vitals_corrections WHERE player_uuid = ?", playerId.toString())
    }

    fun hasPending(): Boolean = store.queryOne(
        "SELECT 1 AS pending FROM backups LIMIT 1",
    ) { true } == true

    // strict: returning null would let the next match's INSERT OR REPLACE silently overwrite the row and its payload
    fun findPending(playerId: Uuid): BackupRef? = store.queryOne(
        "SELECT backup_id, match_id, player_uuid, player_name FROM backups WHERE player_uuid = ?",
        playerId.toString(),
    ) { toRef(it) }

    // shutdown restore must not be aborted by a single corrupt row
    fun pendingRefs(): List<BackupRef> = store.query(
        "SELECT backup_id, match_id, player_uuid, player_name FROM backups ORDER BY rowid",
    ) { row ->
        try {
            toRef(row)
        } catch (e: IllegalArgumentException) {
            logger.warning(
                "Ignoring unreadable backup row ${row.getString("backup_id")} " +
                    "for ${row.getString("player_name")}: ${e.message}",
            )
            null
        }
    }.filterNotNull()

    fun deleteBackup(ref: BackupRef) {
        store.exec("DELETE FROM backups WHERE backup_id = ?", ref.backupId.toString())
    }

    // keyed on the raw column so unreadable rows (whose id may not be a uuid) can be dropped; the
    // case-insensitive fallback targets legacy rows stored in another case and refuses ambiguity
    fun deleteBackupById(backupId: String): Boolean {
        if (store.exec("DELETE FROM backups WHERE backup_id = ?", backupId) > 0) return true
        val candidates = store.query(
            "SELECT backup_id AS raw_id FROM backups WHERE backup_id COLLATE NOCASE = ?",
            backupId,
        ) { it.getString("raw_id") }
        if (candidates.size != 1) return false
        return store.exec("DELETE FROM backups WHERE backup_id = ?", candidates.single()) > 0
    }

    fun backupFor(ref: BackupRef): PersistedBackup? = store.queryOne(
        "SELECT payload FROM backups WHERE backup_id = ?",
        ref.backupId.toString(),
    ) { row ->
        BackupPayloadCodec.decode(row.getString("payload"), ref)
    }

    fun inspectBackups(): List<InspectedBackup> = store.query(
        "SELECT backup_id, match_id, player_uuid, player_name, payload FROM backups ORDER BY rowid",
    ) { row ->
        inspectRow(row)
    }
}

private fun toRef(row: ResultSet): BackupRef = BackupRef.restored(
    backupId = Uuid.parse(row.getString("backup_id")),
    matchId = MatchId.new(Uuid.parse(row.getString("match_id"))),
    playerId = Uuid.parse(row.getString("player_uuid")),
    playerName = row.getString("player_name"),
)

private fun inspectRow(row: ResultSet): InspectedBackup {
    val rawBackupId = row.getString("backup_id")
    val rawPlayerId = row.getString("player_uuid")
    val playerName = row.getString("player_name")
    val playerId = runCatching { Uuid.parse(rawPlayerId) }.getOrNull()
    val ref = try {
        toRef(row)
    } catch (_: IllegalArgumentException) {
        return InspectedBackup.Unreadable(rawBackupId, playerId, playerName)
    }
    return try {
        InspectedBackup.Decoded(BackupPayloadCodec.decode(row.getString("payload"), ref))
    } catch (_: PersistenceException) {
        InspectedBackup.Unreadable(rawBackupId, ref.playerId, ref.playerName)
    }
}

sealed interface InspectedBackup {
    data class Decoded(val backup: PersistedBackup) : InspectedBackup

    data class Unreadable(
        val backupId: String,
        val playerId: Uuid?,
        val playerName: String,
    ) : InspectedBackup
}

data class PersistedBackup(
    val ref: BackupRef,
    val snapshot: PaperInventorySnapshot,
    val gameMode: GameMode,
    val allowFlight: Boolean,
    val flying: Boolean,
    val flySpeed: Float,
    val walkSpeed: Float,
    val health: Double,
    val absorptionAmount: Double,
    val foodLevel: Int,
    val saturation: Float,
    val exhaustion: Float,
    val xpLevel: Int,
    val xpProgress: Float,
    val totalExperience: Int,
    val potionEffects: List<PersistedPotionEffect>,
    val capturedAtTick: Long,
    val returnPosition: PersistedPosition,
    val velocityX: Double,
    val velocityY: Double,
    val velocityZ: Double,
    val fallDistance: Float,
    val remainingAir: Int,
    val fireTicks: Int,
    val freezeTicks: Int,
    val arrowsInBody: Int,
    val beeStingersInBody: Int,
    val selectedSlot: Int,
)
