package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.fixtures.TestApp
import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.DefeatCause
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.domain.fixtures.arenaId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class PlayerReleaseServiceTest {

    @Test
    fun `request respawn revives a dead handle on the next tick`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        p.dead = true
        app.release.requestRespawn(p.id)
        app.scheduler.runOneShots()
        assertTrue("respawn" in p.events)
        assertFalse(p.dead)
    }

    @Test
    fun `request respawn leaves an alive handle untouched`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        app.release.requestRespawn(p.id)
        app.scheduler.runOneShots()
        assertTrue(p.events.isEmpty())
    }

    @Test
    fun `request respawn without a handle does nothing`() {
        val app = TestApp()
        app.release.requestRespawn(Uuid.random())
        app.scheduler.runOneShots()
        assertTrue(app.logger.records.isEmpty())
    }

    @Test
    fun `match finish returns players to their backed up positions`() {
        val app = TestApp(requiredWins = 1)
        val backedUp = WorldPosition.new("world", 4.0, 64.0, 4.0)
        app.equipment.returnPosition = backedUp
        val (p1, p2) = app.startMatch()

        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))

        assertEquals(backedUp, p1.teleports.last())
        assertEquals(backedUp, p2.teleports.last())
    }

    @Test
    fun `final defeat by death waits for respawn completion before restoring`() {
        val app = TestApp(requiredWins = 1)
        val (_, p2) = app.startMatch()
        p2.dead = true

        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        assertTrue(app.equipment.restored.none { it.playerId == p2.id })

        app.scheduler.runOneShots()

        assertEquals(listOf("respawn", "extinguish", "restore", "teleport"), p2.events.takeLast(4))
        assertTrue(app.equipment.storedBackups.isEmpty())
    }

    @Test
    fun `manual respawn before the forced tick restores the final loser exactly once`() {
        val app = TestApp(requiredWins = 1)
        val (_, p2) = app.startMatch()
        p2.dead = true

        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        p2.respawn()
        assertEquals(1, app.equipment.restored.count { it.playerId == p2.id })

        app.scheduler.runOneShots()

        assertEquals(1, app.equipment.restored.count { it.playerId == p2.id })
        assertTrue(app.equipment.storedBackups.isEmpty())
    }

    @Test
    fun `respawn restoration allows one hardcore spectator override`() {
        val app = TestApp(requiredWins = 1)
        val (_, p2) = app.startMatch()
        p2.dead = true

        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        assertFalse(app.release.consumeHardcoreSpectatorOverride(p2.id))

        p2.respawn()

        assertTrue(app.release.consumeHardcoreSpectatorOverride(p2.id))
        assertFalse(app.release.consumeHardcoreSpectatorOverride(p2.id))
    }

    @Test
    fun `a winner who rejoins before the deferred tick is not restored twice`() {
        val app = TestApp(requiredWins = 1)
        val (p1, p2) = app.startMatch()
        p1.dead = true
        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))

        p1.dead = false
        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(p1.id, p1.name, arenaId("arena1")))
        assertEquals(1, app.equipment.restored.count { it.playerId == p1.id })

        app.scheduler.runOneShots()
        assertEquals(1, app.equipment.restored.count { it.playerId == p1.id })
        assertTrue(app.presentation.fireworks.isEmpty())
        assertEquals(ArenaState.Kind.ONEMORE, app.state())
    }

    @Test
    fun `a deferred restore is skipped when the loser rejoins elsewhere`() {
        val app = TestApp(requiredWins = 1)
        val (p1, p2) = app.startMatch()
        p2.dead = true
        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        assertTrue(app.equipment.restored.isEmpty())

        val arena2 = app.newArena("arena2")
        p2.dead = false
        app.participation.join(p2.id, p2.name, arena2)
        assertEquals(1, app.equipment.restored.count { it.playerId == p2.id })
        app.scheduler.runOneShots()

        assertEquals(1, app.equipment.restored.count { it.playerId == p2.id })
        assertEquals(1, app.equipment.restored.count { it.playerId == p1.id })
        assertEquals(arena2, app.sessions.findArenaIdOf(p2.id))
    }

    @Test
    fun `forfeit restores an online loser and returns them to the backed up position`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()

        app.participation.quit(p2.id)

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(app.equipment.restored.any { it.playerId == p2.id })
        assertEquals(app.equipment.returnPosition, p2.teleports.last())
        assertTrue(app.presentation.fireworks.isEmpty())
    }

    @Test
    fun `a deferred restore still completes after the arena is removed`() {
        val app = TestApp(requiredWins = 1)
        val (_, p2) = app.startMatch()
        p2.dead = true
        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        assertNull(app.administration.remove("arena1"))

        app.scheduler.runOneShots()

        assertTrue("respawn" in p2.events)
        assertTrue(app.equipment.restored.isNotEmpty())
    }

    @Test
    fun `a deferred restore is skipped when the loser is restored during the respawn`() {
        val app = TestApp(requiredWins = 1)
        val (_, p2) = app.startMatch()
        p2.dead = true
        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        p2.onRespawn = {
            p2.onRespawn = null
            app.recovery.findPending(p2.id)?.let { app.recovery.restoreNow(p2, it) }
        }

        app.scheduler.runOneShots()

        assertTrue("respawn" in p2.events)
        assertEquals(1, app.equipment.restored.count { it.playerId == p2.id })
        assertNull(app.recovery.findPending(p2.id))
    }

    @Test
    fun `forfeit by an already offline loser skips the restore but still finishes the match`() {
        val app = TestApp()
        val (p1, p2) = app.startMatch()
        app.players.disconnect(p2)
        val events = p2.events.size

        app.participation.quit(p2.id)

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertEquals(events, p2.events.size)
        assertTrue(app.equipment.restored.any { it.playerId == p1.id })
    }

    @Test
    fun `forfeit with the loser's backup missing skips the restore`() {
        val app = TestApp()
        val (p1, p2) = app.startMatch()
        app.equipment.storedBackups.values.removeIf { it.playerId == p2.id }

        app.participation.quit(p2.id)

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(app.logger.reports.any { it.message.contains("without a pending backup") })
        assertTrue(app.equipment.restored.none { it.playerId == p2.id })
        assertTrue(app.equipment.restored.any { it.playerId == p1.id })
    }

    @Test
    fun `match finish warns when the winner's backup is missing`() {
        val app = TestApp(requiredWins = 1)
        val lobby = WorldPosition.new("world", 9.0, 64.0, 9.0)
        app.arenaRepository.lobbyPosition = lobby
        val (p1, p2) = app.startMatch()
        app.equipment.storedBackups.values.removeIf { it.playerId == p1.id }

        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        app.scheduler.runOneShots()

        assertTrue(app.logger.reports.any { it.message.contains("without a pending backup") })
        assertTrue(app.equipment.stripped.contains(p1.id))
        assertTrue(lobby in p1.teleports)
    }

    @Test
    fun `match finish warns and still respawns the loser when the loser's backup is missing`() {
        val app = TestApp(requiredWins = 1)
        val (_, p2) = app.startMatch()
        app.equipment.storedBackups.values.removeIf { it.playerId == p2.id }
        p2.dead = true

        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        app.scheduler.runOneShots()

        assertTrue(app.logger.reports.any { it.message.contains("without a pending backup") })
        assertTrue("respawn" in p2.events)
        assertTrue(app.equipment.stripped.contains(p2.id))
    }

    @Test
    fun `an aborted match still completes a pending deferred restore`() {
        val app = TestApp(requiredWins = 1)
        val (_, p2) = app.startMatch()
        p2.dead = true
        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))

        app.progression.abort(arenaId("arena1"))
        app.scheduler.runOneShots()

        assertTrue("respawn" in p2.events)
        assertEquals(1, app.equipment.restored.count { it.playerId == p2.id })
    }

    @Test
    fun `match finish clears potion effects of both participants`() {
        val app = TestApp(requiredWins = 1)
        val (p1, p2) = app.startMatch()
        p2.dead = true

        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        app.scheduler.runOneShots()

        assertTrue(p1.potionEffectsCleared > 0)
        assertTrue(p2.potionEffectsCleared > 0)
    }

    @Test
    fun `forfeit clears potion effects of an online loser`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()

        app.participation.quit(p2.id)

        assertTrue(p2.potionEffectsCleared > 0)
    }

    @Test
    fun `match finish clears potion effects even when the winner's backup is missing`() {
        val app = TestApp(requiredWins = 1)
        val (p1, p2) = app.startMatch()
        app.equipment.storedBackups.values.removeIf { it.playerId == p1.id }

        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        app.scheduler.runOneShots()

        assertTrue(app.equipment.stripped.contains(p1.id))
        assertTrue(p1.potionEffectsCleared > 0)
    }

    @Test
    fun `restorePending ignores a joined player`() {
        val app = TestApp()
        app.newArena()
        val p = app.players.add("Alice")
        app.participation.join(p.id, p.name, arenaId("arena1"))
        app.equipment.backupBeforeMatch(MatchId.new(), listOf(Participant.new(p.id, p.name)))

        app.release.restorePending(p.id)

        assertTrue(app.equipment.restored.isEmpty())
        assertTrue(app.equipment.resumedCorrections.isEmpty())
        assertNotNull(app.recovery.findPending(p.id))
    }

    @Test
    fun `restorePending without a pending backup does nothing`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        app.release.restorePending(p.id)
        assertTrue(app.equipment.restored.isEmpty())
        assertTrue(p.events.isEmpty())
    }

    @Test
    fun `restorePending resumes a vitals correction even without a pending backup`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        app.release.restorePending(p.id)
        assertEquals(listOf(p.id), app.equipment.resumedCorrections)
    }

    @Test
    fun `restorePending keeps the pending backup when no handle exists`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        app.equipment.seedBackup(BackupRef.new(MatchId.new(), p.id, p.name))
        app.players.disconnect(p)

        app.release.restorePending(p.id)

        assertTrue(app.equipment.restored.isEmpty())
        assertNotNull(app.recovery.findPending(p.id))
    }
}
