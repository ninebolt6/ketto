package net.ninebolt.ketto.application.fixtures

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.InventoryBackupPort
import net.ninebolt.ketto.application.port.KitPort
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.ReturnState
import net.ninebolt.ketto.application.port.StoredBackup
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.MatchId
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.PlayerMovement
import net.ninebolt.ketto.domain.WorldPosition
import kotlin.uuid.Uuid

class FakeEquipment(var players: FakePlayers? = null) :
    KitPort,
    InventoryBackupPort {
    val storedBackups = linkedMapOf<Uuid, BackupRef>()
    val restored = mutableListOf<BackupRef>()
    val discarded = mutableListOf<BackupRef>()
    val kitApplies = mutableListOf<Pair<Arena.Id, Uuid>>()
    val savedKits = mutableListOf<Pair<Arena.Id, Uuid>>()
    val configuredKits = mutableSetOf<Arena.Id>()
    val forgottenKits = mutableListOf<Arena.Id>()
    val stripped = mutableListOf<Uuid>()
    val discardedResidues = mutableListOf<Arena.Id>()
    var backupCalls = 0
    var applyCalls = 0
    var failOnBackup: PersistenceException? = null
    var failOnApplyAt: Int = -1
    var failOnDiscard = false
    var failOnRestore = false
    var failOnPendingRefs: PersistenceException? = null
    var failOnFindPending: PersistenceException? = null
    var failOnInspectPending: PersistenceException? = null
    var failOnRestoreVitalsCorrection = false
    val resumedCorrections = mutableListOf<Uuid>()
    val unreadableBackups = mutableListOf<StoredBackup.Unreadable>()

    override fun backupBeforeMatch(match: MatchId, participants: List<Participant>): List<BackupRef> {
        backupCalls++
        failOnBackup?.let { throw it }
        return participants.map { p ->
            BackupRef.new(match, p.id, p.name)
        }.onEach(::putBackup)
    }

    var returnPosition: WorldPosition = WorldPosition.new("world", 0.0, 64.0, 0.0)
    var returnMovement: PlayerMovement = PlayerMovement(0.0, 0.0, 0.0, 0.0f)

    override fun restore(backup: BackupRef): ReturnState {
        if (failOnRestore) throw PersistenceException("restore failed")
        restored += backup
        players?.players?.get(backup.playerId)?.events?.add("restore")
        return ReturnState(returnPosition, returnMovement)
    }

    override fun discard(backup: BackupRef) {
        if (failOnDiscard) throw PersistenceException("discard failed")
        discarded += backup
        storedBackups.remove(backup.backupId)
    }

    override fun restoreVitalsCorrection(playerId: Uuid) {
        if (failOnRestoreVitalsCorrection) throw PersistenceException("vitals correction failed")
        resumedCorrections += playerId
    }

    override fun discardById(backupId: String): Boolean {
        val key = storedBackups.keys.firstOrNull { it.toString() == backupId }
        val unreadable = unreadableBackups.firstOrNull { it.backupId == backupId }
        if (key == null && unreadable == null) return false
        key?.let { storedBackups.remove(it) }
        unreadable?.let { unreadableBackups.remove(it) }
        return true
    }

    override fun findPending(playerId: Uuid): BackupRef? {
        failOnFindPending?.let { throw it }
        return storedBackups.values.firstOrNull { it.playerId == playerId }
    }

    override fun pendingRefs(): List<BackupRef> {
        failOnPendingRefs?.let { throw it }
        return storedBackups.values.toList()
    }

    override fun inspectPending(): List<StoredBackup> {
        failOnInspectPending?.let { throw it }
        return storedBackups.values.map(StoredBackup::Valid) + unreadableBackups
    }

    fun seedBackup(ref: BackupRef) {
        putBackup(ref)
    }

    private fun putBackup(ref: BackupRef) {
        storedBackups.values.removeIf { it.playerId == ref.playerId }
        storedBackups[ref.backupId] = ref
    }

    override fun hasKit(arena: Arena.Id): Boolean = arena in configuredKits

    override fun applyKit(arena: Arena.Id, playerId: Uuid) {
        applyCalls++
        if (applyCalls == failOnApplyAt) throw PersistenceException("kit apply failed")
        kitApplies += arena to playerId
    }

    override fun saveKit(arena: Arena.Id, playerId: Uuid) {
        savedKits += arena to playerId
        configuredKits += arena
    }

    override fun forgetKit(arena: Arena.Id) {
        forgottenKits += arena
        configuredKits -= arena
    }

    override fun stripKit(playerId: Uuid) {
        stripped += playerId
    }

    override fun discardArenaKitResidue(arena: Arena.Id) {
        discardedResidues += arena
    }
}
