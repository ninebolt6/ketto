package net.ninebolt.ketto.infrastructure.paper

sealed interface LanguageSetting {
    data object Auto : LanguageSetting
    data class Fixed(val code: LanguageCode) : LanguageSetting
}
