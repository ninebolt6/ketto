package net.ninebolt.ketto.infrastructure.paper.message

import net.ninebolt.ketto.application.PendingRecoveryStatus
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.PlayerStats
import net.ninebolt.ketto.domain.RequiredWins
import net.ninebolt.ketto.domain.SpawnSlot
import java.util.Locale

sealed class Message(val key: MessageKey, vararg val args: Arg) {

    sealed interface Arg {
        val name: String
    }

    data class Str(override val name: String, val value: String) : Arg

    data class Nested(override val name: String, val message: Message) : Arg

    data object Prefix : Message(MessageKey.PREFIX)

    data object UsageRoot : Message(MessageKey.USAGE_ROOT)
    data object UsageArena : Message(MessageKey.USAGE_ARENA)
    data object UsageArenaOps : Message(MessageKey.USAGE_ARENA_OPS)
    data object UsageLobby : Message(MessageKey.USAGE_LOBBY)
    data object UsageCreate : Message(MessageKey.USAGE_CREATE)
    data object UsageSpawn : Message(MessageKey.USAGE_SPAWN)
    data object UsageKit : Message(MessageKey.USAGE_KIT)
    data object UsageSign : Message(MessageKey.USAGE_SIGN)
    data object UsageChallenge : Message(MessageKey.USAGE_CHALLENGE)
    data object UsageRecovery : Message(MessageKey.USAGE_RECOVERY)

    data object CommandPlayerOnly : Message(MessageKey.COMMAND_PLAYER_ONLY)
    data object CommandBlocked : Message(MessageKey.COMMAND_BLOCKED)

    data object LobbySet : Message(MessageKey.LOBBY_SET)

    data object ArenaExists : Message(MessageKey.ARENA_EXISTS)
    data object ArenaNotFound : Message(MessageKey.ARENA_NOT_FOUND)
    class ArenaCreated(name: String) : Message(MessageKey.ARENA_CREATED, Str("name", name))
    class ArenaRemoved(name: String) : Message(MessageKey.ARENA_REMOVED, Str("name", name))
    class ArenaSpawnSet(name: String, slot: Int) :
        Message(
            MessageKey.ARENA_SPAWN_SET,
            Str("name", name),
            Str("slot", "$slot"),
        )
    class ArenaEnabled(name: String) : Message(MessageKey.ARENA_ENABLED, Str("name", name))
    data object ArenaAlreadyEnabled : Message(MessageKey.ARENA_ALREADY_ENABLED)
    class ArenaDisabled(name: String) : Message(MessageKey.ARENA_DISABLED, Str("name", name))
    data object ArenaAlreadyDisabled : Message(MessageKey.ARENA_ALREADY_DISABLED)
    class ArenaMissingSpawns(name: String, slots: List<SpawnSlot>) :
        Message(
            MessageKey.ARENA_MISSING_SPAWNS,
            Str("name", name),
            Str("slots", slots.joinToString(", ") { it.number.toString() }),
        )
    class ArenaSetupMissingSpawns(name: String, commandArg: String, slots: List<SpawnSlot>) :
        Message(
            MessageKey.ARENA_SETUP_MISSING_SPAWNS,
            Str("name", name),
            Str("arg", commandArg),
            Str("slots", slots.joinToString(", ") { it.number.toString() }),
        )
    class ArenaSetupMissingKit(name: String, commandArg: String) :
        Message(
            MessageKey.ARENA_SETUP_MISSING_KIT,
            Str("name", name),
            Str("arg", commandArg),
        )
    data object ArenaSetupMissingLobby : Message(MessageKey.ARENA_SETUP_MISSING_LOBBY)
    class ArenaSetupMissingSign(name: String, commandArg: String) :
        Message(
            MessageKey.ARENA_SETUP_MISSING_SIGN,
            Str("name", name),
            Str("arg", commandArg),
        )
    class ArenaKitSet(name: String) : Message(MessageKey.ARENA_KIT_SET, Str("name", name))
    data object ArenaNotEnabled : Message(MessageKey.ARENA_NOT_ENABLED)

    class ArenaInfoHeader(name: String) : Message(MessageKey.ARENA_INFO_HEADER, Str("name", name))
    class ArenaInfoState(state: Message) :
        Message(
            MessageKey.ARENA_INFO_STATE,
            Nested("display", state),
        ) {
        constructor(kind: ArenaState.Kind) : this(StateDisplay(kind))
    }
    class ArenaInfoVersus(name1: String, name2: String) :
        Message(
            MessageKey.ARENA_INFO_VERSUS,
            Str("name1", name1),
            Str("name2", name2),
        )
    class ArenaInfoWinCount(wins1: Int, wins2: Int) :
        Message(
            MessageKey.ARENA_INFO_WIN_COUNT,
            Str("wins1", "$wins1"),
            Str("wins2", "$wins2"),
        )

