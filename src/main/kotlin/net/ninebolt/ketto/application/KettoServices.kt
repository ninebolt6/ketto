package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.ArenaRepository
import net.ninebolt.ketto.application.port.ArenaSignRepository
import net.ninebolt.ketto.application.port.DisplayPort
import net.ninebolt.ketto.application.port.InventoryBackupPort
import net.ninebolt.ketto.application.port.KitPort
import net.ninebolt.ketto.application.port.LobbyRepository
import net.ninebolt.ketto.application.port.PlayerPort
import net.ninebolt.ketto.application.port.PlayerStatsRepository
import net.ninebolt.ketto.application.port.PresentationPort
import net.ninebolt.ketto.application.port.SchedulerPort
import net.ninebolt.ketto.application.port.WorldPort
import net.ninebolt.ketto.domain.RequiredWins
import java.util.logging.Logger

data class RepositoryPorts(
    val arena: ArenaRepository,
    val sign: ArenaSignRepository,
    val lobby: LobbyRepository,
    val stats: PlayerStatsRepository,
)

data class RuntimePorts(
    val backup: InventoryBackupPort,
    val kit: KitPort,
    val player: PlayerPort,
    val world: WorldPort,
    val scheduler: SchedulerPort,
    val presentation: PresentationPort,
    val display: DisplayPort,
)

class KettoServices(
    requiredWins: RequiredWins,
    challengeTimeoutSeconds: Long,
    repositories: RepositoryPorts,
    runtime: RuntimePorts,
    logger: Logger,
) {
    val sessions = ArenaSessions(requiredWins)
    val signService = ArenaSignService(
        sessions = sessions,
        signRepository = repositories.sign,
        displayPort = runtime.display,
    )
    val recovery = InventoryRecoveryService(
        backupPort = runtime.backup,
        playerPort = runtime.player,
        lobbyRepository = repositories.lobby,
        displayPort = runtime.display,
        logger = logger,
    )
    val pendingRecovery = PendingRecoveryService(
        sessions = sessions,
        backupPort = runtime.backup,
        playerPort = runtime.player,
        logger = logger,
    )
    val statsService = PlayerStatsService(
        statsRepository = repositories.stats,
        playerPort = runtime.player,
        logger = logger,
    )
    val progression = MatchProgressionService(
        sessions = sessions,
        signService = signService,
        statsService = statsService,
        kitPort = runtime.kit,
        playerPort = runtime.player,
        worldPort = runtime.world,
        schedulerPort = runtime.scheduler,
        presentationPort = runtime.presentation,
        displayPort = runtime.display,
        recovery = recovery,
        logger = logger,
    )
    val participation = MatchParticipationService(
        sessions = sessions,
        playerPort = runtime.player,
        presentationPort = runtime.presentation,
        recovery = recovery,
        progression = progression,
        signService = signService,
    )
    val challenges = ChallengeService(
        sessions = sessions,
        participation = participation,
        ports = ChallengePorts(
            player = runtime.player,
            kit = runtime.kit,
            scheduler = runtime.scheduler,
            presentation = runtime.presentation,
        ),
        timeoutSeconds = challengeTimeoutSeconds,
    )
    val lifecycle = ArenaLifecycleService(
        sessions = sessions,
        arenaRepository = repositories.arena,
        recovery = recovery,
        progression = progression,
        signService = signService,
        logger = logger,
    )
    val administration = ArenaAdministrationService(
        sessions = sessions,
        arenaRepository = repositories.arena,
        signRepository = repositories.sign,
        kitPort = runtime.kit,
        progression = progression,
        signService = signService,
    )
    val setupService = ArenaSetupService(
        sessions = sessions,
        signRepository = repositories.sign,
        lobbyRepository = repositories.lobby,
        kitPort = runtime.kit,
    )
    val lobbyService = LobbyService(lobbyRepository = repositories.lobby)
}
