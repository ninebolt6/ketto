package net.ninebolt.ketto.application

import net.ninebolt.ketto.application.port.BackupRef
import net.ninebolt.ketto.application.port.Cancellation
import net.ninebolt.ketto.application.port.DisplayPort
import net.ninebolt.ketto.application.port.KitPort
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.application.port.PlayerHandle
import net.ninebolt.ketto.application.port.PlayerPort
import net.ninebolt.ketto.application.port.PresentationPort
import net.ninebolt.ketto.application.port.SchedulerPort
import net.ninebolt.ketto.application.port.WorldPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaMatch
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.DefeatCause
import net.ninebolt.ketto.domain.DefeatOutcome
import net.ninebolt.ketto.domain.MatchTimeout
import net.ninebolt.ketto.domain.MatchTimeoutRule
import net.ninebolt.ketto.domain.Participant
import net.ninebolt.ketto.domain.SlottedParticipant
import net.ninebolt.ketto.domain.TimeoutOutcome
import java.util.logging.Level
import java.util.logging.Logger
import kotlin.uuid.Uuid

// ArenaMatch is immutable: never capture it inside a deferred callback — re-read via sessions.findMatch(arenaId)
// and validate by epoch
class MatchProgressionService(
    private val sessions: ArenaSessions,
    private val signService: ArenaSignService,
    private val statsService: PlayerStatsService,
    private val kitPort: KitPort,
    private val playerPort: PlayerPort,
    private val worldPort: WorldPort,
    private val schedulerPort: SchedulerPort,
    private val presentationPort: PresentationPort,
    private val displayPort: DisplayPort,
    private val recovery: InventoryRecoveryService,
    private val matchTimeout: MatchTimeout,
    private val logger: Logger,
) {
    private val timers = mutableMapOf<Arena.Id, Cancellation>()
    private val matchTimeouts = mutableMapOf<Arena.Id, Pair<Any, Cancellation>>()
    private val championFireworksAfterRespawn = mutableSetOf<Uuid>()
    private val hardcoreSpectatorOverrides = mutableSetOf<Uuid>()

    fun requestRespawn(playerId: Uuid) {
        schedulerPort.schedule(0) {
            playerPort.findHandle(playerId)?.takeIf { it.dead }?.respawn()
        }
    }

    fun abort(arenaId: Arena.Id) {
        cancelTimers(arenaId)
        val wasActive = sessions.findMatch(arenaId)?.state is ArenaState.Active
        val step = sessions.transact(arenaId) { it.abort() } ?: return
        discardKitResidue(arenaId)
        val left = step.outcome
        val pendingRefs = left.map { it to pendingOrNull(it.id) }
        pendingRefs.forEach { (participant, ref) ->
            val handle = playerPort.findHandle(participant.id) ?: return@forEach
            if (handle.dead) {
                deferReleaseUntilRespawn(participant.id, ref, stripWhenMissing = wasActive)
            } else if (wasActive) {
                release(handle, ref)
            } else {
                ref?.let { recovery.restoreNow(handle, it) }
            }
        }
        stepSafely("refresh the sign of arena ${arenaId.name}") { signService.refreshSign(step.match) }
    }

    internal fun cancelCountdown(arenaId: Arena.Id) {
        timers.remove(arenaId)?.cancel()
    }

    internal fun cancelTimers(arenaId: Arena.Id) {
        cancelCountdown(arenaId)
        cancelMatchTimeout(arenaId)
    }

    private fun cancelMatchTimeout(arenaId: Arena.Id) {
        matchTimeouts.remove(arenaId)?.second?.cancel()
    }

    internal fun endRound(match: ArenaMatch, outcome: DefeatOutcome.RoundWon, death: Boolean) {
        val arenaId = match.arenaId
        cancelCountdown(arenaId)
        val epoch = match.epoch
        discardKitResidue(arenaId)
        try {
            val winnerHandle = playerPort.findHandle(outcome.winner.id)
            if (winnerHandle != null) {
                rearm(arenaId, outcome.winner, winnerHandle)
            }

            playerPort.findHandle(outcome.loser.id)?.let { presentationPort.roundEndSound(it.position()) }

            val ids = match.participants.map { it.id }
            presentationPort.roundWon(ids, outcome.round, outcome.winner.name)
            displayPort.updateScoreboard(match)

            val loserHandle = playerPort.findHandle(outcome.loser.id)
            if (death) {
                scheduleDeferred(outcome.loser.id, {
                    sessions.findMatch(arenaId)?.epoch == epoch
                }) { h ->
                    rearm(arenaId, outcome.loser, h)
                    teleportToSlot(arenaId, outcome.loser, h)
                }
            } else if (loserHandle != null) {
                rearm(arenaId, outcome.loser, loserHandle)
                teleportToSlot(arenaId, outcome.loser, loserHandle)
            }
            winnerHandle?.let { h -> teleportToSlot(arenaId, outcome.winner, h) }

            signService.refreshSign(match)
            startRoundCountdown(arenaId, epoch)
        } catch (e: Exception) {
            // A failure after the resolution commit would leave a timer-less ROUNDCOUNTDOWN stuck, so abort
            logger.log(
                Level.SEVERE,
                "Could not finish round ${outcome.round} in arena ${arenaId.name}; match aborted",
                e,
            )
            abort(arenaId)
        }
    }

    internal fun finishMatch(
        match: ArenaMatch,
        winner: Participant,
        loser: Participant,
        cause: DefeatCause,
    ) {
        val arenaId = match.arenaId
        cancelTimers(arenaId)

        // Backup refs must be secured first: the committing transition has already unregistered both participants
        val winnerRef = pendingOrNull(winner.id)
        val loserRef = pendingOrNull(loser.id)
        if (winnerRef == null || loserRef == null) {
            logger.severe(
                "Match in arena ${arenaId.name} ended without a pending backup; retained rows restore on next login",
            )
        }

        discardKitResidue(arenaId)

        stepSafely("present the champion of arena ${arenaId.name}") {
            presentationPort.champion(arenaId, winner.name)
        }

        stepSafely("release the winner of arena ${arenaId.name}") {
            if (cause == DefeatCause.DEATH) {
                releaseWinnerAfterDeath(winner.id, winnerRef, championFirework = cause != DefeatCause.FORFEIT)
            } else {
                releaseNowOrAfterRespawn(
                    winner.id,
                    winnerRef,
                    championFirework = cause != DefeatCause.FORFEIT,
                )
            }
        }

        stepSafely("release the loser of arena ${arenaId.name}") {
            if (cause == DefeatCause.DEATH) {
                deferReleaseUntilRespawn(loser.id, loserRef)
            } else {
                playerPort.findHandle(loser.id)?.let { h ->
                    if (h.dead) {
                        deferReleaseUntilRespawn(loser.id, loserRef)
                    } else {
                        release(h, loserRef)
                    }
                }
            }
        }

        stepSafely("record the result of arena ${arenaId.name}") { recordResult(winner, loser) }
        stepSafely("refresh the sign of arena ${arenaId.name}") { signService.refreshSign(match) }
    }

    fun releaseAfterRespawn(playerId: Uuid) {
        val handle = playerPort.findHandle(playerId)?.takeIf { it.online && !it.dead } ?: return
        val championFirework = championFireworksAfterRespawn.remove(playerId)
        val restored = pendingOrNull(playerId)?.let { release(handle, it) } == true
        if (restored) {
            hardcoreSpectatorOverrides += playerId
            schedulerPort.schedule(0) { hardcoreSpectatorOverrides -= playerId }
        }
        if (championFirework) presentationPort.championFirework(playerId)
    }

    fun consumeHardcoreSpectatorOverride(playerId: Uuid): Boolean = hardcoreSpectatorOverrides.remove(playerId)

    // Stats failures are reported per participant so one failure never blocks the other's record
    private fun recordResult(winner: Participant, loser: Participant) {
        listOf(winner to true, loser to false).forEach { (participant, win) ->
            try {
                if (win) statsService.recordWin(participant.id) else statsService.recordLoss(participant.id)
            } catch (e: PersistenceException) {
                logger.log(
                    Level.SEVERE,
                    "Failed to record ${if (win) "win" else "loss"} for ${participant.name} (${participant.id}); " +
                        "arena cleanup completed, statistics require manual recovery",
                    e,
                )
            }
        }
    }

    internal fun discardKitResidue(arenaId: Arena.Id) {
        stepSafely("discard kit residue of arena ${arenaId.name}") {
            kitPort.discardArenaKitResidue(arenaId)
        }
    }

    internal fun startInitialCountdown(arenaId: Arena.Id, epoch: Long) {
        runCountdown(arenaId, epoch, ticks = 5) {
            if (abortIfSpawnWorldsMissing(arenaId)) return@runCountdown true
            if (remaining > 0) {
                presentationPort.countdownTick(participantIds, remaining)
                return@runCountdown false
            }
            if (online.any { (_, h) -> h.dead }) return@runCountdown false
            try {
                recovery.backupBeforeMatch(match.participants)
            } catch (e: PersistenceException) {
                logger.log(
                    Level.SEVERE,
                    "Could not save inventories before starting arena ${arenaId.name}; match aborted",
                    e,
                )
                abort(arenaId)
                return@runCountdown true
            }
            try {
                online.forEach { (sp, h) -> rearm(arenaId, sp, h) }
                // Teleports fire events synchronously, so the match can move on mid-loop
                for ((sp, h) in online) {
                    if (sessions.findMatch(arenaId)?.epoch != epoch) {
                        abort(arenaId)
                        return@runCountdown true
                    }
                    teleportToSlot(arenaId, sp, h)
                }
                // An arena removal aborts the match itself, so a missing match means cleanup already ran
                val began = sessions.transact(arenaId) { it.beginMatch() } ?: return@runCountdown true
                if (!began.outcome) {
                    abort(arenaId)
                    return@runCountdown true
                }
                presentationPort.matchStart(participantIds)
                displayPort.updateScoreboard(began.match)
                signService.refreshSign(began.match)
                startMatchTimeout(arenaId)
            } catch (e: Exception) {
                // Mid-swap failure: abort restores the players from the backups already taken
                logger.log(
                    Level.SEVERE,
                    "Could not apply equipment before starting arena ${arenaId.name}; match aborted",
                    e,
                )
                abort(arenaId)
            }
            true
        }
    }

    private fun startMatchTimeout(arenaId: Arena.Id) {
        val timeout = matchTimeout as? MatchTimeout.Enabled ?: return
        cancelMatchTimeout(arenaId)
        val token = Any()
        val cancellation = schedulerPort.schedule(timeout.seconds * TICKS_PER_SECOND) {
            if (matchTimeouts[arenaId]?.first !== token) return@schedule
            matchTimeouts.remove(arenaId)
            timeoutMatch(arenaId, timeout.rule)
        }
        matchTimeouts[arenaId] = token to cancellation
    }

    private fun timeoutMatch(arenaId: Arena.Id, rule: MatchTimeoutRule) {
        cancelCountdown(arenaId)
        val step = sessions.transact(arenaId) { it.expire(rule) } ?: return
        when (val outcome = step.outcome) {
            TimeoutOutcome.Rejected -> Unit

            is TimeoutOutcome.Won -> finishTimeout(
                match = step.match,
                first = outcome.winner,
                second = outcome.loser,
                present = { presentationPort.matchTimedOutWinner(arenaId, outcome.winner.name) },
                recordStats = { recordResult(outcome.winner, outcome.loser) },
            )

            is TimeoutOutcome.Draw -> finishTimeout(
                match = step.match,
                first = outcome.first,
                second = outcome.second,
                present = { presentationPort.matchTimedOutDraw(arenaId) },
                recordStats = {},
            )
        }
    }

    private fun finishTimeout(
        match: ArenaMatch,
        first: Participant,
        second: Participant,
        present: () -> Unit,
        recordStats: () -> Unit,
    ) {
        val arenaId = match.arenaId
        val firstRef = pendingOrNull(first.id)
        val secondRef = pendingOrNull(second.id)
        if (firstRef == null || secondRef == null) {
            logger.severe(
                "Match in arena ${arenaId.name} ended without a pending backup; retained rows restore on next login",
            )
        }
        discardKitResidue(arenaId)
        stepSafely("present the timeout result of arena ${arenaId.name}", present)
        stepSafely("release ${first.name} from arena ${arenaId.name}") {
            releaseNowOrAfterRespawn(first.id, firstRef)
        }
        stepSafely("release ${second.name} from arena ${arenaId.name}") {
            releaseNowOrAfterRespawn(second.id, secondRef)
        }
        stepSafely("record the result of arena ${arenaId.name}", recordStats)
        stepSafely("refresh the sign of arena ${arenaId.name}") { signService.refreshSign(match) }
    }

    private fun startRoundCountdown(arenaId: Arena.Id, epoch: Long) {
        runCountdown(arenaId, epoch, ticks = ROUND_REARM_TICKS) {
            when (remaining) {
                ROUND_REARM_TICKS -> online.forEach { (sp, h) -> rearm(arenaId, sp, h) }

                in ROUND_COUNTDOWN_ANNOUNCE_TICKS -> presentationPort.roundCountdownTick(participantIds, remaining)

                0 -> {
                    val resumed = sessions.transact(arenaId) { it.resumeRound() } ?: return@runCountdown true
                    if (resumed.outcome) {
                        presentationPort.roundStart(participantIds)
                        signService.refreshSign(resumed.match)
                    }
                }
            }
            remaining == 0
        }
    }

    private fun runCountdown(
        arenaId: Arena.Id,
        epoch: Long,
        ticks: Int,
        onTick: CountdownTick.() -> Boolean,
    ) {
        timers[arenaId] = schedulerPort.repeat(COUNTDOWN_START_DELAY_TICKS, COUNTDOWN_PERIOD_TICKS) { task, iteration ->
            val match = sessions.findMatch(arenaId)
            val paired = match?.paired
            if (match == null || match.epoch != epoch || paired == null) {
                task.cancel()
                return@repeat
            }
            val slotted = paired.slotted.toList()
            val online = slotted.mapNotNull { sp -> playerPort.findHandle(sp.id)?.let { sp to it } }
            if (online.size != slotted.size) {
                task.cancel()
                abort(arenaId)
                return@repeat
            }
            try {
                if (CountdownTick(match, online, ticks - iteration).onTick()) task.cancel()
            } catch (e: Exception) {
                // A failing tick would leave the countdown running with no way to finish it
                logger.log(Level.SEVERE, "Countdown tick failed in arena ${arenaId.name}; match aborted", e)
                task.cancel()
                abort(arenaId)
            }
        }
    }

    private class CountdownTick(
        val match: ArenaMatch,
        val online: List<Pair<SlottedParticipant, PlayerHandle>>,
        val remaining: Int,
    ) {
        val participantIds: List<Uuid> get() = match.participants.map { it.id }
    }

    private fun abortIfSpawnWorldsMissing(arenaId: Arena.Id): Boolean {
        val arena = sessions.findEnabledArena(arenaId) ?: return false
        val missing = listOf(arena.spawn1.world, arena.spawn2.world).distinct().filterNot(worldPort::isLoaded)
        if (missing.isEmpty()) return false
        logger.warning("Spawn world ${missing.joinToString()} for arena ${arenaId.name} is not loaded; match aborted")
        abort(arenaId)
        return true
    }

    private fun rearm(arenaId: Arena.Id, participant: SlottedParticipant, handle: PlayerHandle) {
        handle.prepareForMatch()
        kitPort.applyKit(arenaId, participant.id)
    }

    private fun release(handle: PlayerHandle, ref: BackupRef?): Boolean {
        handle.extinguishFire()
        val output = ref?.let { restoreQuietly(handle, it) }
        val restored = output != null
        if (!restored) {
            stripQuietly(handle)
            handle.clearPotionEffects()
            displayPort.clearScoreboard(handle.id)
            logger.severe(
                "Could not restore the inventory for ${handle.name} (${handle.id}); " +
                    "match items removed, any retained backup restores on next login",
            )
        }
        recovery.teleportBack(handle, output?.returnState)
        return restored
    }

    private fun restoreQuietly(handle: PlayerHandle, ref: BackupRef): RestoreOutput? = try {
        recovery.restoreNow(handle, ref)
    } catch (e: PersistenceException) {
        logger.log(
            Level.SEVERE,
            "Could not restore the inventory for ${handle.name} (${handle.id}); backup retained",
            e,
        )
        null
    }

    private fun stripQuietly(handle: PlayerHandle) {
        try {
            kitPort.stripKit(handle.id)
        } catch (e: PersistenceException) {
            logger.log(Level.SEVERE, "Could not remove match items for ${handle.name} (${handle.id})", e)
        }
    }

    private fun pendingOrNull(playerId: Uuid): BackupRef? = try {
        recovery.findPending(playerId)
    } catch (e: PersistenceException) {
        logger.log(Level.SEVERE, "Could not read the pending backup for $playerId; treating it as missing", e)
        null
    }

    private fun stepSafely(description: String, block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            logger.log(Level.SEVERE, "Could not $description; continuing cleanup", e)
        }
    }

    private fun releaseNowOrAfterRespawn(
        playerId: Uuid,
        ref: BackupRef?,
        championFirework: Boolean = false,
    ) {
        val handle = playerPort.findHandle(playerId) ?: return
        if (!handle.dead) {
            release(handle, ref)
            if (championFirework) presentationPort.championFirework(playerId)
            return
        }
        if (championFirework) championFireworksAfterRespawn += playerId
        deferReleaseUntilRespawn(playerId, ref)
    }

    private fun deferReleaseUntilRespawn(
        playerId: Uuid,
        ref: BackupRef?,
        stripWhenMissing: Boolean = true,
    ) {
        val handle = playerPort.findHandle(playerId)
        if (handle != null && ref == null && stripWhenMissing) {
            stripQuietly(handle)
            handle.clearPotionEffects()
            displayPort.clearScoreboard(handle.id)
        }
        requestRespawn(playerId)
    }

    private fun scheduleDeferred(playerId: Uuid, valid: () -> Boolean, action: (PlayerHandle) -> Unit) {
        schedulerPort.schedule(0) {
            if (!valid()) return@schedule
            val h = playerPort.findHandle(playerId)?.takeIf { it.online } ?: return@schedule
            if (h.dead) {
                h.respawn()
                if (!valid()) return@schedule
            }
            action(h)
        }
    }

    private fun releaseWinnerAfterDeath(
        playerId: Uuid,
        ref: BackupRef?,
        championFirework: Boolean,
    ) {
        val handle = playerPort.findHandle(playerId) ?: return
        if (handle.dead) {
            if (championFirework) championFireworksAfterRespawn += playerId
            deferReleaseUntilRespawn(playerId, ref)
            return
        }
        schedulerPort.schedule(0) {
            if (ref != null && recovery.findPending(playerId) != ref) return@schedule
            val current = playerPort.findHandle(playerId)?.takeIf { it.online } ?: return@schedule
            if (current.dead) {
                if (championFirework) championFireworksAfterRespawn += playerId
                deferReleaseUntilRespawn(playerId, ref)
                return@schedule
            }
            release(current, ref)
            if (championFirework) presentationPort.championFirework(playerId)
        }
    }

    private fun teleportToSlot(arenaId: Arena.Id, participant: SlottedParticipant, handle: PlayerHandle) {
        val spawn = sessions.findEnabledArena(arenaId)?.spawn(participant.slot)
        if (spawn == null) {
            logger.warning("Arena ${arenaId.name} is not enabled during an active match; skipping teleport")
            return
        }
        handle.teleport(spawn)
    }

    private companion object {
        const val ROUND_REARM_TICKS = 7
        const val COUNTDOWN_START_DELAY_TICKS = 10L
        const val COUNTDOWN_PERIOD_TICKS = 20L
        const val TICKS_PER_SECOND = 20L
        val ROUND_COUNTDOWN_ANNOUNCE_TICKS = 1..5
    }
}
