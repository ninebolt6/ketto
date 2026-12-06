package net.ninebolt.ketto.infrastructure.paper.command

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import com.mojang.brigadier.tree.LiteralCommandNode
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import net.ninebolt.ketto.application.ArenaAdministrationService
import net.ninebolt.ketto.application.ArenaSignService
import net.ninebolt.ketto.application.ChallengeService
import net.ninebolt.ketto.application.LobbyService
import net.ninebolt.ketto.application.MatchParticipationService
import net.ninebolt.ketto.application.PlayerStatsService
import net.ninebolt.ketto.domain.SpawnSlot
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import org.bukkit.entity.Player
import java.util.function.Predicate

internal const val ADMIN_PERMISSION = "ketto.admin"

class KettoCommand(
    participation: MatchParticipationService,
    private val administration: ArenaAdministrationService,
    statsService: PlayerStatsService,
    signService: ArenaSignService,
    lobbyService: LobbyService,
    challenges: ChallengeService,
    challengeTimeoutSeconds: Long,
    private val messenger: Messenger,
) {

    private val stats = StatsCommand(statsService, messenger)
    private val leave = LeaveCommand(participation, messenger)
    private val challenge = ChallengeCommand(challenges, challengeTimeoutSeconds, messenger)
    private val accept = AcceptCommand(challenges, messenger)
    private val deny = DenyCommand(challenges, messenger)
    private val lobbySet = LobbySetCommand(lobbyService, messenger)
    private val create = ArenaCreateCommand(administration, messenger)
    private val info = ArenaInfoCommand(participation, messenger)
    private val remove = ArenaRemoveCommand(administration, messenger)
    private val enable = ArenaEnableCommand(administration, messenger)
    private val disable = ArenaDisableCommand(administration, messenger)
    private val spawnSet = ArenaSpawnSetCommand(administration, messenger)
    private val kitSet = ArenaKitSetCommand(administration, messenger)
    private val signSet = ArenaSignSetCommand(administration, signService, messenger)
    private val signRemove = ArenaSignRemoveCommand(administration, signService, messenger)

    private val adminOnly = Predicate<CommandSourceStack> { it.sender.hasPermission(ADMIN_PERMISSION) }

    fun node(): LiteralCommandNode<CommandSourceStack> = Commands.literal("ketto")
        .executes(send(Message.UsageRoot))
        .then(
            Commands.literal("stats")
                .executes(playerOnly { player, _ -> stats.execute(player, null) })
                .then(
                    Commands.argument("player", StringArgumentType.word())
                        .executes(
                            playerOnly { player, ctx ->
                                stats.execute(player, StringArgumentType.getString(ctx, "player"))
                            },
                        ),
                ),
        )
        .then(Commands.literal("leave").executes(playerOnly { player, _ -> leave.execute(player) }))
        .then(
            Commands.literal("challenge")
                .executes(send(Message.UsageChallenge))
                .then(
                    Commands.argument("player", StringArgumentType.word())
                        .suggests { ctx, builder ->
                            suggestOnlinePlayers(ctx, builder)
                            builder.buildFuture()
                        }
                        .executes(playerOnly { player, ctx -> challenge.execute(player, StringArgumentType.getString(ctx, "player"), null) })
                        .then(
                            Commands.argument("arena", ArenaNameArgumentType)
                                .suggests { _, builder ->
                                    suggestArenaNames(builder)
                                    builder.buildFuture()
                                }
                                .executes(
                                    playerOnly { player, ctx ->
                                        challenge.execute(player, StringArgumentType.getString(ctx, "player"), ctx.arenaName())
                                    },
                                ),
                        ),
                ),
        )
        .then(Commands.literal("accept").executes(playerOnly { player, _ -> accept.execute(player) }))
        .then(Commands.literal("deny").executes(playerOnly { player, _ -> deny.execute(player) }))
        .then(
            Commands.literal("lobby").requires(adminOnly)
                .executes(send(Message.UsageLobby))
                .then(Commands.literal("set").executes(playerOnly { player, _ -> lobbySet.execute(player) })),
        )
        .then(arenaNode())
        .build()

    private fun arenaNode() = Commands.literal("arena")
        .executes(
            exec { ctx ->
                val usage = if (adminOnly.test(ctx.source)) Message.UsageArenaOps else Message.UsageArena
                messenger.send(ctx.source.sender, usage)
            },
        )
        .then(
            Commands.literal("create").requires(adminOnly)
                .executes(send(Message.UsageCreate))
                .then(
                    Commands.argument("arena", ArenaNameArgumentType)
                        .executes(exec { ctx -> create.execute(ctx.source.sender, ctx.arenaName()) }),
                ),
        )
        .then(
            Commands.argument("arena", ArenaNameArgumentType)
                .suggests { _, builder ->
                    suggestArenaNames(builder)
                    builder.buildFuture()
                }
                .executes(exec { ctx -> info.execute(ctx.source.sender, ctx.arenaName()) })
                .then(
                    Commands.literal("remove").requires(adminOnly)
                        .executes(exec { ctx -> remove.execute(ctx.source.sender, ctx.arenaName()) }),
                )
                .then(
                    Commands.literal("enable").requires(adminOnly)
                        .executes(exec { ctx -> enable.execute(ctx.source.sender, ctx.arenaName()) }),
                )
                .then(
                    Commands.literal("disable").requires(adminOnly)
                        .executes(exec { ctx -> disable.execute(ctx.source.sender, ctx.arenaName()) }),
                )
                .then(
                    Commands.literal("spawn").requires(adminOnly)
                        .executes(send(Message.UsageSpawn))
                        .then(
                            Commands.literal("set")
                                .executes(send(Message.UsageSpawn))
                                .then(
                                    Commands.argument("slot", IntegerArgumentType.integer(1, SpawnSlot.entries.size))
                                        .suggests { _, builder ->
                                            suggestSlots(builder)
                                            builder.buildFuture()
                                        }
                                        .executes(
                                            playerOnly { player, ctx ->
                                                val slotIndex = IntegerArgumentType.getInteger(ctx, "slot") - 1
                                                val slot = SpawnSlot.entries[slotIndex]
                                                spawnSet.execute(player, ctx.arenaName(), slot)
                                            },
                                        ),
                                ),
                        ),
                )
                .then(
                    Commands.literal("kit").requires(adminOnly)
                        .executes(send(Message.UsageKit))
                        .then(
                            Commands.literal("set")
                                .executes(playerOnly { player, ctx -> kitSet.execute(player, ctx.arenaName()) }),
                        ),
                )
                .then(
                    Commands.literal("sign").requires(adminOnly)
                        .executes(send(Message.UsageSign))
                        .then(
                            Commands.literal("set")
                                .executes(playerOnly { player, ctx -> signSet.execute(player, ctx.arenaName()) }),
                        )
                        .then(
                            Commands.literal("remove")
                                .executes(exec { ctx -> signRemove.execute(ctx.source.sender, ctx.arenaName()) }),
                        ),
                ),
        )

    private fun CommandContext<CommandSourceStack>.arenaName(): String = StringArgumentType.getString(this, "arena")

    private fun send(message: Message): Command<CommandSourceStack> = Command { ctx ->
        messenger.send(ctx.source.sender, message)
        Command.SINGLE_SUCCESS
    }

    private fun exec(
        block: (CommandContext<CommandSourceStack>) -> Unit,
    ): Command<CommandSourceStack> = Command { ctx ->
        block(ctx)
        Command.SINGLE_SUCCESS
    }

    private fun playerOnly(
        block: (Player, CommandContext<CommandSourceStack>) -> Unit,
    ): Command<CommandSourceStack> = Command { ctx ->
        val sender = ctx.source.sender
        if (sender is Player) block(sender, ctx) else messenger.send(sender, Message.CommandPlayerOnly)
        Command.SINGLE_SUCCESS
    }

    private fun suggestArenaNames(builder: SuggestionsBuilder) = administration.arenaNames()
        .filter { it.startsWith(builder.remaining, ignoreCase = true) }
        .forEach { builder.suggest(quotable(it)) }

    // The parser stops unquoted names at whitespace, so completion must insert quotes to stay replayable
    private fun quotable(name: String): String = if (name.any(Char::isWhitespace)) "\"${name.replace("\\", "\\\\").replace("\"", "\\\"")}\"" else name

    private fun suggestOnlinePlayers(ctx: CommandContext<CommandSourceStack>, builder: SuggestionsBuilder) {
        val sender = ctx.source.sender
        sender.server.onlinePlayers
            .filter { sender !is Player || sender.canSee(it) }
            .map { it.name }
            .filter { it != sender.name }
            .filter { it.startsWith(builder.remaining, ignoreCase = true) }
            .forEach(builder::suggest)
    }

    private fun suggestSlots(builder: SuggestionsBuilder) = SpawnSlot.entries
        .map { it.number.toString() }
        .filter { it.startsWith(builder.remaining) }
        .forEach(builder::suggest)
}
