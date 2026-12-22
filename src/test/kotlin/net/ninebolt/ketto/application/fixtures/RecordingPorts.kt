package net.ninebolt.ketto.application.fixtures

import net.ninebolt.ketto.application.port.DisplayPort
import net.ninebolt.ketto.application.port.PresentationPort
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaMatch
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.BlockPosition
import net.ninebolt.ketto.domain.WorldPosition
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import kotlin.uuid.Uuid

class RecordingPresentation :
    PresentationPort,
    DisplayPort {
    data class Countdown(val ids: List<Uuid>, val seconds: Int)
    data class CountdownCancellation(
        val opponentId: Uuid,
        val leaverName: String,
        val opponentReturnedToWaiting: Boolean,
    )
    data class CountdownAbort(val ids: List<Uuid>, val deadName: String)
    data class ExpiredChallenge(
        val challengerId: Uuid,
        val challengerName: String,
        val targetId: Uuid,
        val targetName: String,
    )

    val countdownTicks = mutableListOf<Countdown>()
    val countdownCancellations = mutableListOf<CountdownCancellation>()
    val countdownAborts = mutableListOf<CountdownAbort>()
    val roundCountdownTicks = mutableListOf<Countdown>()
    val matchStarts = mutableListOf<List<Uuid>>()
    val roundStarts = mutableListOf<List<Uuid>>()
    val roundWins = mutableListOf<Triple<List<Uuid>, Int, String>>()
    val roundEndSounds = mutableListOf<WorldPosition>()
    val champions = mutableListOf<Pair<Arena.Id, String>>()
    val fireworks = mutableListOf<Uuid>()
    val scoreboards = mutableListOf<ArenaMatch>()
    val clearedScoreboards = mutableListOf<Uuid>()
    val signUpdates = mutableListOf<Triple<Arena, BlockPosition, ArenaState.Kind>>()
    val expiredChallenges = mutableListOf<ExpiredChallenge>()

    override fun countdownTick(participantIds: List<Uuid>, secondsLeft: Int) {
        countdownTicks += Countdown(participantIds, secondsLeft)
    }

    override fun countdownCancelled(opponentId: Uuid, leaverName: String, opponentReturnedToWaiting: Boolean) {
        countdownCancellations += CountdownCancellation(opponentId, leaverName, opponentReturnedToWaiting)
    }

    override fun countdownAborted(participantIds: List<Uuid>, deadName: String) {
        countdownAborts += CountdownAbort(participantIds, deadName)
    }

    override fun roundCountdownTick(participantIds: List<Uuid>, secondsLeft: Int) {
        roundCountdownTicks += Countdown(participantIds, secondsLeft)
    }

    override fun matchStart(participantIds: List<Uuid>) {
        matchStarts += participantIds
    }

    override fun roundStart(participantIds: List<Uuid>) {
        roundStarts += participantIds
    }

    override fun roundWon(participantIds: List<Uuid>, round: Int, winnerName: String) {
        roundWins += Triple(participantIds, round, winnerName)
    }

    override fun roundEndSound(position: WorldPosition) {
        roundEndSounds += position
    }

    override fun champion(arena: Arena.Id, winnerName: String) {
        champions += arena to winnerName
    }

    override fun championFirework(playerId: Uuid) {
        fireworks += playerId
    }

    override fun updateScoreboard(match: ArenaMatch) {
        scoreboards += match
    }

    override fun clearScoreboard(playerId: Uuid) {
        clearedScoreboards += playerId
    }

    override fun updateSign(arena: Arena, position: BlockPosition, kind: ArenaState.Kind) {
        signUpdates += Triple(arena, position, kind)
    }

    override fun challengeExpired(challengerId: Uuid, challengerName: String, targetId: Uuid, targetName: String) {
        expiredChallenges += ExpiredChallenge(challengerId, challengerName, targetId, targetName)
    }
}

class RecordingLogger : Logger("test", null) {
    val records = mutableListOf<LogRecord>()

    override fun log(record: LogRecord) {
        records += record
    }

    val warnings: List<String> get() = records.filter { it.level == Level.WARNING }.map { it.message }
    val reports: List<LogRecord> get() = records.filter { it.level == Level.SEVERE }
}
