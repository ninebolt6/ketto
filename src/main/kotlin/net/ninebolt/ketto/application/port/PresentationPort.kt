package net.ninebolt.ketto.application.port

import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.WorldPosition
import kotlin.uuid.Uuid

interface PresentationPort {
    fun countdownTick(participantIds: List<Uuid>, secondsLeft: Int)
    fun countdownCancelled(opponentId: Uuid, leaverName: String, opponentReturnedToWaiting: Boolean)
    fun countdownAborted(participantIds: List<Uuid>, deadName: String)
    fun roundCountdownTick(participantIds: List<Uuid>, secondsLeft: Int)
    fun matchStart(participantIds: List<Uuid>)
    fun roundStart(participantIds: List<Uuid>)
    fun roundWon(participantIds: List<Uuid>, round: Int, winnerName: String)
    fun roundEndSound(position: WorldPosition)
    fun champion(arena: Arena.Id, winnerName: String)
    fun championFirework(playerId: Uuid)
    fun challengeExpired(challengerId: Uuid, challengerName: String, targetId: Uuid, targetName: String)
}
