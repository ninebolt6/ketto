package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.application.CancelOutput
import net.ninebolt.ketto.application.ChallengeService
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.entity.Player
import kotlin.uuid.toJavaUuid
import kotlin.uuid.toKotlinUuid

internal class CancelCommand(
    private val challenges: ChallengeService,
    private val messenger: Messenger,
) {

    fun execute(player: Player) {
        when (val output = challenges.cancel(player.uniqueId.toKotlinUuid())) {
            is CancelOutput.Cancelled -> {
                messenger.send(player, Message.ChallengeCancelledTo(output.targetName))
                player.server.getPlayer(output.targetId.toJavaUuid())?.let {
                    messenger.send(it, Message.ChallengeCancelledBy(player.name))
                }
            }

            CancelOutput.NoChallenge -> messenger.send(player, Message.ChallengeNone)
        }
    }
}
