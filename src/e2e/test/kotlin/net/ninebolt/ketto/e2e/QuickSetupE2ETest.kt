package net.ninebolt.ketto.e2e

import net.ninebolt.ketto.e2e.fixtures.Bot
import net.ninebolt.ketto.e2e.fixtures.PaperServer
import net.ninebolt.ketto.e2e.fixtures.PaperServerExtension
import net.ninebolt.ketto.e2e.fixtures.StandingSpot
import net.ninebolt.ketto.e2e.fixtures.awaitItem
import net.ninebolt.ketto.e2e.fixtures.awaitNoItem
import net.ninebolt.ketto.e2e.fixtures.awaitPosition
import net.ninebolt.ketto.e2e.fixtures.commandExpect
import net.ninebolt.ketto.e2e.fixtures.give
import net.ninebolt.ketto.e2e.fixtures.standAt
import net.ninebolt.ketto.e2e.fixtures.waitTicks
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(PaperServerExtension::class)
class QuickSetupE2ETest {

    @Test
    fun `minimal setup runs a full match without kit sign or lobby`(server: PaperServer) {
        server.configurePlugin(
            """
            player-language: auto
            server-language: en
            required-wins: 1
            """.trimIndent() + "\n",
        )
        server.start()

        val admin = server.bot("Admin")
        server.command("op Admin")
        server.command("fill -5 63 -5 16 63 8 minecraft:stone")

        val firstSpawn = StandingSpot(10.5, 64.0, 0.5)
        val secondSpawn = StandingSpot(12.0, 64.0, 0.5)
        val aliceStart = StandingSpot(0.5, 64.0, 3.5)
        val bobStart = StandingSpot(2.5, 64.0, 3.5)

        admin.commandExpect("ketto arena create quick", "Created arena: quick")
        val disabledInfo = admin.markMessages()
        admin.command("ketto arena quick")
        admin.awaitMessage(after = disabledInfo) { it.contains("State: Disabled") }
        admin.awaitMessage { it.contains("Spawn 1, 2 is not set for arena quick") }
        admin.awaitMessage { it.contains("No kit is set for arena quick") }
        admin.awaitMessage { it.contains("Lobby is not set") }
        admin.awaitMessage { it.contains("No join sign is set for arena quick") }

        server.standAt(admin, firstSpawn)
        admin.commandExpect("ketto arena quick spawn set 1", "Set spawn 1 for arena: quick")
        server.standAt(admin, secondSpawn)
        admin.commandExpect("ketto arena quick spawn set 2", "Set spawn 2 for arena: quick")

        val enableReply = admin.markMessages()
        admin.command("ketto arena quick enable")
        admin.awaitMessage(after = enableReply) { it.contains("Enabled arena: quick") }
        admin.awaitMessage { it.contains("No kit is set for arena quick") }
        admin.awaitMessage { it.contains("Lobby is not set") }
        admin.awaitMessage { it.contains("No join sign is set for arena quick") }

        val alice = server.bot("Alice")
        val bob = server.bot("Bob")
        server.standAt(alice, aliceStart)
        server.standAt(bob, bobStart)
        server.give(alice, "minecraft:bread", 3)
        server.give(bob, "minecraft:apple", 5)

        alice.commandExpect("ketto challenge Bob", "Challenge sent to Bob in arena quick")
        bob.awaitMessage { it.contains("Alice has challenged you in arena quick (first to 1, no kit)!") }
        bob.commandExpect("ketto accept", "You accepted Alice's challenge!")
        alice.awaitMessage { it.contains("Game start!") }
        bob.awaitMessage { it.contains("Game start!") }
        server.awaitPosition(alice, firstSpawn)
        server.awaitPosition(bob, secondSpawn)
        server.awaitNoItem(alice, "minecraft:bread")
        server.awaitNoItem(bob, "minecraft:apple")

        defeatBareHanded(server, alice, bob, "quick")

        server.awaitItem(alice, "hotbar.0", "minecraft:bread[count=3]")
        server.awaitItem(bob, "hotbar.0", "minecraft:apple[count=5]")
        server.awaitPosition(alice, aliceStart)
        server.awaitPosition(bob, bobStart)
    }

    private fun defeatBareHanded(server: PaperServer, attacker: Bot, target: Bot, arenaName: String) {
        val expected = "${attacker.name} won the match in arena $arenaName!"
        val victory = attacker.markMessages()
        repeat(30) { _ ->
            attacker.attack(target)
            server.waitTicks(12)
            if (attacker.messagesSince(victory).any { message -> message.contains(expected) }) {
                attacker.awaitMessage(after = victory) { message -> message.contains(expected) }
                return
            }
        }
        error("${attacker.name} did not defeat ${target.name} bare-handed: ${attacker.messages}\n${server.logTail()}")
    }
}
