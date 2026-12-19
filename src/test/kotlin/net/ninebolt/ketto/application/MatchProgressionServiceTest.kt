package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.fixtures.TestApp
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.BlockPosition
import net.ninebolt.ketto.domain.DefeatCause
import net.ninebolt.ketto.domain.SpawnSlot
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.domain.fixtures.arenaId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class MatchProgressionServiceTest {

    @Test
    fun `request respawn revives a dead handle on the next tick`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        p.dead = true
        app.participation.requestRespawn(p.id)
        app.scheduler.runOneShots()
        assertTrue("respawn" in p.events)
        assertFalse(p.dead)
    }

    @Test
    fun `request respawn leaves an alive handle untouched`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        app.participation.requestRespawn(p.id)
        app.scheduler.runOneShots()
        assertTrue(p.events.isEmpty())
    }

    @Test
    fun `request respawn without a handle does nothing`() {
        val app = TestApp()
        app.participation.requestRespawn(Uuid.random())
        app.scheduler.runOneShots()
        assertTrue(app.logger.records.isEmpty())
    }

    @Test
    fun `abort on an unknown arena is a no-op`() {
        val app = TestApp()
        app.progression.abort(arenaId("nope"))
        assertTrue(app.scheduler.timers.isEmpty())
        assertTrue(app.presentation.signUpdates.isEmpty())
        assertTrue(app.logger.records.isEmpty())
    }

    @Test
    fun `disabling an active match returns both players to their backed up positions`() {
        val app = TestApp()
        val (p1, p2) = app.startMatch()

        assertNull(app.administration.disable("arena1"))

        assertEquals(app.equipment.returnPosition, p1.teleports.last())
        assertEquals(app.equipment.returnPosition, p2.teleports.last())
    }

    @Test
    fun `match finish returns players to their backed up positions`() {
        val app = TestApp(requiredWins = 1)
        val backedUp = WorldPosition.new("world", 4.0, 64.0, 4.0)
        app.equipment.returnPosition = backedUp
        val (p1, p2) = app.startMatch()

        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        app.scheduler.runOneShots()

        assertEquals(backedUp, p1.teleports.last())
    }

    @Test
    fun `round end discards arena kit residue`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()

        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))

        assertEquals(listOf(arenaId("arena1")), app.equipment.discardedResidues)
    }

    @Test
    fun `match finish discards arena kit residue`() {
        val app = TestApp(requiredWins = 1)
        val (_, p2) = app.startMatch()

        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))

        assertEquals(listOf(arenaId("arena1")), app.equipment.discardedResidues)
    }

    @Test
    fun `abort discards arena kit residue`() {
        val app = TestApp()
        app.startMatch()

        app.progression.abort(arenaId("arena1"))

        assertEquals(listOf(arenaId("arena1")), app.equipment.discardedResidues)
    }

    @Test
    fun `aborting an active match returns a dead participant to the backed up position after respawn`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        p2.dead = true

        app.progression.abort(arenaId("arena1"))
        app.scheduler.runOneShots()

        assertTrue("respawn" in p2.events)
        assertEquals(app.equipment.returnPosition, p2.teleports.last())
    }

    @Test
    fun `round win with the winner offline skips the winner rearm and teleport`() {
        val app = TestApp()
        val (p1, p2) = app.startMatch()
        app.players.disconnect(p1)

        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))

        assertEquals(1, app.equipment.kitApplies.count { it.second == p1.id })
        assertEquals(1, p1.teleports.size)
        assertEquals(1, app.presentation.roundEndSounds.size)
        assertEquals(2, app.equipment.kitApplies.count { it.second == p2.id })

        app.scheduler.tick()
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(app.equipment.restored.any { it.playerId == p2.id })
    }

    @Test
    fun `round win with the loser offline enters round countdown without a sound`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        app.players.disconnect(p2)

        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))

        assertTrue(app.presentation.roundEndSounds.isEmpty())
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, app.state())

        app.scheduler.tick()
        assertEquals(ArenaState.Kind.WAITING, app.state())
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
        assertFalse(app.progression.consumeHardcoreSpectatorOverride(p2.id))

        p2.respawn()

        assertTrue(app.progression.consumeHardcoreSpectatorOverride(p2.id))
        assertFalse(app.progression.consumeHardcoreSpectatorOverride(p2.id))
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
    fun `quit by an offline loser finishes the match and keeps their pending backup`() {
        val app = TestApp()
        val (p1, p2) = app.startMatch()
        app.players.disconnect(p2)

        app.participation.quit(p2.id)

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(app.equipment.restored.any { it.playerId == p1.id })
        assertTrue(app.equipment.restored.none { it.playerId == p2.id })
        assertNotNull(app.recovery.findPending(p2.id))
        assertEquals(1, app.statsRepository.stats[p1.id]?.wins)
        assertEquals(1, app.statsRepository.stats[p2.id]?.losses)
    }

    @Test
    fun `match results accumulate in persisted stats across matches`() {
        val app = TestApp(requiredWins = 1)
        val (p1, p2) = app.startMatch()
        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))

        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(p1.id, p1.name, arenaId("arena1")))
        assertEquals(JoinOutput.JoinedStarting, app.participation.join(p2.id, p2.name, arenaId("arena1")))
        app.scheduler.tick(6)
        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))

        assertEquals(2, app.statsRepository.stats[p1.id]?.wins)
        assertEquals(2, app.statsRepository.stats[p2.id]?.losses)
    }

    @Test
    fun `the countdown aborts before backups when a spawn world is unloaded`() {
        val app = TestApp()
        val (p1, p2) = app.joinedTwo()
        app.administration.setSpawn(
            arenaId("arena1"),
            SpawnSlot.SECOND,
            WorldPosition.new("spawn2-world", 2.0, 64.0, 2.0),
        )

        app.scheduler.tick()
        app.worlds.unloaded += "spawn2-world"
        app.scheduler.tick(5)

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertEquals(0, app.equipment.backupCalls)
        assertTrue(app.equipment.kitApplies.isEmpty())
        assertTrue(p1.teleports.isEmpty())
        assertTrue(p2.teleports.isEmpty())
        assertTrue(app.presentation.matchStarts.isEmpty())
        assertTrue(app.presentation.scoreboards.isEmpty())
        assertTrue(app.logger.warnings.any { it.contains("not loaded") })
    }

    @Test
    fun `the countdown waits while the first player is dead`() {
        val app = TestApp()
        val (p1, _) = app.joinedTwo()
        app.scheduler.tick(5)
        p1.dead = true
        app.scheduler.tick()
        assertEquals(ArenaState.Kind.COUNTDOWN, app.state())
        assertEquals(0, app.equipment.backupCalls)

        p1.dead = false
        app.scheduler.tick()
        assertEquals(ArenaState.Kind.INGAME, app.state())
    }

    @Test
    fun `the countdown waits while the second player is dead`() {
        val app = TestApp()
        val (_, p2) = app.joinedTwo()
        app.scheduler.tick(5)
        p2.dead = true
        app.scheduler.tick()
        assertEquals(ArenaState.Kind.COUNTDOWN, app.state())
        assertEquals(0, app.equipment.backupCalls)

        p2.dead = false
        app.scheduler.tick()
        assertEquals(ArenaState.Kind.INGAME, app.state())
    }

    @Test
    fun `the countdown aborts when the first participant disconnects`() {
        val app = TestApp()
        val (p1, _) = app.joinedTwo()
        app.scheduler.tick(2)
        app.players.disconnect(p1)
        app.scheduler.tick()
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(app.equipment.kitApplies.isEmpty())
    }

    @Test
    fun `aborting before backups defers a dead participant without a pending backup`() {
        val app = TestApp()
        val (p1, _) = app.joinedTwo()
        p1.dead = true

        app.progression.abort(arenaId("arena1"))

        assertTrue(app.equipment.restored.isEmpty())
        assertFalse(p1.id in app.equipment.stripped)
        app.scheduler.runOneShots()
        assertTrue("respawn" in p1.events)
        assertTrue(app.equipment.restored.isEmpty())
    }

    @Test
    fun `a deferred loser rearm is skipped once the match is aborted`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        p2.dead = true
        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        val applies = app.equipment.kitApplies.count { it.second == p2.id }

        app.progression.abort(arenaId("arena1"))
        val teleports = p2.teleports.size
        app.scheduler.runOneShots()

        assertEquals(applies, app.equipment.kitApplies.count { it.second == p2.id })
        assertEquals(teleports + 1, p2.teleports.size)
    }

    @Test
    fun `a deferred loser rearm is skipped when the loser is gone`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        p2.dead = true
        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        val applies = app.equipment.kitApplies.count { it.second == p2.id }
        val teleports = p2.teleports.size

        app.players.disconnect(p2)
        app.scheduler.runOneShots()

        assertEquals(applies, app.equipment.kitApplies.count { it.second == p2.id })
        assertEquals(teleports, p2.teleports.size)
    }

    @Test
    fun `a deferred loser rearm is skipped while the loser is quitting`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        p2.dead = true
        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        val applies = app.equipment.kitApplies.count { it.second == p2.id }
        val teleports = p2.teleports.size

        app.players.disconnect(p2)
        app.players.quittingScope(p2) {
            app.scheduler.runOneShots()
        }

        assertEquals(applies, app.equipment.kitApplies.count { it.second == p2.id })
        assertEquals(teleports, p2.teleports.size)
    }

    @Test
    fun `a deferred loser rearm is skipped when the arena is removed`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        p2.dead = true
        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        val applies = app.equipment.kitApplies.count { it.second == p2.id }

        assertNull(app.administration.remove("arena1"))
        app.scheduler.runOneShots()

        assertEquals(applies, app.equipment.kitApplies.count { it.second == p2.id })
        assertNull(app.participation.findMatchIn("arena1"))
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
    fun `the countdown aborts when the second participant disconnects`() {
        val app = TestApp()
        val (_, p2) = app.joinedTwo()
        app.scheduler.tick(2)
        app.players.disconnect(p2)
        app.scheduler.tick()
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(app.equipment.kitApplies.isEmpty())
    }

    @Test
    fun `a deferred loser rearm runs while the round still waits`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        p2.dead = true
        assertTrue(app.participation.defeat(p2.id, DefeatCause.DEATH))
        val applies = app.equipment.kitApplies.count { it.second == p2.id }
        val teleports = p2.teleports.size

        app.scheduler.runOneShots()

        assertTrue("respawn" in p2.events)
        assertEquals(applies + 1, app.equipment.kitApplies.count { it.second == p2.id })
        assertEquals(teleports + 1, p2.teleports.size)
    }

    @Test
    fun `a stale countdown tick after the match began only cancels itself`() {
        val app = TestApp()
        app.joinedTwo()
        val timer = app.scheduler.timers.last()
        app.scheduler.tick(6)
        assertEquals(ArenaState.Kind.INGAME, app.state())

        timer.run()

        assertTrue(timer.cancelled)
        assertEquals(ArenaState.Kind.INGAME, app.state())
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
    fun `a countdown cancels itself once the arena is removed`() {
        val app = TestApp()
        app.joinedTwo()
        val timer = app.scheduler.timers.last()
        assertNull(app.administration.remove("arena1"))

        timer.run()

        assertTrue(timer.cancelled)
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
        assertTrue(app.equipment.restored.isNotEmpty())
    }

    @Test
    fun `disabling the arena during the match start teleport does not present the match`() {
        val app = TestApp()
        val (p1, p2) = app.joinedTwo()
        p1.onTeleport = {
            p1.onTeleport = null
            app.administration.disable("arena1")
        }

        app.scheduler.tick(6)

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(p1.teleports.isNotEmpty())
        assertTrue(p2.teleports.isEmpty())
        assertTrue(app.presentation.matchStarts.isEmpty())
        assertTrue(app.presentation.scoreboards.isEmpty())
        assertTrue(app.equipment.restored.any { it.playerId == p1.id })
        assertTrue(app.equipment.restored.any { it.playerId == p2.id })
        assertTrue(app.logger.reports.isEmpty())
    }

    @Test
    fun `disabling the arena during the last match start teleport aborts instead of beginning`() {
        val app = TestApp()
        val (p1, p2) = app.joinedTwo()
        p2.onTeleport = {
            p2.onTeleport = null
            app.administration.disable("arena1")
        }

        app.scheduler.tick(6)

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(p1.teleports.isNotEmpty())
        assertTrue(p2.teleports.isNotEmpty())
        assertTrue(app.presentation.matchStarts.isEmpty())
        assertTrue(app.presentation.scoreboards.isEmpty())
        assertTrue(app.equipment.restored.any { it.playerId == p1.id })
        assertTrue(app.equipment.restored.any { it.playerId == p2.id })
        assertTrue(app.logger.reports.isEmpty())
    }

    @Test
    fun `removing the arena during the last match start teleport stops without an error`() {
        val app = TestApp()
        val (p1, p2) = app.joinedTwo()
        p2.onTeleport = {
            p2.onTeleport = null
            assertNull(app.administration.remove("arena1"))
        }

        app.scheduler.tick(6)

        assertTrue(p1.teleports.isNotEmpty())
        assertTrue(p2.teleports.isNotEmpty())
        assertTrue(app.presentation.matchStarts.isEmpty())
        assertTrue(app.equipment.restored.any { it.playerId == p1.id })
        assertTrue(app.equipment.restored.any { it.playerId == p2.id })
        assertTrue(app.logger.reports.isEmpty())
        assertNull(app.participation.findMatchIn("arena1"))
    }

    @Test
    fun `a participant quitting during the match start teleport aborts and restores the opponent`() {
        val app = TestApp()
        val (p1, p2) = app.joinedTwo()
        p1.onTeleport = {
            p1.onTeleport = null
            app.players.quittingScope(p1) { app.participation.quit(p1.id) }
            app.players.disconnect(p1)
        }

        app.scheduler.tick(6)

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertTrue(p2.teleports.isEmpty())
        assertTrue(app.equipment.restored.any { it.playerId == p2.id })
        assertNull(app.recovery.findPending(p2.id))
        assertNotNull(app.recovery.findPending(p1.id))
        assertTrue(app.presentation.matchStarts.isEmpty())
        assertTrue(app.logger.reports.isEmpty())
    }

    @Test
    fun `removing the arena during the match start teleport stops without an error`() {
        val app = TestApp()
        val (p1, p2) = app.joinedTwo()
        p1.onTeleport = {
            p1.onTeleport = null
            assertNull(app.administration.remove("arena1"))
        }

        app.scheduler.tick(6)

        assertTrue(app.logger.reports.isEmpty())
        assertTrue(p2.teleports.isEmpty())
        assertTrue(app.equipment.restored.any { it.playerId == p1.id })
        assertTrue(app.equipment.restored.any { it.playerId == p2.id })
        assertNull(app.participation.findMatchIn("arena1"))
    }

    @Test
    fun `aborting during a round end teleport does not refresh a stale sign`() {
        val app = TestApp()
        val (_, p2) = app.joinedTwo()
        app.signService.setSign(arenaId("arena1"), BlockPosition.new("world", 3, 64, 3))
        app.scheduler.tick(6)
        assertEquals(ArenaState.Kind.INGAME, app.state())
        p2.onTeleport = {
            p2.onTeleport = null
            app.progression.abort(arenaId("arena1"))
        }

        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))
        app.scheduler.tick()

        assertEquals(ArenaState.Kind.WAITING, app.presentation.signUpdates.last().third)
        assertTrue(app.scheduler.timers.all { it.cancelled })
    }

    @Test
    fun `a failing round countdown tick aborts and releases both participants`() {
        val app = TestApp()
        val (p1, p2) = app.startMatch()
        assertTrue(app.participation.defeat(p2.id, DefeatCause.FALL))
        assertEquals(ArenaState.Kind.ROUNDCOUNTDOWN, app.state())

        app.equipment.failOnApplyAt = app.equipment.applyCalls + 1
        app.scheduler.tick()

        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertNull(app.sessions.findArenaIdOf(p1.id))
        assertNull(app.sessions.findArenaIdOf(p2.id))
        assertEquals(2, app.equipment.restored.size)
        assertTrue(app.logger.reports.any { it.message.contains("Countdown tick failed") })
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
}