    class MatchJoined(name: String) : Message(MessageKey.MATCH_JOINED, Str("name", name))
    data object MatchWaitOneMore : Message(MessageKey.MATCH_WAIT_ONE_MORE)
    data object MatchAlreadyJoined : Message(MessageKey.MATCH_ALREADY_JOINED)
    data object MatchInGame : Message(MessageKey.MATCH_IN_GAME)
    data object MatchRestorePending : Message(MessageKey.MATCH_RESTORE_PENDING)
    data object MatchLeft : Message(MessageKey.MATCH_LEFT)
    data object MatchLeftForfeit : Message(MessageKey.MATCH_LEFT_FORFEIT)
    data object MatchNotJoined : Message(MessageKey.MATCH_NOT_JOINED)
    class MatchCountdownCancelledWaiting(name: String) :
        Message(
            MessageKey.MATCH_COUNTDOWN_CANCELLED_WAITING,
            Str("name", name),
        )
    class MatchCountdownCancelled(name: String) :
        Message(
            MessageKey.MATCH_COUNTDOWN_CANCELLED,
            Str("name", name),
        )
    class MatchCountdownAborted(name: String) :
        Message(
            MessageKey.MATCH_COUNTDOWN_ABORTED,
            Str("name", name),
        )
    class MatchTeleportIn(n: Int) : Message(MessageKey.MATCH_TELEPORT_IN, Str("n", "$n"))
    data object MatchGameStart : Message(MessageKey.MATCH_GAME_START)
    class MatchStartIn(n: Int) : Message(MessageKey.MATCH_START_IN, Str("n", "$n"))
    data object MatchRoundStart : Message(MessageKey.MATCH_ROUND_START)
    class MatchRoundWinner(round: Int, name: String) :
        Message(
            MessageKey.MATCH_ROUND_WINNER,
            Str("round", "$round"),
            Str("name", name),
        )
    class MatchChampion(arena: String, name: String) :
        Message(
            MessageKey.MATCH_CHAMPION,
            Str("arena", arena),
            Str("name", name),
        )

    class ChallengeSent(target: String, arena: String, seconds: Long) :
        Message(
            MessageKey.CHALLENGE_SENT,
            Str("target", target),
            Str("arena", arena),
            Str("seconds", "$seconds"),
        )

    class ChallengeReceived(challenger: String, arena: String, wins: RequiredWins, hasKit: Boolean, seconds: Long) :
        Message(
            MessageKey.CHALLENGE_RECEIVED,
            Str("challenger", challenger),
            Str("arena", arena),
            Str("wins", "$wins"),
            Nested("kit", ChallengeKitPresence(hasKit)),
            Str("seconds", "$seconds"),
        )

    class ChallengeKitPresence(hasKit: Boolean) :
        Message(
            if (hasKit) MessageKey.CHALLENGE_KIT_PRESENT else MessageKey.CHALLENGE_KIT_ABSENT,
        )

    class ChallengeAcceptedBy(name: String) : Message(MessageKey.CHALLENGE_ACCEPTED_BY, Str("name", name))
    class ChallengeAcceptedOf(name: String) : Message(MessageKey.CHALLENGE_ACCEPTED_OF, Str("name", name))
    class ChallengeRestorePending(name: String) : Message(MessageKey.CHALLENGE_RESTORE_PENDING, Str("name", name))
    class ChallengeDeniedBy(name: String) : Message(MessageKey.CHALLENGE_DENIED_BY, Str("name", name))
    class ChallengeDeniedOf(name: String) : Message(MessageKey.CHALLENGE_DENIED_OF, Str("name", name))
    class ChallengeCancelledTo(name: String) : Message(MessageKey.CHALLENGE_CANCELLED_TO, Str("name", name))
    class ChallengeCancelledBy(name: String) : Message(MessageKey.CHALLENGE_CANCELLED_BY, Str("name", name))
    class ChallengeExpiredTo(name: String) : Message(MessageKey.CHALLENGE_EXPIRED_TO, Str("name", name))
    class ChallengeExpiredFrom(name: String) : Message(MessageKey.CHALLENGE_EXPIRED_FROM, Str("name", name))
    data object ChallengeNone : Message(MessageKey.CHALLENGE_NONE)
    data object ChallengeInvalidWins : Message(MessageKey.CHALLENGE_INVALID_WINS)
    data object ChallengeSelf : Message(MessageKey.CHALLENGE_SELF)
    data object ChallengeTargetOffline : Message(MessageKey.CHALLENGE_TARGET_OFFLINE)
    data object ChallengeTargetInMatch : Message(MessageKey.CHALLENGE_TARGET_IN_MATCH)
    data object ChallengeAlreadyPending : Message(MessageKey.CHALLENGE_ALREADY_PENDING)
    data object ChallengeTargetAlreadyChallenged : Message(MessageKey.CHALLENGE_TARGET_ALREADY_CHALLENGED)
    data object ChallengeArenaBusy : Message(MessageKey.CHALLENGE_ARENA_BUSY)
    data object ChallengeArenaUnspecified : Message(MessageKey.CHALLENGE_ARENA_UNSPECIFIED)
    data object ChallengeNoArena : Message(MessageKey.CHALLENGE_NO_ARENA)

