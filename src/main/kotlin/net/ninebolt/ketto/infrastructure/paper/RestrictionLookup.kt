package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.InventoryRecoveryService
import net.ninebolt.ketto.application.MatchParticipationService
import net.ninebolt.ketto.domain.ParticipantRestrictions
import org.bukkit.entity.Player
import kotlin.uuid.toKotlinUuid

class RestrictionLookup(
    private val participation: MatchParticipationService,
    private val recovery: InventoryRecoveryService,
) {

    fun custodyOutstanding(player: Player): Boolean = recovery.custodyOutstanding(player.uniqueId.toKotlinUuid())

    fun of(player: Player): ParticipantRestrictions? {
        val id = player.uniqueId.toKotlinUuid()
        val match = participation.findMatchOf(id)
        return when {
            match != null -> ParticipantRestrictions.forState(match.state.kind)
            recovery.custodyOutstanding(id) -> ParticipantRestrictions.returning
            else -> null
        }
    }
}
