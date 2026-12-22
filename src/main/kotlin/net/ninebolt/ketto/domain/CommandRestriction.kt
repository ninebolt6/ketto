package net.ninebolt.ketto.domain

enum class CommandRestriction {
    UNRESTRICTED,

    LEAVE_ONLY,

    BLOCKED,

    ;

    fun allows(command: CommandKind): Boolean = when (this) {
        UNRESTRICTED -> true
        LEAVE_ONLY -> command == CommandKind.LEAVE
        BLOCKED -> false
    }
}
