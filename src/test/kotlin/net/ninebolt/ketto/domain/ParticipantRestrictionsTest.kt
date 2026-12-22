package net.ninebolt.ketto.domain

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class ParticipantRestrictionsTest {

    @Test
    fun `restrictions matrix matches waiting states`() {
        assertRestrictions(
            ArenaState.Kind.WAITING,
            ExpectedRestrictions(commandRestriction = CommandRestriction.BLOCKED),
        )
        assertRestrictions(
            ArenaState.Kind.ONEMORE,
            ExpectedRestrictions(commandRestriction = CommandRestriction.UNRESTRICTED),
        )
        assertRestrictions(
            ArenaState.Kind.COUNTDOWN,
            ExpectedRestrictions(
                teleportRestriction = TeleportRestriction.ENDER_PEARL_ONLY,
                commandRestriction = CommandRestriction.LEAVE_ONLY,
            ),
        )
    }

    @Test
    fun `restrictions matrix matches active states`() {
        assertRestrictions(
            ArenaState.Kind.ROUNDCOUNTDOWN,
            ExpectedRestrictions(
                horizontalMoveFrozen = true,
                damagePolicy = DamagePolicy.BLOCKED,
                teleportRestriction = TeleportRestriction.PLUGIN_ONLY,
                blockBreakCancelled = true,
                blockPlaceCancelled = true,
                itemDropCancelled = true,
                inventoryTransferCancelled = true,
                itemPickupCancelled = true,
                commandRestriction = CommandRestriction.FORFEIT_ONLY,
            ),
        )
        assertRestrictions(
            ArenaState.Kind.INGAME,
            ExpectedRestrictions(
                damagePolicy = DamagePolicy.OPPONENT_ONLY,
                teleportRestriction = TeleportRestriction.ENDER_PEARL_ONLY,
                blockBreakCancelled = true,
                blockPlaceCancelled = true,
                itemDropCancelled = true,
                inventoryTransferCancelled = true,
                itemPickupCancelled = true,
                commandRestriction = CommandRestriction.FORFEIT_ONLY,
            ),
        )
    }

    private fun assertRestrictions(state: ArenaState.Kind, expected: ExpectedRestrictions) {
        val r = ParticipantRestrictions.forState(state)
        assertEquals(expected.horizontalMoveFrozen, r.horizontalMoveFrozen, "$state.horizontalMoveFrozen")
        assertEquals(expected.damagePolicy, r.damagePolicy, "$state.damagePolicy")
        assertEquals(expected.teleportRestriction, r.teleportRestriction, "$state.teleportRestriction")
        assertEquals(expected.blockBreakCancelled, r.blockBreakCancelled, "$state.blockBreakCancelled")
        assertEquals(expected.blockPlaceCancelled, r.blockPlaceCancelled, "$state.blockPlaceCancelled")
        assertEquals(expected.itemDropCancelled, r.itemDropCancelled, "$state.itemDropCancelled")
        assertEquals(
            expected.inventoryTransferCancelled,
            r.inventoryTransferCancelled,
            "$state.inventoryTransferCancelled",
        )
        assertEquals(expected.itemPickupCancelled, r.itemPickupCancelled, "$state.itemPickupCancelled")
        assertEquals(expected.commandRestriction, r.commandRestriction, "$state.commandRestriction")
    }
}

private data class ExpectedRestrictions(
    val horizontalMoveFrozen: Boolean = false,
    val damagePolicy: DamagePolicy = DamagePolicy.UNRESTRICTED,
    val teleportRestriction: TeleportRestriction = TeleportRestriction.UNRESTRICTED,
    val blockBreakCancelled: Boolean = false,
    val blockPlaceCancelled: Boolean = false,
    val itemDropCancelled: Boolean = false,
    val inventoryTransferCancelled: Boolean = false,
    val itemPickupCancelled: Boolean = false,
    val commandRestriction: CommandRestriction = CommandRestriction.UNRESTRICTED,
)
