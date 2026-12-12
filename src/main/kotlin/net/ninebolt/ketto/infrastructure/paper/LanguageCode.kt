package net.ninebolt.ketto.infrastructure.paper

import java.util.Locale

@JvmInline
value class LanguageCode private constructor(val value: String) {
    override fun toString(): String = value

    companion object {
        fun of(raw: String): LanguageCode = requireNotNull(parse(raw)) { "invalid language code: '$raw'" }

        fun parse(raw: String): LanguageCode? {
            val normalized = raw.trim().lowercase(Locale.ROOT)
            return if (normalized.isEmpty() || normalized.any(Char::isWhitespace)) null else LanguageCode(normalized)
        }
    }
}
