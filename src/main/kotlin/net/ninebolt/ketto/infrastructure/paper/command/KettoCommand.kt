package net.ninebolt.ketto.infrastructure.paper.command

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import com.mojang.brigadier.tree.LiteralCommandNode
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import net.ninebolt.ketto.application.KettoServices
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.entity.Player

class KettoCommand(
    private val services: KettoServices,
    private val arenaCommand: ArenaCommand,
    messenger: Messenger,
) : BrigadierCommand(messenger) {

    private val stats = StatsCommand(services.statsService, messenger)
    private val leave = LeaveCommand(services.participation, messenger)
    private val challenge = ChallengeCommand(services.challenges, messenger)
    private val accept = AcceptCommand(services.challenges, messenger)
    private val deny = DenyCommand(services.challenges, messenger)
    private val cancel = CancelCommand(services.challenges, messenger)
    private val recovery = RecoveryCommand(services.pendingRecovery, messenger)

    fun node(): LiteralCommandNode<CommandSourceStack> = Commands.literal("ketto")
        .executes(send(Message.UsageRoot))
        .then(statsNode())
        .then(Commands.literal("leave").executes(playerOnly { player, _ -> leave.execute(player) }))
        .then(challengeNode())
        .then(Commands.literal("accept").executes(playerOnly { player, _ -> accept.execute(player) }))
        .then(Commands.literal("deny").executes(playerOnly { player, _ -> deny.execute(player) }))
        .then(Commands.literal("cancel").executes(playerOnly { player, _ -> cancel.execute(player) }))
        .then(recoveryNode())
        .then(arenaCommand.lobbyNode())
        .then(arenaCommand.arenaNode())
        .build()

    private fun recoveryNode() = Commands.literal("recovery").requires(adminOnly)
        .executes(send(Message.UsageRecovery))
        .then(Commands.literal("list").executes(exec { ctx -> recovery.list(ctx.source.sender) }))
        .then(recoveryOpNode("apply") { ctx, id -> recovery.apply(ctx.source.sender, id) })
        .then(recoveryOpNode("discard") { ctx, id -> recovery.discard(ctx.source.sender, id) })

    private fun recoveryOpNode(
        name: String,
        run: (CommandContext<CommandSourceStack>, String) -> Unit,
    ) = Commands.literal(name)
        .then(
            Commands.argument("backupId", StringArgumentType.string())
                .suggests { _, builder ->
                    recovery.suggestIds(builder)
                    builder.buildFuture()
                }
                .executes(exec { ctx -> run(ctx, StringArgumentType.getString(ctx, "backupId")) }),
        )

    private fun statsNode() = Commands.literal("stats")
        .executes(playerOnly { player, _ -> stats.execute(player, null) })
        .then(
            Commands.argument("player", StringArgumentType.word())
                .executes(
                    playerOnly { player, ctx ->
                        stats.execute(player, StringArgumentType.getString(ctx, "player"))
                    },
                ),
        )

    private fun challengeNode() = Commands.literal("challenge")
        .executes(send(Message.UsageChallenge))
        .then(
            Commands.argument("player", StringArgumentType.word())
                .suggests { ctx, builder ->
                    suggestOnlinePlayers(ctx, builder)
                    builder.buildFuture()
                }
                .executes(
                    playerOnly { player, ctx ->
                        challenge.execute(player, StringArgumentType.getString(ctx, "player"), null, null)
                    },
                )
                .then(
                    Commands.argument("arena", ArenaNameArgumentType)
                        .suggests { _, builder ->
                            suggestArenaNames(services.administration.arenaNames(), builder)
                            builder.buildFuture()
                        }
                        .executes(
                            playerOnly { player, ctx ->
                                challenge.execute(
                                    player,
                                    StringArgumentType.getString(ctx, "player"),
                                    ctx.arenaName(),
                                    null,
                                )
                            },
                        )
                        .then(
                            Commands.argument("wins", IntegerArgumentType.integer())
                                .executes(
                                    playerOnly { player, ctx ->
                                        challenge.execute(
                                            player,
                                            StringArgumentType.getString(ctx, "player"),
                                            ctx.arenaName(),
                                            IntegerArgumentType.getInteger(ctx, "wins"),
                                        )
                                    },
                                ),
                        ),
                ),
        )

    private fun suggestOnlinePlayers(ctx: CommandContext<CommandSourceStack>, builder: SuggestionsBuilder) {
        val sender = ctx.source.sender
        sender.server.onlinePlayers
            .filter { sender !is Player || sender.canSee(it) }
            .map { it.name }
            .filter { it != sender.name }
            .filter { it.startsWith(builder.remaining, ignoreCase = true) }
            .forEach(builder::suggest)
    }
}
