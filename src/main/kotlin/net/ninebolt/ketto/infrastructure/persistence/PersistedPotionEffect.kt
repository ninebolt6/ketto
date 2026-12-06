package net.ninebolt.ketto.infrastructure.persistence

data class PersistedPotionEffect(
    val type: String,
    val durationTicks: Int,
    val amplifier: Int,
    val ambient: Boolean,
    val particles: Boolean,
    val icon: Boolean,
)
