package net.ninebolt.ketto

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import net.ninebolt.ketto.application.KettoServices
import net.ninebolt.ketto.application.RepositoryPorts
import net.ninebolt.ketto.application.RuntimePorts
import net.ninebolt.ketto.domain.RequiredWins
import net.ninebolt.ketto.infrastructure.paper.ArenaBlockGuardListener
import net.ninebolt.ketto.infrastructure.paper.ArenaEntityGuardListener
import net.ninebolt.ketto.infrastructure.paper.ArenaInventoryGuardListener
import net.ninebolt.ketto.infrastructure.paper.ArenaItemGuardListener
import net.ninebolt.ketto.infrastructure.paper.ArenaMatchListener
import net.ninebolt.ketto.infrastructure.paper.ArenaSignListener
import net.ninebolt.ketto.infrastructure.paper.ArenaTeleportListener
import net.ninebolt.ketto.infrastructure.paper.BackupGameClock
import net.ninebolt.ketto.infrastructure.paper.PaperBackupCodec
import net.ninebolt.ketto.infrastructure.paper.PaperDisplay
import net.ninebolt.ketto.infrastructure.paper.PaperInventoryBackup
import net.ninebolt.ketto.infrastructure.paper.PaperKits
import net.ninebolt.ketto.infrastructure.paper.PaperPlayerLookup
import net.ninebolt.ketto.infrastructure.paper.PaperPlayers
import net.ninebolt.ketto.infrastructure.paper.PaperPresentation
import net.ninebolt.ketto.infrastructure.paper.PaperScheduler
import net.ninebolt.ketto.infrastructure.paper.PaperVitalsSettle
import net.ninebolt.ketto.infrastructure.paper.PaperWorlds
import net.ninebolt.ketto.infrastructure.paper.PluginSettings
import net.ninebolt.ketto.infrastructure.paper.RestrictionLookup
import net.ninebolt.ketto.infrastructure.paper.command.ArenaCommand
import net.ninebolt.ketto.infrastructure.paper.command.KettoCommand
import net.ninebolt.ketto.infrastructure.paper.message.LanguageFiles
import net.ninebolt.ketto.infrastructure.paper.message.Messenger
import net.ninebolt.ketto.infrastructure.persistence.SqliteArenaRepository
import net.ninebolt.ketto.infrastructure.persistence.SqliteArenaSignRepository
import net.ninebolt.ketto.infrastructure.persistence.SqliteBackupClockStore
import net.ninebolt.ketto.infrastructure.persistence.SqliteBackupStore
import net.ninebolt.ketto.infrastructure.persistence.SqliteKitStore
import net.ninebolt.ketto.infrastructure.persistence.SqliteLobbyRepository
import net.ninebolt.ketto.infrastructure.persistence.SqlitePlayerStatsRepository
import net.ninebolt.ketto.infrastructure.persistence.SqliteStore
import org.bukkit.plugin.java.JavaPlugin

// open is required because MockBukkit generates a proxy subclass at load time
open class KettoPlugin : JavaPlugin() {

    private lateinit var module: PluginModule

    @Suppress("TooGenericExceptionCaught")
    override fun onEnable() {
        saveDefaultConfig()
        val settings = PluginSettings.load(config, logger)

        LanguageFiles.syncBundled(dataFolder, logger) { saveResource(it, false) }
        val messenger = Messenger.load(
            messagesDir = LanguageFiles.dir(dataFolder),
            serverLang = settings.serverLanguage,
            playerLanguage = settings.playerLanguage,
            logger = logger,
        )

        // the store is created outside the module so it can be closed if wiring fails midway
        val store = SqliteStore(dataFolder, logger)
        try {
            module = PluginModule(this, store, settings.requiredWins, settings.challengeTimeoutSeconds, messenger)
            module.registerCommands()
            module.registerListeners()
        } catch (e: Throwable) {
            val _ = runCatching { store.close() }
            throw e
        }
    }

    override fun onDisable() {
        if (::module.isInitialized) {
            try {
                module.lifecycle.shutdown()
            } finally {
                module.store.close()
            }
        }
    }
}

