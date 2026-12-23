package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.fixtures.TestApp
import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.BlockPosition
import net.ninebolt.ketto.domain.DefeatCause
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.fixtures.arenaId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class MatchParticipationServiceTest {

    @Test
    fun `first join waits and second starts countdown`() {
        val app = TestApp()
        app.newArena()
        val p1 = app.players.add("Alice")
        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(p1.id, p1.name, arenaId("arena1")))
        assertEquals(ArenaState.Kind.ONEMORE, app.state())
        assertEquals(arenaId("arena1"), app.sessions.findArenaIdOf(p1.id))

        val p2 = app.players.add("Bob")
        assertEquals(JoinOutput.JoinedStarting, app.participation.join(p2.id, p2.name, arenaId("arena1")))
        assertEquals(ArenaState.Kind.COUNTDOWN, app.state())
        assertEquals(1, app.scheduler.timers.size)
        assertEquals(10L, app.scheduler.timers.last().delay)
        assertEquals(20L, app.scheduler.timers.last().period)
    }

    @Test
    fun `joinConsentedPair enters both players and starts the countdown`() {
        val app = TestApp()
        app.newArena()
        val p1 = app.players.add("Alice")
        val p2 = app.players.add("Bob")

        assertNull(
            app.participation.joinConsentedPair(
                p1.participant(),
                p2.participant(),
                arenaId("arena1"),
                app.requiredWins,
            ),
        )
        assertEquals(ArenaState.Kind.COUNTDOWN, app.state())
        assertEquals(arenaId("arena1"), app.sessions.findArenaIdOf(p1.id))
        assertEquals(arenaId("arena1"), app.sessions.findArenaIdOf(p2.id))
        assertEquals(1, app.scheduler.timers.size)
    }

    @Test
    fun `joinConsentedPair leaves a waiting stranger unpaired`() {
        val app = TestApp()
        app.newArena()
        val stranger = app.players.add("Carol")
        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(stranger.id, stranger.name, arenaId("arena1")))

        val p1 = app.players.add("Alice")
        val p2 = app.players.add("Bob")
        assertEquals(
            JoinPairError.Busy,
            app.participation.joinConsentedPair(
                p1.participant(),
                p2.participant(),
                arenaId("arena1"),
                app.requiredWins,
            ),
        )
        assertEquals(ArenaState.Kind.ONEMORE, app.state())
        assertEquals(1, app.participation.findMatchIn("arena1")!!.participants.size)
        assertNull(app.sessions.findArenaIdOf(p1.id))
    }

    @Test
    fun `joinConsentedPair rejects when either player is already joined`() {
        val app = TestApp()
        app.newArena("a1")
        app.newArena("a2")
        val p1 = app.players.add("Alice")
        val p2 = app.players.add("Bob")
        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(p1.id, p1.name, arenaId("a1")))

        assertEquals(
            JoinPairError.AlreadyJoined,
            app.participation.joinConsentedPair(
                p1.participant(),
                p2.participant(),
                arenaId("a2"),
                app.requiredWins,
            ),
        )
        assertEquals(
            JoinPairError.AlreadyJoined,
            app.participation.joinConsentedPair(
                p2.participant(),
                p1.participant(),
                arenaId("a2"),
                app.requiredWins,
            ),
        )
        assertEquals(ArenaState.Kind.WAITING, app.participation.findMatchIn("a2")!!.state.kind)
    }

    @Test
    fun `join unknown arena id reports not found`() {
        val app = TestApp()
        app.newArena()
        val p = app.players.add("Alice")
        assertEquals(JoinOutput.NotFound, app.participation.join(p.id, p.name, arenaId("ghost")))
        assertNull(app.sessions.findArenaIdOf(p.id))
    }

    @Test
    fun `double join across arenas is rejected`() {
        val app = TestApp()
        app.newArena("a1")
        app.newArena("a2")
        val p = app.players.add("Alice")
        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(p.id, p.name, arenaId("a1")))
        assertEquals(JoinOutput.AlreadyJoined, app.participation.join(p.id, p.name, arenaId("a2")))
        assertEquals(arenaId("a1"), app.sessions.findArenaIdOf(p.id))
        assertEquals(ArenaState.Kind.WAITING, app.participation.findMatchIn("a2")!!.state.kind)
    }

    @Test
    fun `join rejects disabled or busy arena`() {
        val app = TestApp()
        app.newArena("enabled")
        app.newArena("disabled", enabled = false)
        val p1 = app.players.add("Alice")
        assertEquals(JoinOutput.NotEnabled, app.participation.join(p1.id, p1.name, arenaId("disabled")))
        assertNull(app.sessions.findArenaIdOf(p1.id))

        app.participation.join(p1.id, p1.name, arenaId("enabled"))
        val p2 = app.players.add("Bob")
        app.participation.join(p2.id, p2.name, arenaId("enabled"))
        val p3 = app.players.add("Carol")
        assertEquals(JoinOutput.Rejected, app.participation.join(p3.id, p3.name, arenaId("enabled")))
        assertNull(app.sessions.findArenaIdOf(p3.id))
    }

    @Test
    fun `join without touching inventory before match start`() {
        val app = TestApp()
        app.newArena()
        val p1 = app.players.add("Alice")
        val p2 = app.players.add("Bob")
        app.participation.join(p1.id, p1.name, arenaId("arena1"))
        app.participation.join(p2.id, p2.name, arenaId("arena1"))
        app.scheduler.tick(5)
        assertEquals(ArenaState.Kind.COUNTDOWN, app.state())
        assertEquals(0, app.equipment.backupCalls)
        assertTrue(app.equipment.kitApplies.isEmpty())
    }

    @Test
    fun `initial countdown ticks then batch backup then equip and INGAME`() {
        val app = TestApp()
        val (p1, p2) = app.joinedTwo()
        (5 downTo 1).forEach { n ->
            app.scheduler.tick()
            assertEquals(n, app.presentation.countdownTicks.last().seconds)
        }
        assertEquals(ArenaState.Kind.COUNTDOWN, app.state())
        assertEquals(0, app.equipment.backupCalls)

        app.scheduler.tick()
        assertEquals(ArenaState.Kind.INGAME, app.state())
        assertEquals(1, app.equipment.backupCalls)
        assertEquals(2, app.equipment.kitApplies.size)
        assertEquals(1, app.presentation.matchStarts.size)
        assertTrue(p1.events.contains("teleport"))
        assertTrue(p2.events.contains("teleport"))
        assertEquals(2, app.participation.findMatchIn("arena1")!!.participants.size)
        assertNotNull(app.recovery.findPending(p1.id))
        assertNotNull(app.recovery.findPending(p2.id))
    }

    @Test
    fun `round flow never re-backs-up`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        assertEquals(1, app.equipment.backupCalls)

        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, app.state())
        app.scheduler.tick(8)
        assertEquals(ArenaState.Kind.INGAME, app.state())
        assertEquals(1, app.equipment.backupCalls)

        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))
        app.scheduler.tick(8)
        assertEquals(1, app.equipment.backupCalls)
    }

    @Test
    fun `round countdown accepts repeated falls`() {
        val app = TestApp()
        val (p1, p2) = app.startMatch()
        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, app.state())
        assertEquals(1, app.presentation.roundWins.size)
        assertEquals(Triple(listOf(p1.id, p2.id), 1, "Alice"), app.presentation.roundWins.last())

        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))
        assertEquals(2, app.participation.findMatchIn("arena1")!!.winsOf(p1.id))
    }

    @Test
    fun `final defeat finishes match restores and records stats`() {
        val app = TestApp(requiredWins = 1)
        val (p1, p2) = app.startMatch()
        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertNull(app.sessions.findArenaIdOf(p1.id))
        assertNull(app.sessions.findArenaIdOf(p2.id))
        assertEquals(listOf(arenaId("arena1") to "Alice"), app.presentation.champions)
        assertEquals(1, app.statsRepository.stats[p1.id]?.wins)
        assertEquals(1, app.statsRepository.stats[p2.id]?.losses)
        assertEquals(2, app.equipment.restored.size)
        assertEquals(2, app.equipment.discarded.size)
        assertTrue(app.equipment.storedBackups.isEmpty())
        assertEquals(1, app.presentation.fireworks.size)
    }

    @Test
    fun `quit from a consent-locked countdown releases both sides`() {
        val app = TestApp()
        app.newArena()
        val p1 = app.players.add("Alice")
        val p2 = app.players.add("Bob")
        assertNull(
            app.participation.joinConsentedPair(
                p1.participant(),
                p2.participant(),
                arenaId("arena1"),
                app.requiredWins,
            ),
        )

        app.players.disconnect(p1)
        app.players.quittingScope(p1) {
            app.participation.quit(p1.id)
        }

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertNull(app.sessions.findArenaIdOf(p1.id))
        assertNull(app.sessions.findArenaIdOf(p2.id))
        assertTrue(app.statsRepository.stats.isEmpty())
        assertTrue(app.equipment.restored.isEmpty())

        val stranger = app.players.add("Carol")
        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(stranger.id, stranger.name, arenaId("arena1")))
        assertEquals(ArenaState.Kind.ONEMORE, app.state())
        assertEquals(1, app.participation.findMatchIn("arena1")!!.participants.size)
    }

    @Test
    fun `quit during countdown unregisters only and keeps opponent waiting`() {
        val app = TestApp()
        val (p1, p2) = app.joinedTwo()
        app.players.disconnect(p1)
        app.players.quittingScope(p1) {
            app.participation.quit(p1.id)
        }
        assertEquals(ArenaState.Kind.ONEMORE, app.state())
        assertNull(app.sessions.findArenaIdOf(p1.id))
        assertEquals(arenaId("arena1"), app.sessions.findArenaIdOf(p2.id))
        assertTrue(app.statsRepository.stats.isEmpty())
        assertTrue(app.equipment.restored.isEmpty())
        assertTrue(app.presentation.champions.isEmpty())
        app.scheduler.tick(6)
        assertEquals(ArenaState.Kind.ONEMORE, app.state())
    }

    @Test
    fun `quit during onemore unregisters without stats`() {
        val app = TestApp()
        app.newArena()
        val p1 = app.players.add("Alice")
        app.participation.join(p1.id, p1.name, arenaId("arena1"))
        app.players.disconnect(p1)
        app.players.quittingScope(p1) {
            app.participation.quit(p1.id)
        }
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertNull(app.sessions.findArenaIdOf(p1.id))
        assertTrue(app.statsRepository.stats.isEmpty())
        assertTrue(app.equipment.restored.isEmpty())
    }

    @Test
    fun `leave while not joined is rejected`() {
        val app = TestApp()
        val outsider = app.players.add("Carol")
        assertEquals(LeaveOutput.NotJoined, app.participation.leave(outsider.id))
    }

    @Test
    fun `leave during onemore unregisters and resets`() {
        val app = TestApp()
        app.newArena()
        val p1 = app.players.add("Alice")
        app.participation.join(p1.id, p1.name, arenaId("arena1"))
        assertEquals(LeaveOutput.Left, app.participation.leave(p1.id))
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertNull(app.sessions.findArenaIdOf(p1.id))
        assertTrue(app.equipment.restored.isEmpty())
    }

    @Test
    fun `leave during countdown cancels timer notifies opponent and keeps opponent waiting`() {
        val app = TestApp()
        val (p1, p2) = app.joinedTwo()
        assertEquals(ArenaState.Kind.COUNTDOWN, app.state())

        assertEquals(LeaveOutput.Left, app.participation.leave(p1.id))

        assertEquals(ArenaState.Kind.ONEMORE, app.state())
        assertNull(app.sessions.findArenaIdOf(p1.id))
        assertEquals(arenaId("arena1"), app.sessions.findArenaIdOf(p2.id))
        assertTrue(app.scheduler.timers.single().cancelled)
        assertEquals(1, app.presentation.countdownCancellations.size)
        val notice = app.presentation.countdownCancellations.single()
        assertEquals(p2.id, notice.opponentId)
        assertEquals(p1.name, notice.leaverName)
        assertTrue(notice.opponentReturnedToWaiting)
        assertTrue(app.statsRepository.stats.isEmpty())
        assertTrue(app.equipment.restored.isEmpty())
        app.scheduler.tick(6)
        assertEquals(ArenaState.Kind.ONEMORE, app.state())
    }

    @Test
    fun `leave during consent-locked countdown notifies opponent and releases both`() {
        val app = TestApp()
        app.newArena()
        val p1 = app.players.add("Alice")
        val p2 = app.players.add("Bob")
        assertNull(
            app.participation.joinConsentedPair(
                p1.participant(),
                p2.participant(),
                arenaId("arena1"),
                app.requiredWins,
            ),
        )

        assertEquals(LeaveOutput.Left, app.participation.leave(p1.id))

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertNull(app.sessions.findArenaIdOf(p1.id))
        assertNull(app.sessions.findArenaIdOf(p2.id))
        assertTrue(app.scheduler.timers.single().cancelled)
        val notice = app.presentation.countdownCancellations.single()
        assertEquals(p2.id, notice.opponentId)
        assertEquals(p1.name, notice.leaverName)
        assertFalse(notice.opponentReturnedToWaiting)
        assertTrue(app.statsRepository.stats.isEmpty())
    }

    @Test
    fun `death during countdown aborts the countdown notifies both and releases both players`() {
        val app = TestApp()
        val (p1, p2) = app.joinedTwo()
        app.signService.setSign(arenaId("arena1"), BlockPosition.new("world", 3, 64, 3))
        assertEquals(ArenaState.Kind.COUNTDOWN, app.state())

        assertTrue(app.participation.defeat(p1.id, DefeatCause.DEATH))

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertNull(app.sessions.findArenaIdOf(p1.id))
        assertNull(app.sessions.findArenaIdOf(p2.id))
        assertTrue(app.scheduler.timers.single().cancelled)
        assertEquals(ArenaState.Kind.WAITING, app.presentation.signUpdates.last().third)
        val notice = app.presentation.countdownAborts.single()
        assertEquals(listOf(p1.id, p2.id), notice.ids)
        assertEquals(p1.name, notice.deadName)
        assertTrue(app.presentation.countdownCancellations.isEmpty())
        assertTrue(app.statsRepository.stats.isEmpty())
        assertTrue(app.equipment.restored.isEmpty())
        app.scheduler.tick(6)
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(app.presentation.matchStarts.isEmpty())
    }

    @Test
    fun `death during consent-locked countdown also releases both players`() {
        val app = TestApp()
        app.newArena()
        val p1 = app.players.add("Alice")
        val p2 = app.players.add("Bob")
        assertNull(
            app.participation.joinConsentedPair(
                p1.participant(),
                p2.participant(),
                arenaId("arena1"),
                app.requiredWins,
            ),
        )

        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertNull(app.sessions.findArenaIdOf(p1.id))
        assertNull(app.sessions.findArenaIdOf(p2.id))
        assertTrue(app.scheduler.timers.single().cancelled)
        val notice = app.presentation.countdownAborts.single()
        assertEquals(listOf(p2.id, p1.id), notice.ids)
        assertEquals(p2.name, notice.deadName)
    }

    @Test
    fun `leave during ingame forfeits awards win to opponent and restores both players`() {
        val app = TestApp()
        val (p1, p2) = app.startMatch()

        assertEquals(LeaveOutput.Forfeited, app.participation.leave(p1.id))

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertNull(app.sessions.findArenaIdOf(p1.id))
        assertNull(app.sessions.findArenaIdOf(p2.id))
        assertEquals(listOf(arenaId("arena1") to "Bob"), app.presentation.champions)
        assertTrue(app.presentation.fireworks.isEmpty())
        assertEquals(1, app.statsRepository.stats[p2.id]?.wins)
        assertEquals(1, app.statsRepository.stats[p1.id]?.losses)
        assertEquals(2, app.equipment.restored.size)
        assertTrue(app.equipment.storedBackups.isEmpty())
    }

    @Test
    fun `leave during roundcountdown cancels countdown forfeits awards win and restores both players`() {
        val app = TestApp()
        val (p1, p2) = app.startMatch()
        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, app.state())

        assertEquals(LeaveOutput.Forfeited, app.participation.leave(p2.id))

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(app.scheduler.timers.last().cancelled)
        assertEquals(listOf(arenaId("arena1") to "Alice"), app.presentation.champions)
        assertEquals(1, app.statsRepository.stats[p1.id]?.wins)
        assertEquals(1, app.statsRepository.stats[p2.id]?.losses)
        assertEquals(2, app.equipment.restored.size)
        assertTrue(app.equipment.storedBackups.isEmpty())
    }

    @Test
    fun `round countdown restores INGAME and releases resolution at completion`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        app.participation.defeat(p2.id, DefeatCause.FALL)
        app.scheduler.tick()
        app.scheduler.tick()
        (5 downTo 1).forEach { n ->
            app.scheduler.tick()
            assertEquals(n, app.presentation.roundCountdownTicks.last().seconds)
        }
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, app.state())
        app.scheduler.tick()
        assertEquals(ArenaState.Kind.INGAME, app.state())
        assertEquals(1, app.presentation.roundStarts.size)
        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))
    }

    @Test
    fun `join while a restore is pending but no handle returns in-match`() {
        val app = TestApp()
        app.newArena()
        val p = app.players.add("Alice")
        app.equipment.seedBackup(BackupRef.new(MatchId.new(), p.id, p.name))
        app.players.disconnect(p)

        assertEquals(JoinOutput.Rejected, app.participation.join(p.id, p.name, arenaId("arena1")))
        assertNull(app.sessions.findArenaIdOf(p.id))
        assertTrue(app.equipment.restored.isEmpty())
    }

    @Test
    fun `quit without a match or pending backup is a no-op`() {
        val app = TestApp()
        app.participation.quit(Uuid.random())
        assertTrue(app.equipment.restored.isEmpty())
        assertTrue(app.logger.records.isEmpty())
    }

    @Test
    fun `defeat by a player without a match returns false`() {
        val app = TestApp()
        assertFalse(app.participation.defeat(Uuid.random(), DefeatCause.DEATH))
        app.newArena()
        val p = app.players.add("Alice")
        app.participation.join(p.id, p.name, arenaId("arena1"))
        assertFalse(app.participation.defeat(p.id, DefeatCause.DEATH))
    }

    @Test
    fun `forfeit during roundcountdown ends match`() {
        val app = TestApp()
        val (p1, p2) = app.startMatch()
        app.participation.defeat(p2.id, DefeatCause.FALL)
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, app.state())
        app.players.disconnect(p1)
        app.players.quittingScope(p1) {
            app.participation.quit(p1.id)
        }
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertEquals(1, app.statsRepository.stats[p2.id]?.wins)
        assertEquals(1, app.statsRepository.stats[p1.id]?.losses)
    }
}
