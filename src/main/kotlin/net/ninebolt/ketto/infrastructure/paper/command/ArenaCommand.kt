package net.ninebolt.ketto.infrastructure.paper.command

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import io.papermc.paper.command.brigadier.CommandSourceStack
import io.papermc.paper.command.brigadier.Commands
import net.ninebolt.ketto.application.ArenaAdministrationService
import net.ninebolt.ketto.application.ArenaSetupService
import net.ninebolt.ketto.application.ArenaSignService
import net.ninebolt.ketto.application.LobbyService
import net.ninebolt.ketto.application.MatchParticipationService
import net.ninebolt.ketto.domain.SpawnSlot
import net.ninebolt.ketto.infrastructure.paper.message.Message
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import java.util.function.Predicate

class ArenaCommand(
    private val administration: ArenaAdministrationService,
    setupService: ArenaSetupService,
    participation: MatchParticipationService,
    signService: ArenaSignService,
    lobbyService: LobbyService,
    messenger: Messenger,
) : BrigadierCommand(messenger) {

    private val lobbySet = LobbySetCommand(lobbyService, messenger)
    private val create = ArenaCreateCommand(administration, messenger)
    private val info = ArenaInfoCommand(setupService, participation, messenger)
    private val remove = ArenaRemoveCommand(administration, messenger)
    private val enable = ArenaEnableCommand(administration, setupService, messenger)
    private val disable = ArenaDisableCommand(administration, messenger)
    private val spawnSet = ArenaSpawnSetCommand(administration, messenger)
    private val kitSet = ArenaKitSetCommand(administration, messenger)
    private val signSet = ArenaSignSetCommand(administration, signService, messenger)
    private val signRemove = ArenaSignRemoveCommand(administration, signService, messenger)

    private val adminOnly = Predicate<CommandSourceStack> { it.sender.hasPermission(ADMIN_PERMISSION) }

    fun lobbyNode(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("lobby").requires(adminOnly)
        .executes(send(Message.UsageLobby))
        .then(Commands.literal("set").executes(playerOnly { player, _ -> lobbySet.execute(player) }))

    fun arenaNode(): LiteralArgumentBuilder<CommandSourceStack> = Commands.literal("arena")
        .executes(
            exec { ctx ->
                val usage = if (adminOnly.test(ctx.source)) Message.UsageArenaOps else Message.UsageArena
                messenger.send(ctx.source.sender, usage)
            },
        )
        .then(createNode())
        .then(arenaOpsNode())

    private fun createNode() = Commands.literal("create").requires(adminOnly)
        .executes(send(Message.UsageCreate))
        .then(
            Commands.argument("arena", ArenaNameArgumentType)
                .executes(exec { ctx -> create.execute(ctx.source.sender, ctx.arenaName()) }),
        )

    private fun arenaOpsNode() = Commands.argument("arena", ArenaNameArgumentType)
        .suggests { _, builder ->
            suggestArenaNames(administration.arenaNames(), builder)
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
        .then(spawnNode())
        .then(kitNode())
        .then(signNode())

    private fun spawnNode() = Commands.literal("spawn").requires(adminOnly)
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
                                spawnSet.execute(player, ctx.arenaName(), SpawnSlot.entries[slotIndex])
                            },
                        ),
                ),
        )

    private fun kitNode() = Commands.literal("kit").requires(adminOnly)
        .executes(send(Message.UsageKit))
        .then(
            Commands.literal("set")
                .executes(playerOnly { player, ctx -> kitSet.execute(player, ctx.arenaName()) }),
        )

    private fun signNode() = Commands.literal("sign").requires(adminOnly)
        .executes(send(Message.UsageSign))
        .then(
            Commands.literal("set")
                .executes(playerOnly { player, ctx -> signSet.execute(player, ctx.arenaName()) }),
        )
        .then(
            Commands.literal("remove")
                .executes(exec { ctx -> signRemove.execute(ctx.source.sender, ctx.arenaName()) }),
        )

    private fun suggestSlots(builder: SuggestionsBuilder) = SpawnSlot.entries
        .map { it.number.toString() }
        .filter { it.startsWith(builder.remaining) }
        .forEach(builder::suggest)
}
