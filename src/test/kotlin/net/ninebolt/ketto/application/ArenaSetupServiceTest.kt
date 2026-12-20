package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.fixtures.TestApp
import net.ninebolt.ketto.domain.BlockPosition
import net.ninebolt.ketto.domain.SpawnSlot
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.domain.fixtures.arenaId
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ArenaSetupServiceTest {

    private lateinit var app: TestApp

    @BeforeEach
    fun setup() {
        app = TestApp()
    }

    @Test
    fun `findSetupStatus tracks missing spawns kit lobby and sign`() {
        assertNull(app.setupService.findSetupStatus("missing"))

        assertNull(app.administration.create("arena1"))
        assertEquals(
            ArenaSetupStatus(
                arenaId = arenaId("arena1"),
                enabled = false,
                missingSpawns = listOf(SpawnSlot.FIRST, SpawnSlot.SECOND),
                hasKit = false,
                hasLobby = false,
                hasSign = false,
            ),
            app.setupService.findSetupStatus("arena1"),
        )

        val pos = WorldPosition.new("world", 9.5, 70.0, -2.5)
        app.administration.setSpawn(arenaId("arena1"), SpawnSlot.FIRST, pos)
        app.administration.setSpawn(arenaId("arena1"), SpawnSlot.SECOND, pos)
        assertNull(app.administration.enable("arena1"))
        assertEquals(
            ArenaSetupStatus(
                arenaId = arenaId("arena1"),
                enabled = true,
                missingSpawns = emptyList(),
                hasKit = false,
                hasLobby = false,
                hasSign = false,
            ),
            app.setupService.findSetupStatus("ARENA1"),
        )

        val player = app.players.add("Admin")
        app.administration.setKit(arenaId("arena1"), player.id)
        app.lobbyService.setLobby(pos)
        app.signService.setSign(arenaId("arena1"), BlockPosition.new("world", 3, 64, 3))
        assertEquals(
            ArenaSetupStatus(
                arenaId = arenaId("arena1"),
                enabled = true,
                missingSpawns = emptyList(),
                hasKit = true,
                hasLobby = true,
                hasSign = true,
            ),
            app.setupService.findSetupStatus("arena1"),
        )
    }
}
