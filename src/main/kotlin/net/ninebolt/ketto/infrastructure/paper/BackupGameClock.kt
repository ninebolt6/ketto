package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.Cancellation
import net.ninebolt.ketto.application.port.SchedulerPort
import net.ninebolt.ketto.infrastructure.persistence.BackupClockTick
import net.ninebolt.ketto.infrastructure.persistence.SqliteBackupClockStore
import net.ninebolt.ketto.infrastructure.persistence.SqliteBackupStore

class BackupGameClock(
    private val backupStore: SqliteBackupStore,
    private val clockStore: SqliteBackupClockStore,
    private val gameTimeTicks: () -> Long,
    private val schedulerPort: SchedulerPort,
) {
    private var correctionTicks: Long
    private var lastGameTick: Long
    private var task: Cancellation? = null

    init {
        val currentGameTick = gameTimeTicks()
        val persisted = clockStore.backupClockTick()
        val previousCorrection = persisted?.let { maxOf(0L, it.restoreTick - it.gameTick) } ?: 0L
        val rolledBackTicks = persisted?.let { maxOf(0L, it.gameTick - currentGameTick) } ?: 0L
        correctionTicks = previousCorrection + rolledBackTicks
        lastGameTick = currentGameTick
        if (backupStore.hasPending()) trackPendingBackups()
    }

    fun snapshot(): BackupClockTick {
        val currentGameTick = gameTimeTicks()
        if (currentGameTick < lastGameTick) correctionTicks += lastGameTick - currentGameTick
        lastGameTick = currentGameTick
        return BackupClockTick(gameTick = currentGameTick, restoreTick = currentGameTick + correctionTicks)
    }

    fun trackPendingBackups() {
        if (task != null) return
        task = schedulerPort.repeat(0, 1) { cancellation, _ ->
            clockStore.recordClockTick(snapshot())
            if (!backupStore.hasPending()) {
                task = null
                cancellation.cancel()
            }
        }
    }
}
