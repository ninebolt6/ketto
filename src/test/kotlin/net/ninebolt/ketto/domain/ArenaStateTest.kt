package net.ninebolt.ketto.domain

import net.ninebolt.ketto.domain.fixtures.carol
import net.ninebolt.ketto.domain.fixtures.matchForKind
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ArenaStateTest {

    @Test
    fun `isJoinable matches whether a fresh participant can join`() {
        ArenaState.Kind.entries.forEach { kind ->
            val match = matchForKind(kind)
            val joined = match.join(carol).outcome != JoinOutcome.Rejected
            assertEquals(kind.isJoinable(), joined, kind.name)
        }
    }
}
