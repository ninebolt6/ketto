package net.ninebolt.ketto.application.fixtures

import net.ninebolt.ketto.application.port.PlayerHandle
import net.ninebolt.ketto.application.port.PlayerPort
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.PlayerMovement
import net.ninebolt.ketto.domain.WorldPosition
import kotlin.uuid.Uuid

class FakePlayers : PlayerPort {
    inner class FakeHandle(
        override val id: Uuid,
        override val name: String,
    ) : PlayerHandle {
        override var online = true
        override var dead = false
        var quitting = false
        var positionValue: WorldPosition = WorldPosition.new("world", 0.0, 64.0, 0.0)
        val teleports = mutableListOf<WorldPosition>()
        val movements = mutableListOf<PlayerMovement>()
        val events = mutableListOf<String>()
        var teleportSucceeds = true
        var potionEffectsCleared = 0
        var onTeleport: (() -> Unit)? = null
        var onRespawn: (() -> Unit)? = null

        fun participant(): Participant = Participant.new(id, name)

        override fun position(): WorldPosition = positionValue
        override fun respawn() {
            if (dead) {
                dead = false
                events += "respawn"
                onRespawn?.invoke()
                postRespawn?.invoke(this)
            }
        }

        override fun prepareForMatch() {
            if (!dead) events += "prepare"
        }

        override fun clearPotionEffects() {
            potionEffectsCleared++
        }

        override fun extinguishFire() {
            if (!dead) events += "extinguish"
        }

        override fun teleport(position: WorldPosition): Boolean {
            teleports += position
            events += "teleport"
            onTeleport?.invoke()
            return teleportSucceeds
        }

        override fun restoreMovement(movement: PlayerMovement) {
            movements += movement
        }
    }

    val players = mutableMapOf<Uuid, FakeHandle>()
    val offlineIds = mutableMapOf<String, Uuid>()
    var postRespawn: ((FakeHandle) -> Unit)? = null

    override fun findHandle(playerId: Uuid): PlayerHandle? = players[playerId]?.takeIf { it.online || it.quitting }

    val hiddenPairs = mutableSetOf<Pair<Uuid, Uuid>>()

    override fun findVisibleOnline(viewerId: Uuid, name: String): PlayerHandle? = players.values.firstOrNull {
        it.name == name && it.online && (viewerId to it.id) !in hiddenPairs
    }

    fun hide(viewer: FakeHandle, target: FakeHandle) {
        hiddenPairs += viewer.id to target.id
    }

    override fun resolveOfflineId(name: String, callback: (Uuid?) -> Unit) {
        callback(offlineIds[name])
    }

    fun add(name: String, id: Uuid = Uuid.random()): FakeHandle = FakeHandle(id, name).also { players[id] = it }

    fun disconnect(handle: FakeHandle) {
        handle.online = false
    }

    fun <R> quittingScope(handle: FakeHandle, block: () -> R): R {
        handle.quitting = true
        try {
            return block()
        } finally {
            handle.quitting = false
        }
    }
}
