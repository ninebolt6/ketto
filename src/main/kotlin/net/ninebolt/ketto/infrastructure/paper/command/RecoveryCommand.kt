package net.ninebolt.ketto.infrastructure.paper.command

import com.mojang.brigadier.suggestion.SuggestionsBuilder
import net.ninebolt.ketto.application.PendingRecoveryOutput
import net.ninebolt.ketto.application.PendingRecoveryService
import net.ninebolt.ketto.application.RecoveryApplyError
import net.ninebolt.ketto.application.RecoveryDiscardError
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

    fun apply(sender: CommandSender, backupId: String) {
        when (val error = pendingRecovery.apply(backupId)) {
            null -> messenger.send(sender, Message.RecoveryApplied(backupId))

            RecoveryApplyError.NotFound -> messenger.send(sender, Message.RecoveryNotFound(backupId))

            RecoveryApplyError.Unavailable -> messenger.send(sender, Message.RecoveryUnavailable)

            RecoveryApplyError.Unreadable -> messenger.send(sender, Message.RecoveryApplyUnreadable(backupId))

            is RecoveryApplyError.Offline ->
                messenger.send(sender, Message.RecoveryApplyOffline(error.playerName, backupId))

            is RecoveryApplyError.Dead ->
                messenger.send(sender, Message.RecoveryApplyDead(error.playerName, backupId))

            RecoveryApplyError.RestoreFailed -> messenger.send(sender, Message.RecoveryApplyFailed(backupId))
        }
    }

    fun discard(sender: CommandSender, backupId: String) {
        when (pendingRecovery.discard(backupId)) {
            null -> messenger.send(sender, Message.RecoveryDiscarded(backupId))
            RecoveryDiscardError.NotFound -> messenger.send(sender, Message.RecoveryNotFound(backupId))
            RecoveryDiscardError.Unavailable -> messenger.send(sender, Message.RecoveryUnavailable)
        }
    }

    fun suggestIds(builder: SuggestionsBuilder) {
        val output = pendingRecovery.inspect()
        if (output !is PendingRecoveryOutput.Listed) return
        output.entries
            .map { it.backupId }
            .filter { it.startsWith(builder.remaining, ignoreCase = true) }
            .forEach { builder.suggest(quotable(it)) }
    }

    // brigadier accepts only [0-9A-Za-z_-.+] unquoted, so corrupt ids with other characters need quoting
    private fun quotable(id: String): String {
        val plain = id.all { it in '0'..'9' || it in 'A'..'Z' || it in 'a'..'z' || it in "_-.+" }
        if (plain) return id
        return "\"" + id.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    }
}
