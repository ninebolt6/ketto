package net.ninebolt.ketto.infrastructure.persistence

data class PersistedPosition(
    val world: String,
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float,
    val pitch: Float,
)
