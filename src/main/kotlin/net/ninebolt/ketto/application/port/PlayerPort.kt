package net.ninebolt.ketto.application.port

import net.ninebolt.ketto.domain.PlayerMovement
import net.ninebolt.ketto.domain.WorldPosition
import kotlin.uuid.Uuid

interface PlayerPort {
    // also returns disconnecting players, which the adapter registers while processing QuitEvent
    fun findHandle(playerId: Uuid): PlayerHandle?

    fun findVisibleOnline(viewerId: Uuid, name: String): PlayerHandle?

    // the callback runs on the main thread, never fires after plugin disable,
    // and must re-check the player is still around
    fun resolveOfflineId(name: String, callback: (Uuid?) -> Unit)
}

interface PlayerHandle {
    val id: Uuid
    val name: String
    val online: Boolean
    val dead: Boolean
    fun position(): WorldPosition
    fun respawn()

    fun prepareForMatch()
    fun clearPotionEffects()
    fun extinguishFire()

    // false means the position could not be applied (e.g. an unloaded world or a cancelled teleport)
    fun teleport(position: WorldPosition): Boolean

    fun restoreMovement(movement: PlayerMovement)
}
