package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.fixtures.TestApp
import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.DefeatCause
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.PlayerMovement
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.domain.fixtures.arenaId
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class InventoryRecoveryServiceTest {

    private fun backupRef(id: Uuid, name: String, match: MatchId = MatchId.new()) = BackupRef.new(match, id, name)

    @Test
    fun `dead pending player respawns and restores before returning to the backed up position`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        p.dead = true
        app.equipment.seedBackup(backupRef(p.id, p.name))

        app.participation.restorePending(p.id)
        app.scheduler.runOneShots()

        assertEquals(listOf("respawn", "extinguish", "restore", "teleport"), p.events)
        assertEquals(listOf(app.equipment.returnPosition), p.teleports)
        assertNull(app.recovery.findPending(p.id))
    }

    @Test
    fun `restoreNow leaves a dead player's backup unconsumed`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        p.dead = true
        val ref = backupRef(p.id, p.name)
        app.equipment.seedBackup(ref)

        assertNull(app.recovery.restoreNow(p, ref))

        assertTrue(app.equipment.restored.isEmpty())
        assertEquals(ref, app.recovery.findPending(p.id))
    }

    @Test
    fun `reload sweep does not reconsume a dead player's restored backup`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        p2.dead = true
        app.lifecycle.shutdown()

        app.lifecycle.load()
        assertTrue(app.equipment.restored.none { it.playerId == p2.id })

        p2.respawn()
        assertEquals(1, app.equipment.restored.count { it.playerId == p2.id })
        app.lifecycle.load()
        assertEquals(1, app.equipment.restored.count { it.playerId == p2.id })
    }

    @Test
    fun `pending login recovery without a lobby still returns to the backed up position`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        app.equipment.seedBackup(backupRef(p.id, p.name))

        app.participation.restorePending(p.id)

        assertEquals(1, app.equipment.restored.size)
        assertNull(app.recovery.findPending(p.id))
        assertEquals(listOf(app.equipment.returnPosition), p.teleports)
    }

    @Test
    fun `pending login recovery applies the backed up movement`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        val movement = PlayerMovement(0.3, 0.4, -0.5, 2.5f)
        app.equipment.returnMovement = movement
        app.equipment.seedBackup(backupRef(p.id, p.name))

        app.participation.restorePending(p.id)

        assertEquals(listOf(movement), p.movements)
    }

    @Test
    fun `failed return teleport falls back to the lobby without applying movement`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        val lobby = WorldPosition.new("world", 9.0, 64.0, 9.0)
        app.arenaRepository.lobbyPosition = lobby
        app.equipment.returnMovement = PlayerMovement(0.3, 0.4, -0.5, 2.5f)
        app.equipment.seedBackup(backupRef(p.id, p.name))
        p.teleportSucceeds = false
        var teleportAttempts = 0
        p.onTeleport = {
            teleportAttempts++
            p.teleportSucceeds = teleportAttempts > 1
        }

        app.participation.restorePending(p.id)

        assertEquals(listOf(app.equipment.returnPosition, lobby), p.teleports)
        assertTrue(p.movements.isEmpty())
    }

    @Test
    fun `shutdown retains pending records when the backup listing fails`() {
        val app = TestApp()
        val ref = backupRef(Uuid.random(), "Alice")
        app.equipment.seedBackup(ref)
        app.equipment.failOnPendingRefs = PersistenceException("read failed")
        app.lifecycle.shutdown()
        assertTrue(app.logger.warnings.any { it.contains("Could not list pending backups") })
        assertEquals(ref, app.equipment.findPending(ref.playerId))
    }

    @Test
    fun `dead loser who quits before respawn restores once after rejoin`() {
        val app = TestApp(requiredWins = 1)
        val (p1, p2) = app.startMatch()
        p2.dead = true
        app.participation.defeat(p2.id, DefeatCause.DEATH)
        assertEquals(ArenaState.Kind.WAITING, app.state())

        val pending = app.recovery.findPending(p2.id)
        assertNotNull(pending)
        app.players.disconnect(p2)
        app.players.quittingScope(p2) {
            app.participation.quit(p2.id)
        }
        assertTrue(app.equipment.restored.isEmpty())
        assertEquals(pending, app.recovery.findPending(p2.id))

        p2.online = true
        app.participation.restorePending(p2.id)
        app.scheduler.runOneShots()
        assertEquals(1, app.equipment.restored.count { it.playerId == p1.id })
        assertEquals(1, app.equipment.restored.count { it.playerId == p2.id })
        assertTrue(app.equipment.storedBackups.isEmpty())
    }

    @Test
    fun `deferred restore after final death respawns before restoring`() {
        val app = TestApp(requiredWins = 1)
        val (_, p2) = app.startMatch()
        p2.dead = true
        app.participation.defeat(p2.id, DefeatCause.DEATH)
        app.scheduler.runOneShots()
        assertEquals(listOf("respawn", "extinguish", "restore", "teleport"), p2.events.takeLast(4))
        assertTrue(app.equipment.storedBackups.isEmpty())
    }

    @Test
    fun `no backup means no restore and no fallback`() {
        val app = TestApp()
        app.newArena()
        val p1 = app.players.add("Alice")
        app.participation.join(p1.id, p1.name, arenaId("arena1"))
        app.players.disconnect(p1)
        app.players.quittingScope(p1) {
            app.participation.quit(p1.id)
        }
        assertTrue(app.equipment.restored.isEmpty())
        assertNull(app.recovery.findPending(p1.id))
    }

    @Test
    fun `offline participant retains pending restore for next login`() {
        val app = TestApp()
        val lobby = WorldPosition.new("world", 9.0, 64.0, 9.0)
        app.arenaRepository.lobbyPosition = lobby
        val (_, p2) = app.startMatch()
        app.players.disconnect(p2)
        app.progression.abort(arenaId("arena1"))
        assertEquals(1, app.equipment.restored.size)
        assertEquals(1, app.equipment.storedBackups.size)

        p2.online = true
        app.participation.restorePending(p2.id)
        assertEquals(2, app.equipment.restored.size)
        assertTrue(app.equipment.storedBackups.isEmpty())
        assertNull(app.recovery.findPending(p2.id))
        assertEquals(app.equipment.returnPosition, p2.teleports.last())
    }

    @Test
    fun `name collision does not restore but renamed uuid does`() {
        val app = TestApp()
        val original = app.players.add("Alice")
        val ref = backupRef(original.id, "Alice")
        app.equipment.seedBackup(ref)

        val squatter = app.players.add("Alice")
        app.participation.restorePending(squatter.id)
        assertTrue(app.equipment.restored.isEmpty())

        val renamed = app.players.add("Alice2", original.id)
        app.participation.restorePending(renamed.id)
        assertEquals(1, app.equipment.restored.size)
        assertTrue(app.equipment.storedBackups.isEmpty())
    }

    @Test
    fun `discard failure keeps disk record but completes restore`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        val ref = backupRef(p.id, "Alice")
        app.equipment.seedBackup(ref)
        app.equipment.failOnDiscard = true

        app.participation.restorePending(p.id)
        assertEquals(1, app.equipment.restored.size)
        assertTrue(app.equipment.storedBackups.containsKey(ref.backupId))
        assertTrue(app.logger.reports.any { it.message.contains("Could not discard") })
    }

    @Test
    fun `custody tracks the open backup record`() {
        val app = TestApp()
        val p = app.players.add("Alice")

        assertFalse(app.recovery.custodyOutstanding(p.id))

        app.recovery.backupBeforeMatch(listOf(Participant.new(p.id, p.name)))
        assertTrue(app.recovery.custodyOutstanding(p.id))

        app.participation.restorePending(p.id)

        assertFalse(app.recovery.custodyOutstanding(p.id))
    }

    @Test
    fun `custody treats a store read failure as free`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        app.equipment.seedBackup(backupRef(p.id, p.name))
        app.equipment.failOnFindPending = PersistenceException("read failed")

        assertFalse(app.recovery.custodyOutstanding(p.id))
        assertTrue(app.logger.warnings.any { it.contains("Could not check custody") })
    }

    @Test
    fun `restore failure retains the pending backup and record`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        val ref = backupRef(p.id, "Alice")
        app.equipment.seedBackup(ref)
        app.equipment.failOnRestore = true

        app.participation.restorePending(p.id)
        assertTrue(app.equipment.restored.isEmpty())
        assertNotNull(app.recovery.findPending(p.id))
        assertTrue(p.teleports.isEmpty())
        app.equipment.failOnRestore = false
        app.participation.restorePending(p.id)
        assertEquals(1, app.equipment.restored.size)
        assertEquals(listOf(app.equipment.returnPosition), p.teleports)
    }

    @Test
    fun `restore failure returns recovery rejection and keeps the pending backup`() {
        val app = TestApp()
        val arenaId = app.newArena()
        val p = app.players.add("Alice")
        val ref = backupRef(p.id, p.name)
        app.equipment.seedBackup(ref)
        val pending = assertNotNull(app.recovery.findPending(p.id))
        app.equipment.failOnRestore = true

        assertEquals(JoinOutput.RestorePending, app.participation.join(p.id, p.name, arenaId))

        assertNull(app.sessions.findArenaIdOf(p.id))
        assertTrue(app.sessions.findMatch(arenaId)!!.participants.isEmpty())
        assertEquals(pending, app.recovery.findPending(p.id))
        assertTrue(app.equipment.storedBackups.containsKey(ref.backupId))
    }

    @Test
    fun `vitals correction failure is logged without breaking the rejoin flow`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        val ref = backupRef(p.id, "Alice")
        app.equipment.seedBackup(ref)
        app.equipment.failOnRestoreVitalsCorrection = true

        app.participation.restorePending(p.id)

        assertEquals(1, app.equipment.restored.size)
        assertNull(app.recovery.findPending(p.id))
    }

    @Test
    fun `stale deferred callback after abort cannot reapply`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        p2.dead = true
        app.participation.defeat(p2.id, DefeatCause.DEATH)
        val applies = app.equipment.kitApplies.count { it.second == p2.id }
        app.progression.abort(arenaId("arena1"))
        app.scheduler.runOneShots()
        val p2Restores = app.equipment.restored.count { it.playerId == p2.id }
        assertEquals(1, p2Restores)
        assertEquals(applies, app.equipment.kitApplies.count { it.second == p2.id })
        assertEquals(ArenaState.Kind.WAITING, app.state())
    }

    @Test
    fun `pending backup survives abort and completes on rejoin`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        p2.dead = true
        app.participation.defeat(p2.id, DefeatCause.DEATH)
        app.players.disconnect(p2)
        app.scheduler.runOneShots()
        assertNotNull(app.recovery.findPending(p2.id))

        app.scheduler.tick()
        assertEquals(ArenaState.Kind.WAITING, app.state())
        assertNotNull(app.recovery.findPending(p2.id))
        assertNull(app.sessions.findArenaIdOf(p2.id))

        p2.online = true
        p2.dead = false
        app.participation.restorePending(p2.id)
        assertTrue(app.equipment.restored.any { it.playerId == p2.id })
        assertNull(app.recovery.findPending(p2.id))
    }

    @Test
    fun `shutdown leaves dead player backups unconsumed until respawn`() {
        val app = TestApp()
        val (p1, p2) = app.startMatch()
        p2.dead = true
        app.lifecycle.shutdown()
        assertTrue(app.equipment.restored.any { it.playerId == p1.id })
        assertTrue(app.equipment.restored.none { it.playerId == p2.id })
        assertEquals(1, app.equipment.storedBackups.size)
        assertNull(app.recovery.findPending(p1.id))
        assertNotNull(app.recovery.findPending(p2.id))

        p2.respawn()

        assertEquals(1, app.equipment.restored.count { it.playerId == p2.id })
        assertTrue(app.equipment.storedBackups.isEmpty())
    }

    @Test
    fun `shutdown returns restored online players to their backed up positions`() {
        val app = TestApp()
        val (p1, p2) = app.startMatch()

        app.lifecycle.shutdown()

        assertEquals(app.equipment.returnPosition, p1.teleports.last())
        assertEquals(app.equipment.returnPosition, p2.teleports.last())
    }

    @Test
    fun `failed restore during finish strips match items and returns to the lobby`() {
        val app = TestApp(requiredWins = 1)
        val lobby = WorldPosition.new("world", 9.0, 64.0, 9.0)
        app.arenaRepository.lobbyPosition = lobby
        val (p1, p2) = app.startMatch()
        app.equipment.failOnRestore = true

        app.participation.defeat(p2.id, DefeatCause.FALL)
        app.scheduler.runOneShots()

        assertEquals(setOf(p1.id, p2.id), app.equipment.stripped.toSet())
        assertTrue(lobby in p1.teleports)
        assertTrue(lobby in p2.teleports)
        assertNotNull(app.recovery.findPending(p1.id))
        assertNotNull(app.recovery.findPending(p2.id))
        assertTrue(app.logger.reports.any { it.message.contains("match items removed") })
    }

    @Test
    fun `lobby teleport goes to the stored position`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        val lobby = WorldPosition.new("world", 9.0, 64.0, 9.0)
        app.arenaRepository.lobbyPosition = lobby

        app.recovery.teleportLobby(p)

        assertEquals(listOf(lobby), p.teleports)
    }

    @Test
    fun `lobby teleport read failure only warns`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        app.arenaRepository.lobbyPosition = WorldPosition.new("world", 9.0, 64.0, 9.0)
        app.arenaRepository.failOnLobbyRead = true

        app.recovery.teleportLobby(p)

        assertTrue(p.teleports.isEmpty())
        assertTrue(app.logger.warnings.any { it.contains("Could not read the lobby") })
    }

    @Test
    fun `missing lobby skips the fallback teleport with a warning`() {
        val app = TestApp(requiredWins = 1)
        val (p1, p2) = app.startMatch()
        app.equipment.failOnRestore = true

        app.participation.defeat(p2.id, DefeatCause.FALL)
        app.scheduler.runOneShots()
        assertTrue(app.logger.warnings.count { it.contains("Lobby is not set") } >= 1)
        assertNotNull(app.recovery.findPending(p1.id))
    }

    @Test
    fun `dead player record is retained when post-respawn restore fails`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        p2.dead = true
        app.equipment.failOnRestore = true
        app.lifecycle.shutdown()

        p2.respawn()

        assertTrue(app.logger.reports.any { it.message.contains("Could not restore inventory") })
        assertNotNull(app.recovery.findPending(p2.id))
    }

    @Test
    fun `quit by an unjoined player with a pending backup restores at quit`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        app.equipment.seedBackup(backupRef(p.id, p.name))
        app.players.disconnect(p)
        app.players.quittingScope(p) {
            app.participation.quit(p.id)
        }
        assertTrue(app.equipment.restored.any { it.playerId == p.id })
        assertNull(app.recovery.findPending(p.id))
    }

    @Test
    fun `quit with a pending backup but no handle keeps the restore`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        app.equipment.seedBackup(backupRef(p.id, p.name))
        app.players.disconnect(p)

        app.participation.quit(p.id)

        assertTrue(app.equipment.restored.isEmpty())
        assertNotNull(app.recovery.findPending(p.id))
    }

    @Test
    fun `a stale pending backup cannot be restored`() {
        val app = TestApp()
        val p = app.players.add("Alice")
        val participant = Participant.new(p.id, p.name)
        app.recovery.backupBeforeMatch(listOf(participant))
        val stale = app.recovery.findPending(p.id)!!
        app.recovery.backupBeforeMatch(listOf(participant))

        assertNull(app.recovery.restoreNow(p, stale))

        assertTrue(app.equipment.restored.isEmpty())
        assertNotNull(app.recovery.findPending(p.id))
    }

    @Test
    fun `finished match returns players to their backed up positions`() {
        val app = TestApp(requiredWins = 1)
        val (p1, p2) = app.startMatch()

        app.participation.defeat(p2.id, DefeatCause.FALL)
        app.scheduler.runOneShots()

        assertTrue(app.equipment.returnPosition in p1.teleports)
        assertTrue(app.equipment.returnPosition in p2.teleports)
    }

    @Test
    fun `shutdown keeps the record for an offline pending player`() {
        val app = TestApp()
        val (_, p2) = app.startMatch()
        app.players.disconnect(p2)
        app.lifecycle.shutdown()
        assertTrue(app.equipment.restored.none { it.playerId == p2.id })
        assertEquals(1, app.equipment.storedBackups.size)
        assertNotNull(app.recovery.findPending(p2.id))
    }

    @Test
    fun `dead pending holder cannot join until restored`() {
        val app = TestApp()
        app.newArena()
        val p = app.players.add("Alice")
        val ref = backupRef(p.id, "Alice")
        app.equipment.seedBackup(ref)

        p.dead = true
        assertEquals(JoinOutput.Rejected, app.participation.join(p.id, p.name, arenaId("arena1")))
        assertNull(app.sessions.findArenaIdOf(p.id))
        p.dead = false
        assertEquals(JoinOutput.JoinedWaiting, app.participation.join(p.id, p.name, arenaId("arena1")))
        assertTrue(app.equipment.restored.any { it.playerId == p.id })
        assertTrue(app.equipment.storedBackups.isEmpty())
    }
}
