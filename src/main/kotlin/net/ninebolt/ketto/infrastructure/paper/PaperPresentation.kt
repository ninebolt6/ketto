package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.PresentationPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaMatch
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.BlockPosition
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.Color
import org.bukkit.FireworkEffect
import org.bukkit.Location
import org.bukkit.Server
import org.bukkit.Sound
import org.bukkit.block.Sign
import org.bukkit.block.sign.Side
import org.bukkit.entity.EntityType
import org.bukkit.entity.Firework
import org.bukkit.entity.Player
import org.bukkit.scoreboard.Criteria
import org.bukkit.scoreboard.DisplaySlot
import java.util.logging.Logger
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

class PaperPresentation(
    private val server: Server,
    private val messenger: Messenger,
    private val logger: Logger,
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

    override fun updateScoreboard(match: ArenaMatch) {
        val manager = server.scoreboardManager
        val board = manager.newScoreboard
        val objective = board.registerNewObjective(
            "ketto",
            Criteria.DUMMY,
            messenger.render(Message.ScoreboardTitle(match.arenaId.name)),
        )
        objective.displaySlot = DisplaySlot.SIDEBAR
        match.participants.forEach { (id, name) ->
            val score = objective.getScore(name)
            score.customName(messenger.render(Message.ScoreboardEntry(name)))
            score.score = match.winsOf(id)
            player(id)?.scoreboard = board
        }
    }

    override fun clearScoreboard(playerId: Uuid) {
        player(playerId)?.scoreboard = server.scoreboardManager.mainScoreboard
    }

    override fun updateSign(arena: Arena, position: BlockPosition, kind: ArenaState.Kind) {
        val world = server.getWorld(position.world)
        if (world == null) {
            logger.warning("Sign world '${position.world}' for arena ${arena.name} is not loaded")
            return
        }
        val blockState = world.getBlockAt(position.x, position.y, position.z).state
        if (blockState !is Sign) return
        val front = blockState.getSide(Side.FRONT)
        val joinable = arena is Arena.Enabled && kind.isJoinable()
        front.line(0, messenger.render(Message.SignTitle))
        front.line(1, messenger.render(Message.SignArena(arena.name)))
        front.line(2, messenger.render(if (joinable) Message.SignJoin else Message.SignCannotJoin))
        val state = if (arena is Arena.Enabled) Message.StateDisplay(kind) else Message.StateDisabled
        front.line(STATE_LINE_INDEX, messenger.render(state))
        blockState.update()
    }

    override fun challengeExpired(challengerId: Uuid, challengerName: String, targetId: Uuid, targetName: String) {
        player(challengerId)?.let { messenger.send(it, Message.ChallengeExpiredTo(targetName)) }
        player(targetId)?.let { messenger.send(it, Message.ChallengeExpiredFrom(challengerName)) }
    }

    private companion object {
        const val NOTIFICATION_SOUND_VOLUME = 5f
        const val STATE_LINE_INDEX = 3
    }
}
