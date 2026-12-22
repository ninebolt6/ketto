package net.ninebolt.ketto.domain

// The mapping from raw command strings to these kinds lives in infrastructure.
enum class CommandKind {
    LEAVE,

    FORFEIT,

    OTHER,
}
