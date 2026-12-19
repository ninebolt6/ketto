package net.ninebolt.ketto.application.port

import net.ninebolt.ketto.domain.PlayerMovement
import net.ninebolt.ketto.domain.WorldPosition

data class ReturnState(
    val position: WorldPosition,
    val movement: PlayerMovement,
)
