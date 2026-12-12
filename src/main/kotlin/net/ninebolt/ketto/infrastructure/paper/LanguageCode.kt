package net.ninebolt.ketto.infrastructure.paper

import java.util.Locale

class LanguageCode private constructor(val value: String) {
    override fun equals(other: Any?): Boolean = other is LanguageCode && other.value == value
    override fun hashCode(): Int = value.hashCode()
    override fun toString(): String = value

    companion object {
        fun of(raw: String): LanguageCode = requireNotNull(parse(raw)) { "invalid language code: '$raw'" }

        fun parse(raw: String): LanguageCode? {
            val normalized = raw.trim().lowercase(Locale.ROOT)
            return if (normalized.isEmpty() || normalized.any(Char::isWhitespace)) null else LanguageCode(normalized)
        }
    }
}
