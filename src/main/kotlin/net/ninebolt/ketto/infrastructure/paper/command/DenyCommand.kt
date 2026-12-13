package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.application.ChallengeService
import net.ninebolt.ketto.application.DenyOutput
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.entity.Player
import kotlin.uuid.toJavaUuid
import kotlin.uuid.toKotlinUuid

internal class DenyCommand(
    private val challenges: ChallengeService,
    private val messenger: Messenger,
) {

    fun execute(player: Player) {
        when (val output = challenges.deny(player.uniqueId.toKotlinUuid())) {
            is DenyOutput.Denied -> {
                messenger.send(player, Message.ChallengeDeniedOf(output.challengerName))
                player.server.getPlayer(output.challengerId.toJavaUuid())?.let {
                    messenger.send(it, Message.ChallengeDeniedBy(player.name))
                }
            }

            DenyOutput.NoChallenge -> messenger.send(player, Message.ChallengeNone)
        }
    }
}
