package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.fixtures.TestApp
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.BlockPosition
import net.ninebolt.ketto.domain.DefeatCause
import net.ninebolt.ketto.domain.fixtures.arenaId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArenaSignServiceTest {

    @Test
    fun `sign lifecycle`() {
        val app = TestApp()
        app.newArena()
        val sign = BlockPosition.new("world", 3, 64, 3)
        assertTrue(app.signService.setSign(arenaId("arena1"), sign))
        assertEquals(sign, app.arenaRepository.findSignLocation(arenaId("arena1")))
        assertEquals(arenaId("arena1"), app.signService.findSignOwner(BlockPosition.new("world", 3, 64, 3)))
        assertEquals(
            Triple(app.sessions.findArena(arenaId("arena1"))!!, sign, ArenaState.Kind.WAITING),
            app.presentation.signUpdates.last(),
        )

        assertFalse(app.signService.setSign(arenaId("missing"), sign))
        assertTrue(app.signService.clearSign(arenaId("arena1")))
        assertNull(app.arenaRepository.findSignLocation(arenaId("arena1")))
        assertFalse(app.signService.clearSign(arenaId("missing")))
    }

    @Test
    fun `enable refreshes the sign with the enabled arena`() {
        val app = TestApp()
        app.newArena("arena1", enabled = false)
        val sign = BlockPosition.new("world", 3, 64, 3)
        assertTrue(app.signService.setSign(arenaId("arena1"), sign))
        val (arenaAtRegistration) = app.presentation.signUpdates.last()
        assertIs<Arena.Disabled>(arenaAtRegistration)

        assertNull(app.administration.enable("arena1"))

        val (arenaAfterEnable, position, state) = app.presentation.signUpdates.last()
        assertIs<Arena.Enabled>(arenaAfterEnable)
        assertEquals(sign, position)
        assertEquals(ArenaState.Kind.WAITING, state)
    }

    @Test
    fun `disabling an idle arena refreshes the sign with the disabled arena`() {
        val app = TestApp()
        app.newArena()
        app.signService.setSign(arenaId("arena1"), BlockPosition.new("world", 3, 64, 3))

        assertNull(app.administration.disable("arena1"))

        assertIs<Arena.Disabled>(app.presentation.signUpdates.last().first)
    }

    @Test
    fun `the sign follows every match state change`() {
        val app = TestApp(requiredWins = 2)
        app.newArena()
        app.signService.setSign(arenaId("arena1"), BlockPosition.new("world", 3, 64, 3))
        val p1 = app.players.add("Alice")
        val p2 = app.players.add("Bob")
        app.participation.join(p1.id, p1.name, arenaId("arena1"))
        app.participation.join(p2.id, p2.name, arenaId("arena1"))
        app.scheduler.tick(6)
        app.participation.defeat(p2.id, DefeatCause.FALL)
        app.scheduler.tick(8)
        app.participation.defeat(p2.id, DefeatCause.FALL)

        assertEquals(
            listOf(
                ArenaState.Kind.WAITING,
                ArenaState.Kind.ONEMORE,
                ArenaState.Kind.COUNTDOWN,
                ArenaState.Kind.INGAME,
                ArenaState.Kind.ROUNDCOUNTDOWN,
                ArenaState.Kind.INGAME,
                ArenaState.Kind.WAITING,
            ),
            app.presentation.signUpdates.map { it.third },
        )
    }
}
