package net.ninebolt.ketto.application.port

import net.ninebolt.ketto.domain.WorldPosition
import kotlin.uuid.Uuid

interface PlayerPort {
    // also returns disconnecting players, which the adapter registers while processing QuitEvent
    fun findHandle(playerId: Uuid): PlayerHandle?

    // exact-match lookup among online players the viewer can see
    fun findOnline(viewerId: Uuid, name: String): PlayerHandle?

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

    // failures (e.g. an unloaded world) only warn in the adapter
    fun teleport(position: WorldPosition)
}
