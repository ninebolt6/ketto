package net.ninebolt.ketto.domain

import kotlin.uuid.Uuid

sealed interface ArenaState {
    val kind: Kind
    val participants: List<Participant>

    enum class Kind {
        WAITING,
        ONEMORE,
        COUNTDOWN,
        ROUNDCOUNTDOWN,
        INGAME,
        ;

        fun isJoinable(): Boolean = this == WAITING || this == ONEMORE
    }

    data object Waiting : ArenaState {
        override val kind = Kind.WAITING
        override val participants: List<Participant> = emptyList()
    }

    data class OneMore(val participant: Participant) : ArenaState {
        override val kind = Kind.ONEMORE
        override val participants: List<Participant> get() = listOf(participant)
    }

    sealed interface Paired : ArenaState {
        val first: Participant
        val second: Participant
        val requiredWins: RequiredWins

        val slotted: Pair<SlottedParticipant, SlottedParticipant>
            get() = SlottedParticipant(first, SpawnSlot.FIRST) to SlottedParticipant(second, SpawnSlot.SECOND)
        override val participants: List<Participant> get() = listOf(first, second)
    }

    data class Countdown private constructor(
        override val first: Participant,
        override val second: Participant,
        override val requiredWins: RequiredWins,
        val consentLocked: Boolean,
    ) : Paired {
        override val kind = Kind.COUNTDOWN

        companion object {
            fun of(first: Participant, second: Participant, requiredWins: RequiredWins): Countdown {
                require(first.id != second.id) { "duplicate participant ids" }
                return Countdown(first, second, requiredWins, consentLocked = false)
            }

            fun consented(first: Participant, second: Participant, requiredWins: RequiredWins): Countdown {
                require(first.id != second.id) { "duplicate participant ids" }
                return Countdown(first, second, requiredWins, consentLocked = true)
            }
        }
    }

    sealed interface Active : Paired {
        val firstWins: Int
        val secondWins: Int

        fun winsOf(id: Uuid): Int = when (id) {
            first.id -> firstWins
            second.id -> secondWins
            else -> 0
        }
    }

    data class RoundCountdown private constructor(
        override val first: Participant,
        override val second: Participant,
        override val firstWins: Int,
        override val secondWins: Int,
        override val requiredWins: RequiredWins,
    ) : Active {
        override val kind = Kind.ROUNDCOUNTDOWN

        companion object {
            fun of(
                first: Participant,
                second: Participant,
                firstWins: Int,
                secondWins: Int,
                requiredWins: RequiredWins,
            ): RoundCountdown {
                require(first.id != second.id) { "duplicate participant ids" }
                require(firstWins >= 0 && secondWins >= 0) {
                    "wins must be >= 0 (was $firstWins, $secondWins)"
                }
                return RoundCountdown(first, second, firstWins, secondWins, requiredWins)
            }
        }
    }

    data class InGame private constructor(
        override val first: Participant,
        override val second: Participant,
        override val firstWins: Int,
        override val secondWins: Int,
        override val requiredWins: RequiredWins,
    ) : Active {
        override val kind = Kind.INGAME

        companion object {
            fun of(
                first: Participant,
                second: Participant,
                firstWins: Int,
                secondWins: Int,
                requiredWins: RequiredWins,
            ): InGame {
                require(first.id != second.id) { "duplicate participant ids" }
                require(firstWins >= 0 && secondWins >= 0) {
                    "wins must be >= 0 (was $firstWins, $secondWins)"
                }
                return InGame(first, second, firstWins, secondWins, requiredWins)
            }
        }
    }
}
