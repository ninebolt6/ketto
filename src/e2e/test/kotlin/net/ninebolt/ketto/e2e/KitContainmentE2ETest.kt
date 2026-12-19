package net.ninebolt.ketto.e2e

import net.ninebolt.ketto.e2e.fixtures.PaperServer
import net.ninebolt.ketto.e2e.fixtures.PaperServerExtension
import net.ninebolt.ketto.e2e.fixtures.StandingSpot
import net.ninebolt.ketto.e2e.fixtures.awaitBlock
import net.ninebolt.ketto.e2e.fixtures.awaitItem
import net.ninebolt.ketto.e2e.fixtures.awaitNoItem
import net.ninebolt.ketto.e2e.fixtures.standAt
import net.ninebolt.ketto.e2e.fixtures.waitTicks
import org.geysermc.mcprotocollib.protocol.data.game.entity.`object`.Direction
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(PaperServerExtension::class)
class KitContainmentE2ETest {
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
    }

    private fun tagged(item: String): String = item + "[" +
        """minecraft:custom_data={PublicBukkitValues:{"ketto:kit_arena":"e2e"}}]"""
}
