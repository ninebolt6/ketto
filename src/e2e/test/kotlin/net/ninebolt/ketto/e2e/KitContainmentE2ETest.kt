package net.ninebolt.ketto.e2e

import net.ninebolt.ketto.e2e.fixtures.Bot
import net.ninebolt.ketto.e2e.fixtures.DuelScenario
import net.ninebolt.ketto.e2e.fixtures.PaperServer
import net.ninebolt.ketto.e2e.fixtures.PaperServerExtension
import net.ninebolt.ketto.e2e.fixtures.StandingSpot
import net.ninebolt.ketto.e2e.fixtures.awaitBlock
import net.ninebolt.ketto.e2e.fixtures.awaitEntity
import net.ninebolt.ketto.e2e.fixtures.awaitEntityData
import net.ninebolt.ketto.e2e.fixtures.awaitItem
import net.ninebolt.ketto.e2e.fixtures.awaitNoEntity
import net.ninebolt.ketto.e2e.fixtures.awaitNoItem
import net.ninebolt.ketto.e2e.fixtures.entityPosition
import net.ninebolt.ketto.e2e.fixtures.standAt
import net.ninebolt.ketto.e2e.fixtures.waitTicks
import org.geysermc.mcprotocollib.protocol.data.game.entity.`object`.Direction
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import kotlin.test.assertTrue

@ExtendWith(PaperServerExtension::class)
class KitContainmentE2ETest {
    @Test
    fun `kit projectiles are tagged and removed when the match ends`(server: PaperServer) {
        val duel = DuelScenario(
            server,
            kitItem = "minecraft:bow",
            extraKitItems = listOf(
                "minecraft:arrow" to 1,
                "minecraft:trident[minecraft:enchantments={\"minecraft:loyalty\":3}]" to 1,
                "minecraft:diamond_sword" to 1,
            ),
        )
        duel.joinAndStart()
        val carol = server.bot("Carol")

        val kitData = server.command("data get entity Alice SelectedItem")
        assertTrue(kitData.contains("ketto:kit_arena"), kitData)

        duel.alice.look(0f, 55f)
        duel.alice.useItem()
        server.waitTicks(12)
        duel.alice.releaseUseItem()
        server.awaitEntity("minecraft:arrow")
        server.awaitNoItem(duel.alice, "minecraft:arrow")

        val arrowData = server.command("data get entity @e[type=minecraft:arrow,limit=1] BukkitValues")
        assertTrue(arrowData.contains("ketto:kit_arena"), arrowData)
        val pickupStatus = server.command("data get entity @e[type=minecraft:arrow,limit=1] pickup")
        assertTrue(pickupStatus.contains("0b"), pickupStatus)

        server.awaitEntityData("minecraft:arrow", "inGround", "1b")
        val arrowSpot = server.entityPosition("minecraft:arrow")
        server.standAt(carol, StandingSpot(arrowSpot.x + 1.5, 64.0, arrowSpot.z))
        carol.walkTo(arrowSpot.x, arrowSpot.z)
        server.waitTicks(10)
        server.awaitNoItem(carol, "minecraft:arrow")
        server.standAt(carol, StandingSpot(arrowSpot.x + 8.0, 64.0, arrowSpot.z))

        duel.alice.selectHotbar(2)
        server.awaitItem(duel.alice, "weapon.mainhand", "minecraft:trident")
        duel.alice.useItem()
        server.waitTicks(12)
        duel.alice.releaseUseItem()
        server.awaitEntity("minecraft:trident")
        server.awaitNoItem(duel.alice, "minecraft:trident")

        val tridentData = server.command("data get entity @e[type=minecraft:trident,limit=1] BukkitValues")
        assertTrue(tridentData.contains("ketto:kit_arena"), tridentData)
        val tridentItem = server.command("data get entity @e[type=minecraft:trident,limit=1] item")
        assertTrue(tridentItem.contains("loyalty"), tridentItem)
        val tridentPickup = server.command("data get entity @e[type=minecraft:trident,limit=1] pickup")
        assertTrue(tridentPickup.contains("1b"), tridentPickup)

        server.waitTicks(100)
        server.awaitNoItem(duel.alice, "minecraft:trident")
        server.awaitNoEntity("minecraft:trident")

        duel.alice.selectHotbar(3)
        server.awaitItem(duel.alice, "weapon.mainhand", "minecraft:diamond_sword")
        duel.aliceDefeatsBob()

        server.awaitNoEntity("minecraft:arrow")
        server.awaitNoEntity("minecraft:trident")
        server.awaitItem(duel.alice, "hotbar.0", "minecraft:bread[count=3]")
        server.awaitNoItem(duel.alice, "minecraft:bow")
        server.awaitNoItem(duel.alice, "minecraft:arrow")
        server.awaitNoItem(duel.alice, "minecraft:trident")
        server.awaitNoItem(duel.alice, "minecraft:diamond_sword")
    }