    class StatsWin(wins: Int) : Message(MessageKey.STATS_WIN, Str("wins", "$wins"))
    class StatsLoss(losses: Int) : Message(MessageKey.STATS_LOSS, Str("losses", "$losses"))
    class StatsRatio(stats: PlayerStats) :
        Message(
            MessageKey.STATS_RATIO,
            Str("ratio", "%.2f".format(Locale.ROOT, stats.ratio)),
        )
    data object StatsNone : Message(MessageKey.STATS_NONE)
    data object StatsCooldown : Message(MessageKey.STATS_COOLDOWN)

    data object SignLookAt : Message(MessageKey.SIGN_LOOK_AT)
    data object SignTaken : Message(MessageKey.SIGN_TAKEN)
    class SignRemoved(name: String) : Message(MessageKey.SIGN_REMOVED, Str("name", name))
    data object SignNotRegistered : Message(MessageKey.SIGN_NOT_REGISTERED)
    data object SignTitle : Message(MessageKey.SIGN_TITLE)
    class SignArena(name: String) : Message(MessageKey.SIGN_ARENA, Str("name", name))
    data object SignJoin : Message(MessageKey.SIGN_JOIN)
    data object SignCannotJoin : Message(MessageKey.SIGN_CANNOT_JOIN)

    class StateDisplay(kind: ArenaState.Kind) :
        Message(
            when (kind) {
                ArenaState.Kind.WAITING -> MessageKey.STATE_WAITING
                ArenaState.Kind.ONEMORE -> MessageKey.STATE_ONEMORE
                ArenaState.Kind.COUNTDOWN -> MessageKey.STATE_COUNTDOWN
                ArenaState.Kind.ROUNDCOUNTDOWN, ArenaState.Kind.INGAME -> MessageKey.STATE_INGAME
            },
        )

    data object StateDisabled : Message(MessageKey.STATE_DISABLED)

    class ScoreboardTitle(arena: String) : Message(MessageKey.SCOREBOARD_TITLE, Str("arena", arena))
    class ScoreboardEntry(name: String) : Message(MessageKey.SCOREBOARD_ENTRY, Str("name", name))

    data object RecoveryNone : Message(MessageKey.RECOVERY_NONE)
    class RecoveryHeader(count: Int) : Message(MessageKey.RECOVERY_HEADER, Str("count", "$count"))
    class RecoveryEntry(player: String, status: PendingRecoveryStatus, backupId: String) :
        Message(
            MessageKey.RECOVERY_ENTRY,
            Str("player", player),
            Nested("status", RecoveryStatusDisplay(status)),
            Str("id", backupId),
        )
    class RecoveryStatusDisplay(status: PendingRecoveryStatus) :
        Message(
            when (status) {
                PendingRecoveryStatus.OFFLINE -> MessageKey.RECOVERY_STATUS_OFFLINE
                PendingRecoveryStatus.DEAD -> MessageKey.RECOVERY_STATUS_DEAD
                PendingRecoveryStatus.ONLINE -> MessageKey.RECOVERY_STATUS_ONLINE
                PendingRecoveryStatus.UNREADABLE -> MessageKey.RECOVERY_STATUS_UNREADABLE
            },
        )
    data object RecoveryUnavailable : Message(MessageKey.RECOVERY_UNAVAILABLE)
    class RecoveryApplied(id: String) : Message(MessageKey.RECOVERY_APPLIED, Str("id", id))
    class RecoveryNotFound(id: String) : Message(MessageKey.RECOVERY_NOT_FOUND, Str("id", id))
    class RecoveryApplyUnreadable(id: String) : Message(MessageKey.RECOVERY_APPLY_UNREADABLE, Str("id", id))
    class RecoveryApplyOffline(player: String, id: String) :
        Message(
            MessageKey.RECOVERY_APPLY_OFFLINE,
            Str("player", player),
            Str("id", id),
        )
    class RecoveryApplyDead(player: String, id: String) :
        Message(
            MessageKey.RECOVERY_APPLY_DEAD,
            Str("player", player),
            Str("id", id),
        )
    class RecoveryApplyFailed(id: String) : Message(MessageKey.RECOVERY_APPLY_FAILED, Str("id", id))
    class RecoveryDiscarded(id: String) : Message(MessageKey.RECOVERY_DISCARDED, Str("id", id))
}

