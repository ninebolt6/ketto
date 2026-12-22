package net.ninebolt.ketto.domain

import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommandRestrictionTest {

    @Test
    fun `unrestricted allows every command`() {
        CommandKind.entries.forEach { kind ->
            assertTrue(CommandRestriction.UNRESTRICTED.allows(kind), "$kind")
        }
    }

    @Test
    fun `leave only allows leave and blocks everything else`() {
        assertTrue(CommandRestriction.LEAVE_ONLY.allows(CommandKind.LEAVE))
        assertFalse(CommandRestriction.LEAVE_ONLY.allows(CommandKind.FORFEIT))
        assertFalse(CommandRestriction.LEAVE_ONLY.allows(CommandKind.OTHER))
    }

    @Test
    fun `forfeit only allows forfeit and blocks everything else`() {
        assertFalse(CommandRestriction.FORFEIT_ONLY.allows(CommandKind.LEAVE))
        assertTrue(CommandRestriction.FORFEIT_ONLY.allows(CommandKind.FORFEIT))
        assertFalse(CommandRestriction.FORFEIT_ONLY.allows(CommandKind.OTHER))
    }

    @Test
    fun `blocked denies every command`() {
        CommandKind.entries.forEach { kind ->
            assertFalse(CommandRestriction.BLOCKED.allows(kind), "$kind")
        }
    }
}
