package net.ninebolt.ketto.infrastructure.persistence.fixtures

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.domain.fixtures.arenaId
import net.ninebolt.ketto.infrastructure.paper.PaperInventorySnapshot
import net.ninebolt.ketto.infrastructure.persistence.PersistedBackup
import net.ninebolt.ketto.infrastructure.persistence.PersistedPosition
import net.ninebolt.ketto.infrastructure.persistence.SqliteStore
import org.bukkit.GameMode
import java.io.File
import java.util.logging.Logger

internal fun store(folder: File) = SqliteStore(folder, Logger.getLogger("test"))

internal fun <T> withStore(folder: File, block: (SqliteStore) -> T): T = store(folder).use(block)

internal fun persistedBackup(ref: BackupRef, snapshot: PaperInventorySnapshot): PersistedBackup = PersistedBackup(
    ref = ref,
    snapshot = snapshot,
    gameMode = GameMode.SURVIVAL,
    allowFlight = false,
    flying = false,
    flySpeed = 0.1f,
    walkSpeed = 0.2f,
    health = 20.0,
    absorptionAmount = 0.0,
    foodLevel = 20,
    saturation = 5.0f,
    exhaustion = 0.0f,
    xpLevel = 0,
    xpProgress = 0f,
    totalExperience = 0,
    potionEffects = emptyList(),
    capturedAtTick = 0L,
    returnPosition = PersistedPosition("world", 0.0, 64.0, 0.0, 0f, 0f),
    velocityX = 0.0,
    velocityY = 0.0,
    velocityZ = 0.0,
    fallDistance = 0.0f,
    remainingAir = 300,
    fireTicks = 0,
    freezeTicks = 0,
    arrowsInBody = 0,
    beeStingersInBody = 0,
    selectedSlot = 0,
)

internal fun enabledArena(name: String): Arena = Arena.Enabled.restored(
    arenaId(name),
    WorldPosition.new("world", 1.0, 64.0, 1.0),
    WorldPosition.new("world", 2.0, 64.0, 2.0),
)

internal fun countRows(
    store: SqliteStore,
    table: String,
    where: String = "",
    vararg params: Any?,
): Int = store.queryOne(
    "SELECT COUNT(*) AS c FROM $table $where",
    *params,
) { it.getInt("c") }!!
