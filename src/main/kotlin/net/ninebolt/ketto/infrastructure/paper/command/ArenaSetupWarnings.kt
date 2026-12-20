package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.application.ArenaSetupStatus
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.command.CommandSender

internal fun Messenger.sendSetupWarnings(sender: CommandSender, status: ArenaSetupStatus) {
    val name = status.arenaId.name
    val arg = quoteArenaName(name)
    if (status.missingSpawns.isNotEmpty()) {
        send(sender, Message.ArenaSetupMissingSpawns(name, arg, status.missingSpawns))
    }
    if (!status.hasKit) {
        send(sender, Message.ArenaSetupMissingKit(name, arg))
    }
    if (!status.hasLobby) {
        send(sender, Message.ArenaSetupMissingLobby)
    }
    if (!status.hasSign) {
        send(sender, Message.ArenaSetupMissingSign(name, arg))
    }
}
