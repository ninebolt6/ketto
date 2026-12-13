package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.application.AcceptOutput
import net.ninebolt.ketto.application.ChallengeService
import net.ninebolt.ketto.application.JoinPairError
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.entity.Player
import kotlin.uuid.toJavaUuid
import kotlin.uuid.toKotlinUuid

internal class AcceptCommand(
    private val challenges: ChallengeService,
    private val messenger: Messenger,
) {

    fun execute(player: Player) {
        when (val output = challenges.accept(player.uniqueId.toKotlinUuid(), player.name)) {
            is AcceptOutput.Started -> {
                messenger.send(player, Message.ChallengeAcceptedOf(output.challengerName))
                messenger.send(player, Message.MatchJoined(output.arenaName))
                player.server.getPlayer(output.challengerId.toJavaUuid())?.let {
                    messenger.send(it, Message.ChallengeAcceptedBy(output.targetName))
                    messenger.send(it, Message.MatchJoined(output.arenaName))
                }
            }

            is AcceptOutput.Failed ->
                when (output.cause) {
                    JoinPairError.AlreadyJoined -> messenger.send(player, Message.MatchAlreadyJoined)
                    JoinPairError.NotFound -> messenger.send(player, Message.ArenaNotFound)
                    JoinPairError.NotEnabled -> messenger.send(player, Message.ArenaNotEnabled)
                    JoinPairError.RestorePending -> messenger.send(player, Message.MatchRestorePending)
                    JoinPairError.Busy -> messenger.send(player, Message.ChallengeArenaBusy)
                }

            AcceptOutput.NoChallenge -> messenger.send(player, Message.ChallengeNone)
        }
    }
}
