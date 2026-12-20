package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.application.PendingRecoveryOutput
import net.ninebolt.ketto.application.PendingRecoveryService
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.command.CommandSender

class RecoveryCommand(
    private val pendingRecovery: PendingRecoveryService,
    private val messenger: Messenger,
) {
    fun list(sender: CommandSender) {
        when (val output = pendingRecovery.inspect()) {
            PendingRecoveryOutput.Unavailable -> messenger.send(sender, Message.RecoveryUnavailable)

            is PendingRecoveryOutput.Listed -> {
                if (output.entries.isEmpty()) {
                    messenger.send(sender, Message.RecoveryNone)
                    return
                }
                messenger.send(sender, Message.RecoveryHeader(output.entries.size))
                output.entries.forEach { entry ->
                    messenger.send(
                        sender,
                        Message.RecoveryEntry(entry.playerName, entry.status, entry.backupId),
                    )
                }
            }
        }
    }
}
