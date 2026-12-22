package net.ninebolt.ketto.infrastructure.persistence

class SqliteBackupClockStore(private val store: SqliteStore) {

    fun recordClockTick(clockTick: BackupClockTick) {
        store.exec(
            "INSERT INTO backup_clock(id, game_tick, restore_tick) VALUES(1, ?, ?) " +
                "ON CONFLICT(id) DO UPDATE SET " +
                "game_tick = excluded.game_tick, restore_tick = MAX(restore_tick, excluded.restore_tick)",
            clockTick.gameTick,
            clockTick.restoreTick,
        )
    }

    fun backupClockTick(): BackupClockTick? = store.queryOne(
        "SELECT game_tick, restore_tick FROM backup_clock WHERE id = 1",
    ) {
        BackupClockTick(gameTick = it.getLong("game_tick"), restoreTick = it.getLong("restore_tick"))
    }
}