enum class MessageKey {
    PREFIX,

    USAGE_ROOT,
    USAGE_ARENA,
    USAGE_ARENA_OPS,
    USAGE_LOBBY,
    USAGE_CREATE,
    USAGE_SPAWN,
    USAGE_KIT,
    USAGE_SIGN,
    USAGE_CHALLENGE,
    USAGE_RECOVERY,

    COMMAND_PLAYER_ONLY,
    COMMAND_BLOCKED,

    LOBBY_SET,

    ARENA_EXISTS,
    ARENA_NOT_FOUND,
    ARENA_CREATED,
    ARENA_REMOVED,
    ARENA_SPAWN_SET,
    ARENA_ENABLED,
    ARENA_ALREADY_ENABLED,
    ARENA_DISABLED,
    ARENA_ALREADY_DISABLED,
    ARENA_MISSING_SPAWNS,
    ARENA_SETUP_MISSING_SPAWNS,
    ARENA_SETUP_MISSING_KIT,
    ARENA_SETUP_MISSING_LOBBY,
    ARENA_SETUP_MISSING_SIGN,
    ARENA_KIT_SET,
    ARENA_NOT_ENABLED,

    ARENA_INFO_HEADER,
    ARENA_INFO_STATE,
    ARENA_INFO_VERSUS,
    ARENA_INFO_WIN_COUNT,

    MATCH_JOINED,
    MATCH_WAIT_ONE_MORE,
    MATCH_ALREADY_JOINED,
    MATCH_IN_GAME,
    MATCH_RESTORE_PENDING,
    MATCH_LEFT,
    MATCH_LEFT_FORFEIT,
    MATCH_NOT_JOINED,
    MATCH_COUNTDOWN_CANCELLED_WAITING,
    MATCH_COUNTDOWN_CANCELLED,
    MATCH_COUNTDOWN_ABORTED,
    MATCH_TELEPORT_IN,
    MATCH_GAME_START,
    MATCH_START_IN,
    MATCH_ROUND_START,
    MATCH_ROUND_WINNER,
    MATCH_CHAMPION,

    CHALLENGE_SENT,
    CHALLENGE_RECEIVED,
    CHALLENGE_ACCEPTED_BY,
    CHALLENGE_ACCEPTED_OF,
    CHALLENGE_DENIED_BY,
    CHALLENGE_DENIED_OF,
    CHALLENGE_CANCELLED_TO,
    CHALLENGE_CANCELLED_BY,
    CHALLENGE_EXPIRED_TO,
    CHALLENGE_EXPIRED_FROM,
    CHALLENGE_NONE,
    CHALLENGE_INVALID_WINS,
    CHALLENGE_KIT_PRESENT,
    CHALLENGE_KIT_ABSENT,
    CHALLENGE_SELF,
    CHALLENGE_TARGET_OFFLINE,
    CHALLENGE_TARGET_IN_MATCH,
    CHALLENGE_ALREADY_PENDING,
    CHALLENGE_TARGET_ALREADY_CHALLENGED,
    CHALLENGE_ARENA_BUSY,
    CHALLENGE_RESTORE_PENDING,
    CHALLENGE_ARENA_UNSPECIFIED,
    CHALLENGE_NO_ARENA,

    STATS_WIN,
    STATS_LOSS,
    STATS_RATIO,
    STATS_NONE,
    STATS_COOLDOWN,

    SIGN_LOOK_AT,
    SIGN_TAKEN,
    SIGN_REMOVED,
    SIGN_NOT_REGISTERED,
    SIGN_TITLE,
    SIGN_ARENA,
    SIGN_JOIN,
    SIGN_CANNOT_JOIN,

    STATE_WAITING,
    STATE_ONEMORE,
    STATE_COUNTDOWN,
    STATE_INGAME,
    STATE_DISABLED,

    SCOREBOARD_TITLE,
    SCOREBOARD_ENTRY,

    RECOVERY_NONE,
    RECOVERY_HEADER,
    RECOVERY_ENTRY,
    RECOVERY_STATUS_OFFLINE,
    RECOVERY_STATUS_DEAD,
    RECOVERY_STATUS_ONLINE,
    RECOVERY_STATUS_UNREADABLE,
    RECOVERY_UNAVAILABLE,
    RECOVERY_APPLIED,
    RECOVERY_NOT_FOUND,
    RECOVERY_APPLY_UNREADABLE,
    RECOVERY_APPLY_OFFLINE,
    RECOVERY_APPLY_DEAD,
    RECOVERY_APPLY_FAILED,
    RECOVERY_DISCARDED,
}