private class PluginModule(
    private val plugin: KettoPlugin,
    val store: SqliteStore,
    requiredWins: RequiredWins,
    challengeTimeoutSeconds: Long,
    private val messenger: Messenger,
) {
    private val arenaRepository = SqliteArenaRepository(store, plugin.logger)
    private val lobbyRepository = SqliteLobbyRepository(store)
    private val signRepository = SqliteArenaSignRepository(store, plugin.logger)
    private val statsRepository = SqlitePlayerStatsRepository(store)

    private val lookup = PaperPlayerLookup(plugin.server)
    private val players = PaperPlayers(lookup = lookup, server = plugin.server, plugin = plugin, logger = plugin.logger)
    private val scheduler = PaperScheduler(plugin)
    private val equipmentBackupStore = SqliteBackupStore(store, plugin.logger)
    private val backupClock = BackupGameClock(
        equipmentBackupStore,
        SqliteBackupClockStore(store),
        { plugin.server.worlds.first().gameTime },
        scheduler,
    )
    private val vitalsSettle = PaperVitalsSettle(
        backupStore = equipmentBackupStore,
        lookup = lookup,
        runNextTick = { task ->
            // Paper rejects new tasks once the plugin is disabled
            if (plugin.isEnabled) {
                plugin.server.scheduler.runTaskLater(plugin, Runnable { task() }, 1)
            }
        },
    )
    private val equipmentBackup = PaperInventoryBackup(
        backupStore = equipmentBackupStore,
        backupClock = backupClock,
        codec = PaperBackupCodec(
            backupStore = equipmentBackupStore,
            lookup = lookup,
            vitalsSettle = vitalsSettle,
            backupClock = backupClock,
        ),
        vitalsSettle = vitalsSettle,
    )
    private val equipmentKits = PaperKits(
        kitStore = SqliteKitStore(store),
        lookup = lookup,
        server = plugin.server,
    )
    private val presentation = PaperPresentation(server = plugin.server, messenger = messenger)
    private val display = PaperDisplay(server = plugin.server, messenger = messenger, logger = plugin.logger)

    private val services = KettoServices(
        requiredWins = requiredWins,
        challengeTimeoutSeconds = challengeTimeoutSeconds,
        repositories = RepositoryPorts(
            arena = arenaRepository,
            sign = signRepository,
            lobby = lobbyRepository,
            stats = statsRepository,
        ),
        runtime = RuntimePorts(
            backup = equipmentBackup,
            kit = equipmentKits,
            player = players,
            world = PaperWorlds(plugin.server),
            scheduler = scheduler,
            presentation = presentation,
            display = display,
        ),
        logger = plugin.logger,
    )
    val lifecycle = services.lifecycle

    init {
        lifecycle.load()
    }

    fun registerCommands() {
        val arenaCommand = ArenaCommand(
            administration = services.administration,
            setupService = services.setupService,
            participation = services.participation,
            signService = services.signService,
            lobbyService = services.lobbyService,
            messenger = messenger,
        )
        val commands = KettoCommand(
            services = services,
            arenaCommand = arenaCommand,
            messenger = messenger,
        )
        plugin.lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
            event.registrar().register(commands.node(), "ketto arena command")
        }
    }

    fun registerListeners() {
        val manager = plugin.server.pluginManager
        val restrictions = RestrictionLookup(services.participation, services.recovery)
        manager.registerEvents(
            ArenaMatchListener(
                services.participation,
                services.release,
                services.challenges,
                lookup,
                messenger,
                restrictions,
            ),
            plugin,
        )
        manager.registerEvents(ArenaBlockGuardListener(restrictions), plugin)
        manager.registerEvents(ArenaEntityGuardListener(services.participation, restrictions), plugin)
        manager.registerEvents(ArenaInventoryGuardListener(restrictions), plugin)
        manager.registerEvents(ArenaItemGuardListener(restrictions), plugin)
        manager.registerEvents(ArenaTeleportListener(restrictions, lookup), plugin)
        manager.registerEvents(
            ArenaSignListener(services.participation, services.signService, services.challenges, messenger),
            plugin,
        )
    }
}
