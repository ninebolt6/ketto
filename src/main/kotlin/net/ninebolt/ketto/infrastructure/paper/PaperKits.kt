package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.KitPort
import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.domain.Arena
import net.ninebolt.ketto.infrastructure.persistence.SqliteKitStore
import org.bukkit.Server
import org.bukkit.entity.Item
import org.bukkit.entity.Projectile
import kotlin.uuid.Uuid

class PaperKits(
    private val kitStore: SqliteKitStore,
    private val lookup: PaperPlayerLookup,
    private val server: Server,
) : KitPort {

    private val kits = mutableMapOf<Arena.Id, PaperInventorySnapshot>()

    override fun forgetKit(arena: Arena.Id) {
        kits.remove(arena)
    }

    override fun hasKit(arena: Arena.Id): Boolean = kitStore.hasArenaKit(arena.name)

    override fun applyKit(arena: Arena.Id, playerId: Uuid) {
        val player = lookup.find(playerId)
            ?: throw PersistenceException("Player $playerId is not available for kit apply")
        PaperTransientItems.discard(player)
        val kit = kits.getOrPut(arena) { kitStore.loadArenaKit(arena.name) }
        KitOwnership.tag(kit, arena).apply(player.inventory)
    }

    override fun discardArenaKitResidue(arena: Arena.Id) {
        server.worlds.forEach { world ->
            world.entities.forEach { entity ->
                val matches = when (entity) {
                    is Item -> KitOwnership.matches(entity.itemStack, arena)
                    is Projectile -> KitOwnership.matches(entity, arena)
                    else -> false
                }
                if (matches) entity.remove()
            }
        }
    }

    override fun saveKit(arena: Arena.Id, playerId: Uuid) {
        val player = lookup.find(playerId)
            ?: throw PersistenceException("Player $playerId is not available for kit capture")
        val kit = PaperInventorySnapshot.capture(player.inventory)
        kitStore.saveArenaKit(arena.name, kit)
        kits[arena] = kit
    }

    override fun stripKit(playerId: Uuid) {
        val player = lookup.find(playerId)
            ?: throw PersistenceException("Player $playerId is not available for kit strip")
        PaperTransientItems.discard(player)
        player.inventory.clear()
    }
}
