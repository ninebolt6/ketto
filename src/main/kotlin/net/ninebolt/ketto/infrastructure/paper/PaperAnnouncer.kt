package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.Server
import org.bukkit.Sound
import org.bukkit.entity.Player
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

internal class PaperAnnouncer(
    private val server: Server,
    private val messenger: Messenger,
) {
    fun announce(ids: List<Uuid>, message: Message, pitch: Float) = online(ids).forEach { player ->
        messenger.send(player, message)
        pling(player, pitch)
    }

    fun send(ids: List<Uuid>, message: Message) = online(ids).forEach { player ->
        messenger.send(player, message)
    }

    fun send(id: Uuid, message: Message) {
        player(id)?.let { messenger.send(it, message) }
    }

    private fun player(id: Uuid): Player? = server.getPlayer(id.toJavaUuid())

    private fun online(ids: List<Uuid>): List<Player> = ids.mapNotNull(::player)

    private fun pling(player: Player, pitch: Float) {
        player.playSound(player.location, Sound.BLOCK_NOTE_BLOCK_PLING, NOTIFICATION_SOUND_VOLUME, pitch)
    }

    private companion object {
        const val NOTIFICATION_SOUND_VOLUME = 5f
    }
}
