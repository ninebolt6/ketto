package net.ninebolt.ketto.infrastructure.persistence

data class BackupClockTick(
    val gameTick: Long,
    val restoreTick: Long,
)
