package net.ninebolt.ketto.application.fixtures

import net.ninebolt.ketto.application.JoinOutput
import net.ninebolt.ketto.application.KettoServices
import net.ninebolt.ketto.application.RepositoryPorts
import net.ninebolt.ketto.application.RuntimePorts
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.RequiredWins
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.domain.fixtures.arenaId
import kotlin.test.assertEquals

class TestApp(requiredWins: Int = 3, val challengeTimeoutSeconds: Long = 60) {
    val requiredWins = RequiredWins.of(requiredWins)
    val logger = RecordingLogger()
    val arenaRepository = InMemoryArenaRepository()
    val statsRepository = InMemoryPlayerStatsRepository()
    val players = FakePlayers()
    val worlds = FakeWorlds()
    val equipment = FakeEquipment(players)
    val scheduler = FakeScheduler()
    val presentation = RecordingPresentation()
    private val services = KettoServices(
        requiredWins = this.requiredWins,
        challengeTimeoutSeconds = challengeTimeoutSeconds,
        repositories = RepositoryPorts(
            arena = arenaRepository,
            sign = arenaRepository,
            lobby = arenaRepository,
            stats = statsRepository,
        ),
        runtime = RuntimePorts(
            backup = equipment,
            kit = equipment,
            player = players,
            world = worlds,
            scheduler = scheduler,
            presentation = presentation,
            display = presentation,
        ),
        logger = logger,
    )

    val sessions = services.sessions
    val recovery = services.recovery
    val pendingRecovery = services.pendingRecovery
    val signService = services.signService
    val statsService = services.statsService
    val release = services.release
    val progression = services.progression
    val participation = services.participation
    val challenges = services.challenges
    val lifecycle = services.lifecycle
    val administration = services.administration
    val setupService = services.setupService
    val lobbyService = services.lobbyService

    init {
        players.postRespawn = { release.respawned(it.id) }
    }

    fun newArena(name: String = "arena1", enabled: Boolean = true): Arena.Id {
        val id = arenaId(name)
        val spawn1 = WorldPosition.new("world", 1.0, 64.0, 1.0)
        val spawn2 = WorldPosition.new("world", 2.0, 64.0, 2.0)
        val arena = if (enabled) {
            Arena.Enabled.restored(id, spawn1, spawn2)
        } else {
            Arena.Disabled.restored(id, spawn1, spawn2)
        }
        sessions.installArena(arena)
        return id
    }

    fun joinedTwo(arenaName: String = "arena1"): Pair<FakePlayers.FakeHandle, FakePlayers.FakeHandle> {
        newArena(arenaName)
        val p1 = players.add("Alice")
        val p2 = players.add("Bob")
        assertEquals(JoinOutput.JoinedWaiting, participation.join(p1.id, p1.name, arenaId(arenaName)))
        assertEquals(JoinOutput.JoinedStarting, participation.join(p2.id, p2.name, arenaId(arenaName)))
        return p1 to p2
    }

    fun startMatch(arenaName: String = "arena1"): Pair<FakePlayers.FakeHandle, FakePlayers.FakeHandle> {
        val pair = joinedTwo(arenaName)
        scheduler.tick(6)
        assertEquals(ArenaState.Kind.INGAME, state(arenaName))
        return pair
    }

    fun state(name: String = "arena1") = participation.findMatchIn(name)!!.state.kind
}
