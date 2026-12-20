package net.ninebolt.ketto.domain

sealed interface MatchTimeout {
    data object Disabled : MatchTimeout

    data class Enabled private constructor(
        val seconds: Long,
        val rule: MatchTimeoutRule,
    ) : MatchTimeout {
        companion object {
            fun of(seconds: Long, rule: MatchTimeoutRule): Enabled {
                require(seconds >= 1) { "timeout seconds must be >= 1 (was $seconds)" }
                return Enabled(seconds, rule)
            }
        }
    }
}
