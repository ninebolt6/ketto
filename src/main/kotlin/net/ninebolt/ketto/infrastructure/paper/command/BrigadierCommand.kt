package net.ninebolt.ketto.infrastructure.paper.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.entity.Player

const val ADMIN_PERMISSION = "ketto.admin"

open class BrigadierCommand(protected val messenger: Messenger) {

    protected fun CommandContext<CommandSourceStack>.arenaName(): String = StringArgumentType.getString(this, "arena")

    protected fun send(message: Message): Command<CommandSourceStack> = Command { ctx ->
        messenger.send(ctx.source.sender, message)
        Command.SINGLE_SUCCESS
    }

    protected fun exec(
        block: (CommandContext<CommandSourceStack>) -> Unit,
    ): Command<CommandSourceStack> = Command { ctx ->
        block(ctx)
        Command.SINGLE_SUCCESS
    }

    protected fun playerOnly(
        block: (Player, CommandContext<CommandSourceStack>) -> Unit,
    ): Command<CommandSourceStack> = Command { ctx ->
        val sender = ctx.source.sender
        if (sender is Player) block(sender, ctx) else messenger.send(sender, Message.CommandPlayerOnly)
        Command.SINGLE_SUCCESS
    }

    protected fun suggestArenaNames(names: List<String>, builder: SuggestionsBuilder) = names
        .filter { it.startsWith(builder.remaining, ignoreCase = true) }
        .forEach { builder.suggest(quotable(it)) }

    // The parser stops unquoted names at whitespace, so completion must insert quotes to stay replayable
    private fun quotable(name: String): String {
        if (name.none(Char::isWhitespace)) return name
        return buildString {
            append('"')
            name.forEach { c ->
                if (c == '"' || c == '\\') append('\\')
                append(c)
            }
            append('"')
        }
    }
}
