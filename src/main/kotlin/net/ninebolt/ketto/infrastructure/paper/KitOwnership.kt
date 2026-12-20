package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.application.port.PersistenceException
import net.ninebolt.ketto.domain.Arena
import org.bukkit.NamespacedKey
import org.bukkit.block.Container
import org.bukkit.entity.AbstractArrow
import org.bukkit.entity.Projectile
import org.bukkit.entity.Trident
import org.bukkit.inventory.ItemStack
import org.bukkit.inventory.meta.BlockStateMeta
import org.bukkit.inventory.meta.BundleMeta
import org.bukkit.inventory.meta.CrossbowMeta
import org.bukkit.persistence.PersistentDataType

internal object KitOwnership {
    private val arenaKey = NamespacedKey("ketto", "kit_arena")

    fun tag(item: ItemStack?, arena: Arena.Id): ItemStack? {
        if (item == null || item.isEmpty) return item?.clone()
        val tagged = item.clone()
        val meta = tagged.itemMeta
            ?: throw PersistenceException("Kit item ${item.type} cannot carry ownership metadata")
        meta.persistentDataContainer.set(arenaKey, PersistentDataType.STRING, arena.name)
        if (meta is BundleMeta) {
            meta.setItems(meta.items.mapNotNull { tag(it, arena) })
        }
        if (meta is CrossbowMeta && meta.hasChargedProjectiles()) {
            meta.setChargedProjectiles(meta.chargedProjectiles.mapNotNull { tag(it, arena) })
        }
        if (meta is BlockStateMeta && meta.hasBlockState()) {
            val container = meta.blockState as? Container
            if (container != null) {
                container.inventory.contents = container.inventory.contents.map { tag(it, arena) }.toTypedArray()
                meta.blockState = container
            }
        }
        tagged.itemMeta = meta
        return tagged
    }

    fun tag(snapshot: PaperInventorySnapshot, arena: Arena.Id): PaperInventorySnapshot = snapshot.copy(
        armor = snapshot.armor.map { tag(it, arena) },
        items = snapshot.items.map { tag(it, arena) },
    )

    fun arenaOf(item: ItemStack?): String? {
        if (item == null || item.isEmpty) return null
        return item.itemMeta?.persistentDataContainer?.get(arenaKey, PersistentDataType.STRING)
    }

    fun arenaOf(projectile: Projectile): String? {
        val data = projectile.persistentDataContainer
        return data.get(arenaKey, PersistentDataType.STRING)
    }

    fun mark(projectile: Projectile, arena: String) {
        projectile.persistentDataContainer.set(arenaKey, PersistentDataType.STRING, arena)
        projectile.isPersistent = false
        if (projectile is AbstractArrow) {
            // Trident pickup events fire only while pickup is allowed, and loyalty returns must remain cancellable
            projectile.pickupStatus = if (projectile is Trident) {
                AbstractArrow.PickupStatus.ALLOWED
            } else {
                AbstractArrow.PickupStatus.DISALLOWED
            }
        }
    }

    fun inherit(projectile: Projectile, vararg sources: ItemStack?): Boolean {
        val arena = sources.firstNotNullOfOrNull(::arenaOf) ?: return false
        mark(projectile, arena)
        return true
    }

    fun matches(item: ItemStack?, arena: Arena.Id): Boolean = arenaOf(item) == arena.name

    fun matches(projectile: Projectile, arena: Arena.Id): Boolean = arenaOf(projectile) == arena.name
}
