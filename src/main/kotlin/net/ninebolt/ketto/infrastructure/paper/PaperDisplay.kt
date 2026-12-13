package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.DisplayPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaMatch
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.BlockPosition
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.Server
import org.bukkit.block.Sign
import org.bukkit.block.sign.Side
import org.bukkit.scoreboard.Criteria
import org.bukkit.scoreboard.DisplaySlot
import java.util.logging.Logger
import kotlin.uuid.Uuid
import kotlin.uuid.toJavaUuid

class PaperDisplay(
    private val server: Server,
    private val messenger: Messenger,
    private val logger: Logger,
) : DisplayPort {

    private fun player(id: Uuid) = server.getPlayer(id.toJavaUuid())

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

    private companion object {
        const val STATE_LINE_INDEX = 3
    }
}