    @Test
    fun `tagged items cannot escape outside a match`(server: PaperServer) {
        server.configurePlugin(
            """
            language: auto
            default-language: en
            required-wins: 1
            """.trimIndent(),
        )
        server.start()
        val player = server.bot("Alice")

        server.command("item replace entity Alice weapon.mainhand with minecraft:diamond_sword")
        server.awaitItem(player, "weapon.mainhand", "minecraft:diamond_sword")
        player.dropItem()
        server.waitTicks(2)
        server.awaitNoItem(player, "minecraft:diamond_sword")

        val taggedSword = tagged("minecraft:diamond_sword")
        server.command("item replace entity Alice weapon.mainhand with $taggedSword")
        server.awaitItem(player, "weapon.mainhand", "minecraft:diamond_sword")
        player.dropItem()
        server.waitTicks(2)
        server.awaitItem(player, "weapon.mainhand", "minecraft:diamond_sword")

        server.command("fill -5 63 -5 5 63 5 minecraft:stone")
        server.standAt(player, StandingSpot(0.5, 64.0, 0.5))
        server.command("item replace entity Alice weapon.mainhand with minecraft:stone")
        server.awaitItem(player, "weapon.mainhand", "minecraft:stone")
        player.useBlock(1, 63, 0, Direction.UP)
        server.waitTicks(2)
        server.awaitBlock(1, 64, 0, "minecraft:stone")

        val taggedStone = tagged("minecraft:stone")
        server.command("item replace entity Alice weapon.mainhand with $taggedStone")
        server.awaitItem(player, "weapon.mainhand", "minecraft:stone")
        player.useBlock(2, 63, 0, Direction.UP)
        server.waitTicks(2)
        server.awaitBlock(2, 64, 0, "minecraft:air")

        assertTaggedProjectilesCannotEscape(server, player)
    }

    private fun tagged(item: String): String = item + "[" +
        """minecraft:custom_data={PublicBukkitValues:{"ketto:kit_arena":"e2e"}}]"""

    private fun assertTaggedProjectilesCannotEscape(server: PaperServer, player: Bot) {
        player.look(0f, 55f)

        server.command("item replace entity Alice weapon.mainhand with minecraft:trident")
        server.awaitItem(player, "weapon.mainhand", "minecraft:trident")
        drawAndRelease(server, player)
        server.awaitEntity("minecraft:trident")
        server.command("kill @e[type=minecraft:trident]")
        server.awaitNoEntity("minecraft:trident")

        val taggedTrident = tagged("minecraft:trident")
        server.command("item replace entity Alice weapon.mainhand with $taggedTrident")
        server.awaitItem(player, "weapon.mainhand", "minecraft:trident")
        drawAndRelease(server, player)
        server.awaitNoEntity("minecraft:trident")

        server.command("item replace entity Alice weapon.mainhand with minecraft:bow")
        server.command("item replace entity Alice hotbar.1 with minecraft:arrow")
        server.awaitItem(player, "weapon.mainhand", "minecraft:bow")
        server.awaitItem(player, "hotbar.1", "minecraft:arrow")
        drawAndRelease(server, player)
        server.awaitEntity("minecraft:arrow")
        server.command("kill @e[type=minecraft:arrow]")
        server.awaitNoEntity("minecraft:arrow")

        val taggedBow = tagged("minecraft:bow")
        val taggedArrow = tagged("minecraft:arrow")
        server.command("item replace entity Alice weapon.mainhand with $taggedBow")
        server.command("item replace entity Alice hotbar.1 with $taggedArrow")
        server.awaitItem(player, "weapon.mainhand", "minecraft:bow")
        server.awaitItem(player, "hotbar.1", "minecraft:arrow")
        drawAndRelease(server, player)
        server.awaitNoEntity("minecraft:arrow")
    }

    private fun drawAndRelease(server: PaperServer, player: Bot) {
        player.useItem()
        server.waitTicks(12)
        player.releaseUseItem()
        server.waitTicks(2)
    }
}
