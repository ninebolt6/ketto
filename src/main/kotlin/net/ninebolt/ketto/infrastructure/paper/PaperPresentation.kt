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
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

class PaperPresentation(
    private val server: Server,
    private val messenger: Messenger,
) : PresentationPort {

    private val announcer = PaperAnnouncer(server, messenger)

    override fun countdownTick(participantIds: List<Uuid>, secondsLeft: Int) = announcer.announce(
        participantIds,
        Message.MatchTeleportIn(secondsLeft),
        1f,
    )

    override fun countdownCancelled(opponentId: Uuid, leaverName: String, opponentReturnedToWaiting: Boolean) {
        val message = if (opponentReturnedToWaiting) {
            Message.MatchCountdownCancelledWaiting(leaverName)
        } else {
            Message.MatchCountdownCancelled(leaverName)
        }
        announcer.send(opponentId, message)
    }

    override fun countdownAborted(participantIds: List<Uuid>, deadName: String) {
        announcer.send(participantIds, Message.MatchCountdownAborted(deadName))
    }

    override fun roundCountdownTick(participantIds: List<Uuid>, secondsLeft: Int) = announcer.announce(
        participantIds,
        Message.MatchStartIn(secondsLeft),
        1f,
    )

    override fun matchStart(participantIds: List<Uuid>) = announcer.announce(participantIds, Message.MatchGameStart, 2f)

    override fun roundStart(participantIds: List<Uuid>) = announcer.announce(
        participantIds,
        Message.MatchRoundStart,
        2f,
    )

    override fun roundWon(participantIds: List<Uuid>, round: Int, winnerName: String) {
        announcer.send(participantIds, Message.MatchRoundWinner(round, winnerName))
    }

    override fun roundEndSound(position: WorldPosition) {
        val world = server.getWorld(position.world) ?: return
        world.playSound(Location(world, position.x, position.y, position.z), Sound.ENTITY_GENERIC_EXPLODE, 2f, 1f)
    }

    override fun champion(arena: Arena.Id, winnerName: String) {
        messenger.broadcast(server, Message.MatchChampion(arena.name, winnerName))
    }

    override fun championFirework(playerId: Uuid) {
        val player = server.getPlayer(playerId.toJavaUuid()) ?: return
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
        announcer.send(challengerId, Message.ChallengeExpiredTo(targetName))
        announcer.send(targetId, Message.ChallengeExpiredFrom(challengerName))
    }
}
