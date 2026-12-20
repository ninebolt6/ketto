package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.application.ArenaSetupService
import net.ninebolt.ketto.application.MatchParticipationService
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.command.CommandSender

internal class ArenaInfoCommand(
    private val setupService: ArenaSetupService,
    private val participation: MatchParticipationService,
    private val messenger: Messenger,
) {

    fun execute(sender: CommandSender, arenaName: String) {
        val status = setupService.findSetupStatus(arenaName)
        val match = participation.findMatchIn(arenaName)
        if (status == null || match == null) {
            messenger.send(sender, Message.ArenaNotFound)
            return
        }
        messenger.send(sender, Message.ArenaInfoHeader(status.arenaId.name))
        val state = if (status.enabled) {
            Message.ArenaInfoState(match.state.kind)
        } else {
            Message.ArenaInfoState(Message.StateDisabled)
        }
        messenger.send(sender, state)
        match.matchup()?.let { (p1, p2) ->
            messenger.send(sender, Message.ArenaInfoVersus(p1.name, p2.name))
            messenger.send(sender, Message.ArenaInfoWinCount(match.winsOf(p1.id), match.winsOf(p2.id)))
        }
        if (sender.hasPermission(ADMIN_PERMISSION)) {
            messenger.sendSetupWarnings(sender, status)
        }
    }
}
