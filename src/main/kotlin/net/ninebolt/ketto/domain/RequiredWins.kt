package net.ninebolt.ketto.domain

@JvmInline
value class RequiredWins private constructor(val count: Int) {
    override fun toString(): String = count.toString()

    companion object {
        fun of(count: Int): RequiredWins {
            require(count >= 1) { "requiredWins must be >= 1 (was $count)" }
            return RequiredWins(count)
        }
    }
}
