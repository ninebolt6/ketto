package net.ninebolt.ketto.application

import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.domain.ArenaMatch
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.JoinOutcome
import net.ninebolt.ketto.domain.RequiredWins
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.domain.fixtures.arenaId
import net.ninebolt.ketto.domain.fixtures.newParticipant
import net.ninebolt.ketto.domain.fixtures.testRequiredWins
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.uuid.Uuid

class ArenaSessionsTest {

    private fun ArenaSessions.install(name: String) = installArena(
        Arena.Enabled.restored(
            arenaId(name),
            WorldPosition.new("world", 1.0, 64.0, 1.0),
            WorldPosition.new("world", 2.0, 64.0, 2.0),
        ),
    )

    private fun match(name: String, state: ArenaState): ArenaMatch {
        val created = ArenaMatch.new(arenaId(name))
        return when (state) {
            ArenaState.Waiting -> created
            is ArenaState.OneMore -> created.join(state.participant, testRequiredWins).match
            else -> error("unsupported fixture state: $state")
        }
    }

    @Test
    fun `stale removal diff does not unregister a player who moved arenas`() {
        val sessions = ArenaSessions(RequiredWins.of(3))
        sessions.install("a1")
        sessions.install("a2")
        val p = newParticipant("Alice")
        sessions.putMatch(match("a1", ArenaState.OneMore(p)))
        sessions.putMatch(match("a2", ArenaState.OneMore(p)))
        assertEquals(arenaId("a2"), sessions.findArenaIdOf(p.id))

        sessions.putMatch(match("a1", ArenaState.Waiting))
        assertEquals(arenaId("a2"), sessions.findArenaIdOf(p.id))
        assertTrue(sessions.isJoined(p.id))
    }

    @Test
    fun `rejected transition leaves the match untouched`() {
        val sessions = ArenaSessions(RequiredWins.of(3))
        sessions.install("a1")
        val p = newParticipant("Alice")
        sessions.putMatch(match("a1", ArenaState.OneMore(p)))

        val rejected = sessions.transact(arenaId("a1")) { it.join(p, testRequiredWins) }
        assertEquals(JoinOutcome.Rejected, rejected?.outcome)
        assertEquals(listOf(p), sessions.findMatch(arenaId("a1"))!!.participants)
    }

    @Test
    fun `reads on unknown ids and names return null`() {
        val sessions = ArenaSessions(RequiredWins.of(3))
        val id = arenaId("nope")
        assertNull(sessions.findArena(id))
        assertNull(sessions.findMatch(id))
        assertNull(sessions.findEntry(id))
        assertNull(sessions.findArenaId("nope"))
        assertNull(sessions.findArena("nope"))
        assertNull(sessions.findEnabledArena(id))
        assertNull(sessions.findArenaIdOf(Uuid.random()))
        assertFalse(sessions.isJoined(Uuid.random()))
    }

    @Test
    fun `resolveArenaId tolerates names that are not valid arena ids`() {
        val sessions = ArenaSessions(RequiredWins.of(3))
        sessions.install("a1")
        assertNull(sessions.findArenaId("create"))
        assertNull(sessions.findArenaId("  "))
    }

    @Test
    fun `resolveArenaId falls back to a case-insensitive match`() {
        val sessions = ArenaSessions(RequiredWins.of(3))
        sessions.install("a1")
        assertEquals(arenaId("a1"), sessions.findArenaId("A1"))
        assertEquals(arenaId("a1"), sessions.findArena("A1")?.id)
    }

    @Test
    fun `arenaIdOf returns null for a player outside every match`() {
        val sessions = ArenaSessions(RequiredWins.of(3))
        sessions.install("a1")
        assertNull(sessions.findArenaIdOf(Uuid.random()))
        val p = newParticipant("Alice")
        sessions.putMatch(match("a1", ArenaState.OneMore(p)))
        assertNull(sessions.findArenaIdOf(Uuid.random()))
        assertFalse(sessions.isJoined(Uuid.random()))
        assertEquals(arenaId("a1"), sessions.findArenaIdOf(Uuid.parse(p.id.toString())))
    }

    @Test
    fun `enabledArena returns null for a disabled arena`() {
        val sessions = ArenaSessions(RequiredWins.of(3))
        val id = arenaId("a1")
        sessions.installArena(Arena.Disabled.new(id))
        assertNull(sessions.findEnabledArena(id))
    }

    @Test
    fun `mutators on an unknown arena are no-ops`() {
        val sessions = ArenaSessions(RequiredWins.of(3))
        val id = arenaId("nope")
        sessions.removeArena(id)
        sessions.replaceArena(Arena.Disabled.new(id))
        sessions.putMatch(match("nope", ArenaState.Waiting))
        assertNull(sessions.transact(id) { it.abort() })
        assertTrue(sessions.arenaIds().isEmpty())
    }

    @Test
    fun `putting the identical match instance is a no-op`() {
        val sessions = ArenaSessions(RequiredWins.of(3))
        sessions.install("a1")
        val current = sessions.findMatch(arenaId("a1"))!!
        sessions.putMatch(current)
        assertSame(current, sessions.findMatch(arenaId("a1")))
    }

    @Test
    fun `reinstalling an arena resets the match and drops the participant index`() {
        val sessions = ArenaSessions(RequiredWins.of(3))
        sessions.install("a1")
        val p = newParticipant("Alice")
        sessions.putMatch(match("a1", ArenaState.OneMore(p)))

        sessions.install("a1")

        assertFalse(sessions.isJoined(p.id))
        assertEquals(ArenaState.Kind.WAITING, sessions.findMatch(arenaId("a1"))!!.state.kind)
    }

    @Test
    fun `removing an arena unregisters its participants`() {
        val sessions = ArenaSessions(RequiredWins.of(3))
        sessions.install("a1")
        val p = newParticipant("Alice")
        sessions.putMatch(match("a1", ArenaState.OneMore(p)))

        sessions.removeArena(arenaId("a1"))

        assertNull(sessions.findArena(arenaId("a1")))
        assertFalse(sessions.isJoined(p.id))
        assertNull(sessions.findArenaIdOf(p.id))
    }

    @Test
    fun `join listeners hear each newly added participant once`() {
        val sessions = ArenaSessions(RequiredWins.of(3))
        val joined = mutableListOf<Uuid>()
        sessions.onPlayerJoined { joined += it }
        sessions.install("a1")
        val first = newParticipant("First")
        val second = newParticipant("Second")

        sessions.transact(arenaId("a1")) { it.join(first, testRequiredWins) }
        sessions.transact(arenaId("a1")) { it.join(second, testRequiredWins) }
        sessions.transact(arenaId("a1")) { it.beginMatch() }
        sessions.transact(arenaId("a1")) { it.leave(first.id) }

        assertEquals(listOf(first.id, second.id), joined)
    }
}
