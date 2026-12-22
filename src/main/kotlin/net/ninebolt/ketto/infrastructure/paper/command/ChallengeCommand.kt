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

    fun execute(player: Player, targetName: String, arenaName: String?, wins: Int?) {
        val output = challenges.challenge(
            player.uniqueId.toKotlinUuid(),
            player.name,
            targetName,
            arenaName,
            wins,
        )
        if (output is ChallengeOutput.Sent) {
            sendChallenge(player, output)
            return
        }
        messenger.send(player, rejectionMessages.getValue(output))
    }

    private fun sendChallenge(player: Player, output: ChallengeOutput.Sent) {
        messenger.send(player, Message.ChallengeSent(output.targetName, output.arenaName, output.expirySeconds))
        player.server.getPlayerExact(output.targetName)?.let {
            messenger.send(
                it,
                Message.ChallengeReceived(
                    player.name,
                    output.arenaName,
                    output.requiredWins,
                    output.hasKit,
                    output.expirySeconds,
                ),
            )
        }
    }

    private companion object {
        val rejectionMessages: Map<ChallengeOutput, Message> = mapOf(
            ChallengeOutput.ChallengerInMatch to Message.MatchAlreadyJoined,
            ChallengeOutput.InvalidWins to Message.ChallengeInvalidWins,
            ChallengeOutput.TargetNotOnline to Message.ChallengeTargetOffline,
            ChallengeOutput.SelfChallenge to Message.ChallengeSelf,
            ChallengeOutput.TargetInMatch to Message.ChallengeTargetInMatch,
            ChallengeOutput.TargetAlreadyChallenged to Message.ChallengeTargetAlreadyChallenged,
            ChallengeOutput.ChallengerAlreadyPending to Message.ChallengeAlreadyPending,
            ChallengeOutput.ArenaNotFound to Message.ArenaNotFound,
            ChallengeOutput.ArenaNotEnabled to Message.ArenaNotEnabled,
            ChallengeOutput.ArenaBusy to Message.ChallengeArenaBusy,
            ChallengeOutput.ArenaUnspecified to Message.ChallengeArenaUnspecified,
            ChallengeOutput.NoArenaAvailable to Message.ChallengeNoArena,
        )
    }
}
