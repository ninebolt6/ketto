package net.ninebolt.ketto.infrastructure.paper

import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.itemEntity
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryAction
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryMoveItemEvent
import org.bukkit.event.inventory.InventoryPickupItemEvent
import org.bukkit.event.inventory.InventoryType
import org.bukkit.inventory.ItemStack
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import org.mockbukkit.mockbukkit.inventory.InventoryViewMock
import java.io.File
import kotlin.test.assertEquals

class ArenaInventoryGuardListenerTest {

    @TempDir
    lateinit var folder: File

    private lateinit var env: TestEnv
    private lateinit var outsider: Player
    private lateinit var tagged: ItemStack

    @BeforeEach
    fun setup() {
        env = TestEnv(folder)
        outsider = env.player("Outsider")
        tagged = KitOwnership.tag(env.item(Material.DIAMOND_SWORD), env.newArena())!!
    }

    @AfterEach
    fun tearDown() {
        env.close()
    }

    enum class TaggedAt { CLICKED_SLOT, CURSOR, HOTBAR, OFFHAND }

    enum class ClickCase(
        val taggedAt: TaggedAt,
        val rawSlot: Int,
        val click: ClickType,
        val cancelled: Boolean,
    ) {
        TAKE_FROM_CHEST(TaggedAt.CLICKED_SLOT, CHEST_SLOT, ClickType.LEFT, true),
        SHIFT_INTO_CHEST(TaggedAt.CLICKED_SLOT, OWN_SLOT, ClickType.SHIFT_LEFT, true),
        PICK_UP_OWN(TaggedAt.CLICKED_SLOT, OWN_SLOT, ClickType.LEFT, false),
        PLACE_INTO_CHEST(TaggedAt.CURSOR, CHEST_SLOT, ClickType.LEFT, true),
        COLLECT_FROM_CHEST(TaggedAt.CURSOR, OWN_SLOT, ClickType.DOUBLE_CLICK, true),
        PLACE_INTO_OWN(TaggedAt.CURSOR, OWN_SLOT, ClickType.LEFT, false),
        DROP_OUTSIDE(TaggedAt.CURSOR, InventoryViewMock.OUTSIDE, ClickType.LEFT, false),
        HOTBAR_INTO_CHEST(TaggedAt.HOTBAR, CHEST_SLOT, ClickType.NUMBER_KEY, true),
        HOTBAR_INTO_OWN(TaggedAt.HOTBAR, OWN_SLOT, ClickType.NUMBER_KEY, false),
        OFFHAND_INTO_CHEST(TaggedAt.OFFHAND, CHEST_SLOT, ClickType.SWAP_OFFHAND, true),
        OFFHAND_INTO_OWN(TaggedAt.OFFHAND, OWN_SLOT, ClickType.SWAP_OFFHAND, false),
        OFFHAND_UNINVOLVED(TaggedAt.OFFHAND, CHEST_SLOT, ClickType.LEFT, false),
    }

    @ParameterizedTest
    @EnumSource
    @Suppress("DEPRECATION")
    fun `clicks outside a match are cancelled only when a tagged item crosses inventories`(case: ClickCase) {
        val view = chestView()
        when (case.taggedAt) {
            TaggedAt.CLICKED_SLOT -> view.setItem(case.rawSlot, tagged)
            TaggedAt.HOTBAR -> outsider.inventory.setItem(HOTBAR_BUTTON, tagged)
            TaggedAt.OFFHAND -> outsider.inventory.setItemInOffHand(tagged)
            TaggedAt.CURSOR -> Unit
        }
        val event = InventoryClickEvent(
            view,
            InventoryType.SlotType.CONTAINER,
            case.rawSlot,
            case.click,
            InventoryAction.UNKNOWN,
            if (case.click == ClickType.NUMBER_KEY) HOTBAR_BUTTON else -1,
        )
        if (case.taggedAt == TaggedAt.CURSOR) event.setCursor(tagged)

        env.fire(event)

        assertEquals(case.cancelled, event.isCancelled)
    }

    @Test
    fun `drags outside a match are cancelled only when a tagged item reaches the foreign inventory`() {
        listOf(
            Triple(CHEST_SLOT, tagged, true),
            Triple(OWN_SLOT, tagged, false),
            Triple(CHEST_SLOT, env.item(Material.STONE), false),
        ).forEach { (rawSlot, item, cancelled) ->
            val event = InventoryDragEvent(chestView(), null, item, false, mapOf(rawSlot to item))
            env.fire(event)
            assertEquals(cancelled, event.isCancelled, "slot=$rawSlot item=${item.type}")
        }
    }

    @Test
    fun `hoppers move and collect only untagged items`() {
        val source = env.server.createInventory(null, InventoryType.CHEST)
        val hopper = env.server.createInventory(null, InventoryType.HOPPER)
        listOf(tagged to true, env.item(Material.STONE) to false).forEach { (item, cancelled) ->
            val move = InventoryMoveItemEvent(source, item, hopper, true)
            env.fire(move)
            assertEquals(cancelled, move.isCancelled, "move ${item.type}")

            val pickup = InventoryPickupItemEvent(hopper, env.itemEntity().also { it.itemStack = item })
            env.fire(pickup)
            assertEquals(cancelled, pickup.isCancelled, "pickup ${item.type}")
        }
    }

    private fun chestView(): InventoryViewMock {
        val top = env.server.createInventory(null, InventoryType.CHEST)
        return object : InventoryViewMock(outsider, top, outsider.inventory, top.type) {}
    }

    private companion object {
        const val CHEST_SLOT = 0
        const val OWN_SLOT = 30
        const val HOTBAR_BUTTON = 2
    }
}
