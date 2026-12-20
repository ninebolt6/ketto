package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.PresentationPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.Color
import org.bukkit.FireworkEffect
import org.bukkit.Location
import org.bukkit.Server
import org.bukkit.Sound
import org.bukkit.entity.EntityType
import org.bukkit.entity.Firework
import org.bukkit.entity.Player
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

class PaperPresentation(
    private val server: Server,
    private val messenger: Messenger,
) : PresentationPort {

    private fun player(id: Uuid): Player? = server.getPlayer(id.toJavaUuid())

    private fun online(ids: List<Uuid>): List<Player> = ids.mapNotNull(::player)

    private fun pling(player: Player, pitch: Float) {
        player.playSound(player.location, Sound.BLOCK_NOTE_BLOCK_PLING, NOTIFICATION_SOUND_VOLUME, pitch)
    }

    private fun announce(ids: List<Uuid>, message: Message, pitch: Float) = online(ids).forEach { p ->
        messenger.send(p, message)
        pling(p, pitch)
    }

    override fun countdownTick(participantIds: List<Uuid>, secondsLeft: Int) = announce(
        participantIds,
        Message.MatchTeleportIn(secondsLeft),
        1f,
    )

    override fun roundCountdownTick(participantIds: List<Uuid>, secondsLeft: Int) = announce(
        participantIds,
        Message.MatchStartIn(secondsLeft),
        1f,
    )

    override fun matchStart(participantIds: List<Uuid>) = announce(participantIds, Message.MatchGameStart, 2f)

    override fun roundStart(participantIds: List<Uuid>) = announce(participantIds, Message.MatchRoundStart, 2f)

    override fun roundWon(participantIds: List<Uuid>, round: Int, winnerName: String) {
        val message = Message.MatchRoundWinner(round, winnerName)
        online(participantIds).forEach { messenger.send(it, message) }
    }

    override fun roundEndSound(position: WorldPosition) {
        val world = server.getWorld(position.world) ?: return
        world.playSound(Location(world, position.x, position.y, position.z), Sound.ENTITY_GENERIC_EXPLODE, 2f, 1f)
    }

    override fun champion(arena: Arena.Id, winnerName: String) {
        messenger.broadcast(server, Message.MatchChampion(arena.name, winnerName))
    }

    override fun matchTimedOutDraw(arena: Arena.Id) {
        messenger.broadcast(server, Message.MatchTimeoutDraw(arena.name))
    }

    override fun matchTimedOutWinner(arena: Arena.Id, winnerName: String) {
        messenger.broadcast(server, Message.MatchTimeoutWinner(arena.name, winnerName))
    }

    override fun championFirework(playerId: Uuid) {
        val player = player(playerId) ?: return
        // Free flight can end against a low ceiling, exploding within lethal range of the winner
        val spawn = player.location.add(0.0, 8.0, 0.0)
        val firework = player.world.spawnEntity(spawn, EntityType.FIREWORK_ROCKET) as? Firework ?: return
        val meta = firework.fireworkMeta
        meta.addEffect(
            FireworkEffect.builder()
                .withColor(Color.RED)
                .withFade(Color.BLUE)
                .with(FireworkEffect.Type.CREEPER)
                .build(),
        )
        firework.fireworkMeta = meta
        firework.detonate()
    }

    override fun challengeExpired(challengerId: Uuid, challengerName: String, targetId: Uuid, targetName: String) {
        player(challengerId)?.let { messenger.send(it, Message.ChallengeExpiredTo(targetName)) }
        player(targetId)?.let { messenger.send(it, Message.ChallengeExpiredFrom(challengerName)) }
    }

    private companion object {
        const val NOTIFICATION_SOUND_VOLUME = 5f
    }
}
