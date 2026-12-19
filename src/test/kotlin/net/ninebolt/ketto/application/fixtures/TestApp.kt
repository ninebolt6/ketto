package net.ninebolt.ketto.application.fixtures

import net.ninebolt.ketto.application.ArenaAdministrationService
import net.ninebolt.ketto.application.ArenaLifecycleService
import net.ninebolt.ketto.application.ArenaSessions
import net.ninebolt.ketto.application.ArenaSignService
import net.ninebolt.ketto.application.ChallengeService
import net.ninebolt.ketto.application.InventoryRecoveryService
import net.ninebolt.ketto.application.JoinOutput
import net.ninebolt.ketto.application.LobbyService
import net.ninebolt.ketto.application.MatchParticipationService
import net.ninebolt.ketto.application.MatchProgressionService
import net.ninebolt.ketto.application.PlayerStatsService
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.domain.fixtures.arenaId
import kotlin.test.assertEquals

class TestApp(val requiredWins: Int = 3, val challengeTimeoutSeconds: Long = 60) {
    val logger = RecordingLogger()
    val sessions = ArenaSessions(requiredWins)
    val arenaRepository = InMemoryArenaRepository()
    val statsRepository = InMemoryPlayerStatsRepository()
    val players = FakePlayers()
    val worlds = FakeWorlds()
    val equipment = FakeEquipment(players)
    val scheduler = FakeScheduler()
    val presentation = RecordingPresentation()
    val recovery = InventoryRecoveryService(equipment, players, arenaRepository, presentation, logger)
    val signService = ArenaSignService(sessions, arenaRepository, presentation)
    val statsService = PlayerStatsService(statsRepository, players, logger)
    val progression = MatchProgressionService(
        sessions, signService, statsService, equipment, players, worlds, scheduler,
        presentation, presentation, recovery, logger,
    )
    val participation = MatchParticipationService(
        sessions,
        players,
        recovery,
        progression,
        signService,
    )
    val challenges = ChallengeService(
        sessions,
        players,
        participation,
        scheduler,
        presentation,
        challengeTimeoutSeconds,
    )
    val lifecycle = ArenaLifecycleService(sessions, arenaRepository, signService, recovery, progression, logger)
    val administration = ArenaAdministrationService(
        sessions,
        arenaRepository,
        arenaRepository,
        equipment,
        progression,
        signService,
    )
    val lobbyService = LobbyService(arenaRepository)

    init {
        players.postRespawn = { participation.respawned(it.id) }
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
