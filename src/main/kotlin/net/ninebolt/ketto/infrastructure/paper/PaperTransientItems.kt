package net.ninebolt.ketto.infrastructure.paper

import org.bukkit.entity.Player
import org.bukkit.event.inventory.InventoryType
import org.bukkit.inventory.CraftingInventory
import org.bukkit.inventory.ItemStack

internal object PaperTransientItems {

    @Suppress("UsePropertyAccessSyntax")
    fun reclaim(player: Player) {
        val inventory = player.inventory
        val cursor = player.itemOnCursor
        if (!cursor.isEmpty) {
            dropOverflow(player, inventory.addItem(cursor))
            player.setItemOnCursor(null)
        }
        craftingGrid(player)?.let { grid ->
            val matrix = grid.matrix
            matrix.forEach { item -> if (item != null) dropOverflow(player, inventory.addItem(item)) }
            // The result is derived from the matrix, so it is discarded instead of reclaimed
            grid.setMatrix(arrayOfNulls(matrix.size))
            grid.setResult(null)
        }
        player.closeInventory()
    }

    @Suppress("UsePropertyAccessSyntax")
    fun discard(player: Player) {
        player.setItemOnCursor(null)
        craftingGrid(player)?.clear()
        player.closeInventory()
    }

    // The view's top inventory is nullable only under MockBukkit, whose default CRAFTING view carries none
    private fun craftingGrid(player: Player): CraftingInventory? {
        val view = player.openInventory
        if (view.type != InventoryType.CRAFTING) return null
        return view.topInventory as? CraftingInventory
    }

    private fun dropOverflow(player: Player, leftovers: Map<Int, ItemStack>) {
        leftovers.values.forEach { player.world.dropItemNaturally(player.location, it) }
    }
}
