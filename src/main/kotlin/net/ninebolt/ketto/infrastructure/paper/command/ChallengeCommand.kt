package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.application.ChallengeOutput
import net.ninebolt.ketto.application.ChallengeService
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.entity.Player
import kotlin.uuid.toKotlinUuid

internal class ChallengeCommand(
    private val challenges: ChallengeService,
    private val messenger: Messenger,
) {

    fun execute(player: Player, targetName: String, arenaName: String?) {
        when (val output = challenges.challenge(player.uniqueId.toKotlinUuid(), player.name, targetName, arenaName)) {
            is ChallengeOutput.Sent -> {
                messenger.send(player, Message.ChallengeSent(output.targetName, output.arenaName, output.expirySeconds))
                player.server.getPlayerExact(output.targetName)?.let {
                    messenger.send(
                        it,
                        Message.ChallengeReceived(
                            player.name,
                            output.arenaName,
                            output.requiredWins,
                            output.expirySeconds,
                        ),
                    )
                }
            }

            ChallengeOutput.ChallengerInMatch -> messenger.send(player, Message.MatchAlreadyJoined)

            ChallengeOutput.TargetNotOnline -> messenger.send(player, Message.ChallengeTargetOffline)

            ChallengeOutput.SelfChallenge -> messenger.send(player, Message.ChallengeSelf)

            ChallengeOutput.TargetInMatch -> messenger.send(player, Message.ChallengeTargetInMatch)

            ChallengeOutput.TargetAlreadyChallenged -> messenger.send(player, Message.ChallengeTargetAlreadyChallenged)

            ChallengeOutput.ChallengerAlreadyPending -> messenger.send(player, Message.ChallengeAlreadyPending)

            ChallengeOutput.ArenaNotFound -> messenger.send(player, Message.ArenaNotFound)

            ChallengeOutput.ArenaNotEnabled -> messenger.send(player, Message.ArenaNotEnabled)

            ChallengeOutput.ArenaBusy -> messenger.send(player, Message.ChallengeArenaBusy)

            ChallengeOutput.ArenaUnspecified -> messenger.send(player, Message.ChallengeArenaUnspecified)

            ChallengeOutput.NoArenaAvailable -> messenger.send(player, Message.ChallengeNoArena)
        }
    }
}
