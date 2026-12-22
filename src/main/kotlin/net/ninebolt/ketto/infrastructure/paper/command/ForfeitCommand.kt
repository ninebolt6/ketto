package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.application.ForfeitError
import net.ninebolt.ketto.application.MatchParticipationService
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.entity.Player
import kotlin.uuid.toKotlinUuid

internal class ForfeitCommand(
    private val participation: MatchParticipationService,
    private val messenger: Messenger,
) {

    fun execute(player: Player) {
        when (participation.forfeit(player.uniqueId.toKotlinUuid())) {
            null -> messenger.send(player, Message.MatchForfeited)
            ForfeitError.NotJoined -> messenger.send(player, Message.MatchNotJoined)
            ForfeitError.NotInMatch -> messenger.send(player, Message.MatchNotInGame)
        }
    }
}
