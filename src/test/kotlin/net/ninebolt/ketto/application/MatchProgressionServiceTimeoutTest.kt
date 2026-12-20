package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.fixtures.TestApp
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.BlockPosition
import net.ninebolt.ketto.domain.DefeatCause
import net.ninebolt.ketto.domain.MatchTimeout
import net.ninebolt.ketto.domain.MatchTimeoutRule
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.domain.fixtures.arenaId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MatchProgressionServiceTimeoutTest {

    @Test
    fun `disabled timeout schedules no match timeout task`() {
        val app = TestApp(matchTimeout = MatchTimeout.Disabled)
        app.startMatch()

        assertTrue(app.scheduler.oneShots.isEmpty())
    }

    @Test
    fun `timeout with draw rule restores both players releases the arena and records no stats`() {
        val app = TestApp(
            requiredWins = 3,
            matchTimeout = MatchTimeout.Enabled.of(120, MatchTimeoutRule.DRAW),
        )
        val backedUp = WorldPosition.new("world", 4.0, 64.0, 4.0)
        app.equipment.returnPosition = backedUp
        val (p1, p2) = app.startMatch()
        app.arenaRepository.signs[arenaId("arena1")] = BlockPosition.new("world", 0, 65, 0)

        assertEquals(1, app.scheduler.oneShots.size)
        assertEquals(120L * 20L, app.scheduler.oneShots.single().delayTicks)

        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))
        app.scheduler.runOneShots()

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(app.sessions.findMatch(arenaId("arena1"))!!.participants.isEmpty())
        assertEquals(listOf(arenaId("arena1")), app.presentation.timeoutDraws)
        assertTrue(app.presentation.timeoutWinners.isEmpty())
        assertTrue(app.presentation.fireworks.isEmpty())
        assertTrue(app.equipment.restored.any { it.playerId == p1.id })
        assertTrue(app.equipment.restored.any { it.playerId == p2.id })
        assertEquals(backedUp, p1.teleports.last())
        assertEquals(backedUp, p2.teleports.last())
        assertTrue(app.equipment.discardedResidues.contains(arenaId("arena1")))
        assertEquals(ArenaState.Kind.WAITING, app.presentation.signUpdates.last().third)
        assertNull(app.statsRepository.stats[p1.id])
        assertNull(app.statsRepository.stats[p2.id])
    }

    @Test
    fun `timeout with most-wins rule awards the leader and records stats`() {
        val app = TestApp(
            requiredWins = 3,
            matchTimeout = MatchTimeout.Enabled.of(60, MatchTimeoutRule.MOST_WINS),
        )
        val (p1, p2) = app.startMatch()

        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))
        val roundTimer = app.scheduler.timers.last()
        app.scheduler.runOneShots()

        assertTrue(roundTimer.cancelled)
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertEquals(listOf(arenaId("arena1") to p1.name), app.presentation.timeoutWinners)
        assertTrue(app.presentation.timeoutDraws.isEmpty())
        assertTrue(app.presentation.fireworks.isEmpty())
        assertTrue(app.equipment.restored.any { it.playerId == p1.id })
        assertTrue(app.equipment.restored.any { it.playerId == p2.id })
        assertEquals(1, app.statsRepository.stats[p1.id]?.wins)
        assertEquals(1, app.statsRepository.stats[p2.id]?.losses)
    }

    @Test
    fun `timeout with most-wins rule ends in a draw when tied`() {
        val app = TestApp(
            requiredWins = 3,
            matchTimeout = MatchTimeout.Enabled.of(60, MatchTimeoutRule.MOST_WINS),
        )
        val (p1, p2) = app.startMatch()

        app.scheduler.runOneShots()

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertEquals(listOf(arenaId("arena1")), app.presentation.timeoutDraws)
        assertTrue(app.presentation.timeoutWinners.isEmpty())
        assertNull(app.statsRepository.stats[p1.id])
        assertNull(app.statsRepository.stats[p2.id])
    }

    @Test
    fun `timeout defers restoration for a dead participant until respawn`() {
        val app = TestApp(
            requiredWins = 3,
            matchTimeout = MatchTimeout.Enabled.of(60, MatchTimeoutRule.DRAW),
        )
        val (p1, p2) = app.startMatch()
        p2.dead = true

        val timeoutTask = app.scheduler.oneShots.single()
        timeoutTask.run()

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(app.equipment.restored.any { it.playerId == p1.id })
        assertTrue(app.equipment.restored.none { it.playerId == p2.id })

        app.scheduler.runOneShots()

        assertTrue("respawn" in p2.events)
        assertTrue(app.equipment.restored.any { it.playerId == p2.id })
    }

    @Test
    fun `normal match completion cancels the timeout timer`() {
        val app = TestApp(
            requiredWins = 1,
            matchTimeout = MatchTimeout.Enabled.of(60, MatchTimeoutRule.MOST_WINS),
        )
        val (p1, p2) = app.startMatch()
        val timeoutTask = app.scheduler.oneShots.single()
        assertFalse(timeoutTask.cancelled)

        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))

        assertTrue(timeoutTask.cancelled)
        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(p1.id, p1.name, arenaId("arena1")))
        assertEquals(JoinOutput.JoinedStarting, app.participation.join(p2.id, p2.name, arenaId("arena1")))
        app.scheduler.tick(6)
        assertEquals(ArenaState.Kind.INGAME, app.state())

        timeoutTask.action()
        assertEquals(ArenaState.Kind.INGAME, app.state())
        assertTrue(app.presentation.timeoutDraws.isEmpty())
        assertTrue(app.presentation.timeoutWinners.isEmpty())
    }

    @Test
    fun `forfeit abort and shutdown cancel the timeout timer`() {
        val forfeitApp = TestApp(matchTimeout = MatchTimeout.Enabled.of(60, MatchTimeoutRule.DRAW))
        val (_, forfeitLoser) = forfeitApp.startMatch()
        val forfeitTimeout = forfeitApp.scheduler.oneShots.single()
        forfeitApp.participation.quit(forfeitLoser.id)
        assertTrue(forfeitTimeout.cancelled)

        val abortApp = TestApp(matchTimeout = MatchTimeout.Enabled.of(60, MatchTimeoutRule.DRAW))
        abortApp.startMatch()
        val abortTimeout = abortApp.scheduler.oneShots.single()
        abortApp.progression.abort(arenaId("arena1"))
        assertTrue(abortTimeout.cancelled)

        val shutdownApp = TestApp(matchTimeout = MatchTimeout.Enabled.of(60, MatchTimeoutRule.DRAW))
        shutdownApp.startMatch()
        val shutdownTimeout = shutdownApp.scheduler.oneShots.single()
        shutdownApp.lifecycle.shutdown()
        assertTrue(shutdownTimeout.cancelled)
    }
}
