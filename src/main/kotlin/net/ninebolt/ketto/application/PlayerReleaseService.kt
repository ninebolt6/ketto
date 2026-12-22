package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.PlayerHandle
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.uuid.Uuid

class PlayerReleaseService(
    private val sessions: ArenaSessions,
    runtime: RuntimePorts,
    private val recovery: InventoryRecoveryService,
    private val logger: Logger,
) {
    private val kitPort = runtime.kit
    private val playerPort = runtime.player
    private val schedulerPort = runtime.scheduler
    private val presentationPort = runtime.presentation
    private val displayPort = runtime.display

    private val championFireworksAfterRespawn = mutableSetOf<Uuid>()
    private val hardcoreSpectatorOverrides = mutableSetOf<Uuid>()

    fun requestRespawn(playerId: Uuid) {
        schedulerPort.schedule(0) {
            playerPort.findHandle(playerId)?.takeIf { it.dead }?.respawn()
        }
    }

    fun restorePending(playerId: Uuid) {
        if (sessions.isJoined(playerId)) return
        recovery.restoreVitalsCorrection(playerId)
        val ref = recovery.findPending(playerId) ?: return
        val handle = playerPort.findHandle(playerId) ?: return
        if (handle.dead) {
            requestRespawn(playerId)
        } else {
            recovery.restoreNow(handle, ref)?.let { recovery.teleportBack(handle, it.returnState) }
        }
    }

    fun respawned(playerId: Uuid) {
        if (sessions.isJoined(playerId)) return
        val handle = playerPort.findHandle(playerId)?.takeIf { it.online && !it.dead } ?: return
        val championFirework = championFireworksAfterRespawn.remove(playerId)
        val restored = pendingOrNull(playerId)?.let { releaseNow(handle, it) } == true
        if (restored) {
            hardcoreSpectatorOverrides += playerId
            schedulerPort.schedule(0) { hardcoreSpectatorOverrides -= playerId }
        }
        if (championFirework) presentationPort.championFirework(playerId)
    }

    fun consumeHardcoreSpectatorOverride(playerId: Uuid): Boolean = hardcoreSpectatorOverrides.remove(playerId)

    internal fun pendingOrNull(playerId: Uuid): BackupRef? = try {
        recovery.findPending(playerId)
    } catch (e: PersistenceException) {
        logger.log(Level.SEVERE, "Could not read the pending backup for $playerId; treating it as missing", e)
        null
    }

    internal fun releaseAborted(playerId: Uuid, ref: BackupRef?, wasActive: Boolean) {
        val handle = playerPort.findHandle(playerId) ?: return
        if (handle.dead) {
            deferReleaseUntilRespawn(playerId, ref, stripWhenMissing = wasActive)
        } else if (wasActive) {
            releaseNow(handle, ref)
        } else {
            ref?.let { recovery.restoreNow(handle, it) }
        }
    }

    private fun releaseNow(handle: PlayerHandle, ref: BackupRef?): Boolean {
        handle.extinguishFire()
        val output = try {
            ref?.let { recovery.restoreNow(handle, it) }
        } catch (e: PersistenceException) {
            logger.log(
                Level.SEVERE,
                "Could not restore the inventory for ${handle.name} (${handle.id}); backup retained",
                e,
            )
            null
        }
        val restored = output != null
        if (!restored) {
            clearMatchState(handle)
            logger.severe(
                "Could not restore the inventory for ${handle.name} (${handle.id}); " +
                    "match items removed, any retained backup restores on next login",
            )
        }
        recovery.teleportBack(handle, output?.returnState)
        return restored
    }

    internal fun releaseNowOrAfterRespawn(playerId: Uuid, ref: BackupRef?, championFirework: Boolean = false) {
        val handle = playerPort.findHandle(playerId) ?: return
        if (handle.dead) {
            if (championFirework) championFireworksAfterRespawn += playerId
            deferReleaseUntilRespawn(playerId, ref)
            return
        }
        releaseNow(handle, ref)
        if (championFirework) presentationPort.championFirework(playerId)
    }

    internal fun releaseWinnerAfterDeath(playerId: Uuid, ref: BackupRef?) {
        val handle = playerPort.findHandle(playerId) ?: return
        if (handle.dead) {
            releaseNowOrAfterRespawn(playerId, ref, championFirework = true)
            return
        }
        schedulerPort.schedule(0) {
            if (ref != null && recovery.findPending(playerId) != ref) return@schedule
            if (playerPort.findHandle(playerId)?.online != true) return@schedule
            releaseNowOrAfterRespawn(playerId, ref, championFirework = true)
        }
    }

    internal fun deferReleaseUntilRespawn(
        playerId: Uuid,
        ref: BackupRef?,
        stripWhenMissing: Boolean = true,
    ) {
        if (ref == null && stripWhenMissing) playerPort.findHandle(playerId)?.let(::clearMatchState)
        requestRespawn(playerId)
    }

    private fun clearMatchState(handle: PlayerHandle) {
        try {
            kitPort.stripKit(handle.id)
        } catch (e: PersistenceException) {
            logger.log(Level.SEVERE, "Could not remove match items for ${handle.name} (${handle.id})", e)
        }
        handle.clearPotionEffects()
        displayPort.clearScoreboard(handle.id)
    }
}
