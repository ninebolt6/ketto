package net.ninebolt.ketto.domain

// Out of scope by design: third-party potion effects, unattributable interference (e.g. third-party lava),
// and igniting pre-existing TNT; wind-charge knockback can remain though its damage is blocked.
data class ParticipantRestrictions private constructor(
    val horizontalMoveFrozen: Boolean,
    val damagePolicy: DamagePolicy,
    val teleportRestriction: TeleportRestriction,
    val blockBreakCancelled: Boolean,
    // Placing is cancelled because placed blocks could not be removed while breaking is denied.
    val blockPlaceCancelled: Boolean,
    // The start-of-match backup overwrites the inventory after the kit swap, so drops could otherwise carry items out.
    val itemDropCancelled: Boolean,
    val inventoryTransferCancelled: Boolean,
    val itemPickupCancelled: Boolean,
    val commandRestriction: CommandRestriction,
) {
    companion object {
        val returning: ParticipantRestrictions = ParticipantRestrictions(
            horizontalMoveFrozen = false,
            damagePolicy = DamagePolicy.BLOCKED,
            teleportRestriction = TeleportRestriction.PLUGIN_ONLY,
            blockBreakCancelled = true,
            blockPlaceCancelled = true,
            itemDropCancelled = true,
            inventoryTransferCancelled = true,
            itemPickupCancelled = true,
            commandRestriction = CommandRestriction.BLOCKED,
        )

        fun forState(kind: ArenaState.Kind): ParticipantRestrictions = when (kind) {
            ArenaState.Kind.ROUNDCOUNTDOWN -> ParticipantRestrictions(
                horizontalMoveFrozen = true,
                damagePolicy = DamagePolicy.BLOCKED,
                teleportRestriction = TeleportRestriction.PLUGIN_ONLY,
                blockBreakCancelled = true,
                blockPlaceCancelled = true,
                itemDropCancelled = true,
                inventoryTransferCancelled = true,
                itemPickupCancelled = true,
                commandRestriction = CommandRestriction.LEAVE_ONLY,
            )

            ArenaState.Kind.INGAME -> ParticipantRestrictions(
                horizontalMoveFrozen = false,
                damagePolicy = DamagePolicy.OPPONENT_ONLY,
                teleportRestriction = TeleportRestriction.ENDER_PEARL_ONLY,
                blockBreakCancelled = true,
                blockPlaceCancelled = true,
                itemDropCancelled = true,
                inventoryTransferCancelled = true,
                itemPickupCancelled = true,
                commandRestriction = CommandRestriction.LEAVE_ONLY,
            )

            ArenaState.Kind.COUNTDOWN -> ParticipantRestrictions(
                horizontalMoveFrozen = false,
                damagePolicy = DamagePolicy.UNRESTRICTED,
                teleportRestriction = TeleportRestriction.ENDER_PEARL_ONLY,
                blockBreakCancelled = false,
                blockPlaceCancelled = false,
                itemDropCancelled = false,
                inventoryTransferCancelled = false,
                itemPickupCancelled = false,
                commandRestriction = CommandRestriction.LEAVE_ONLY,
            )

            ArenaState.Kind.ONEMORE -> ParticipantRestrictions(
                horizontalMoveFrozen = false,
                damagePolicy = DamagePolicy.UNRESTRICTED,
                teleportRestriction = TeleportRestriction.UNRESTRICTED,
                blockBreakCancelled = false,
                blockPlaceCancelled = false,
                itemDropCancelled = false,
                inventoryTransferCancelled = false,
                itemPickupCancelled = false,
                commandRestriction = CommandRestriction.UNRESTRICTED,
            )

            // No transition leaves participants in WAITING; commands remain blocked as a fail-closed default.
            ArenaState.Kind.WAITING -> ParticipantRestrictions(
                horizontalMoveFrozen = false,
                damagePolicy = DamagePolicy.UNRESTRICTED,
                teleportRestriction = TeleportRestriction.UNRESTRICTED,
                blockBreakCancelled = false,
                blockPlaceCancelled = false,
                itemDropCancelled = false,
                inventoryTransferCancelled = false,
                itemPickupCancelled = false,
                commandRestriction = CommandRestriction.BLOCKED,
            )
        }
    }
}
