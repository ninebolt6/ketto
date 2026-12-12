package net.ninebolt.ketto.e2e

import net.ninebolt.ketto.e2e.fixtures.DuelScenario
import net.ninebolt.ketto.e2e.fixtures.PaperServer
import net.ninebolt.ketto.e2e.fixtures.PaperServerExtension
import net.ninebolt.ketto.e2e.fixtures.awaitItem
import net.ninebolt.ketto.e2e.fixtures.awaitPosition
import net.ninebolt.ketto.e2e.fixtures.awaitSign
import net.ninebolt.ketto.e2e.fixtures.commandExpect
import net.ninebolt.ketto.e2e.fixtures.waitTicks
import org.geysermc.mcprotocollib.protocol.data.game.entity.`object`.Direction
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(PaperServerExtension::class)
class ChallengeE2ETest {
    @Test
    fun `challenge accept starts a match that completes with restoration`(server: PaperServer) {
        val duel = DuelScenario(server)

        duel.alice.commandExpect("ketto challenge Bob e2e", "Challenge sent to Bob in arena e2e")
        duel.bob.awaitMessage { it.contains("Alice has challenged you in arena e2e!") }
        duel.bob.commandExpect("ketto accept", "You accepted Alice's challenge!")
        duel.alice.awaitMessage { it.contains("Bob accepted your challenge!") }
        server.awaitSign(duel.sign, "Countdown", "Cannot join")
        duel.alice.awaitMessage { it.contains("Game start!") }
        duel.bob.awaitMessage { it.contains("Game start!") }
        server.awaitItem(duel.alice, "weapon.mainhand", "minecraft:diamond_sword")
        server.awaitPosition(duel.alice, duel.firstSpawn)
        server.awaitPosition(duel.bob, duel.secondSpawn)

        duel.aliceDefeatsBob()
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)
        duel.assertStats(duel.alice, wins = 1, losses = 0)
        duel.assertStats(duel.bob, wins = 0, losses = 1)
        duel.assertJoinableAgain()
    }

    @Test
    fun `challenge deny leaves the arena open for sign joins`(server: PaperServer) {
        val duel = DuelScenario(server)

        duel.alice.commandExpect("ketto challenge Bob e2e", "Challenge sent to Bob in arena e2e")
        duel.bob.commandExpect("ketto deny", "You denied Alice's challenge")
        duel.alice.awaitMessage { it.contains("Bob denied your challenge") }
        duel.bob.commandExpect("ketto accept", "You have no pending challenge")

        duel.joinAndStart()
        duel.aliceDefeatsBob()
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
    }

    @Test
    fun `a disconnect before a challenged match starts leaves the survivor free`(server: PaperServer) {
        val duel = DuelScenario(server)

        duel.alice.commandExpect("ketto challenge Bob e2e", "Challenge sent to Bob in arena e2e")
        duel.bob.commandExpect("ketto accept", "You accepted Alice's challenge!")
        server.awaitSign(duel.sign, "Countdown", "Cannot join")

        duel.bob.disconnect()

        server.awaitSign(duel.sign, "Join", "Waiting")
        val joined = duel.alice.markMessages()
        duel.alice.useBlock(duel.sign.x, duel.sign.y, duel.sign.z, Direction.SOUTH)
        duel.alice.awaitMessage(after = joined) { it.contains("Joined arena: e2e") }
        duel.alice.awaitMessage { it.contains("Waiting for one more player") }
        duel.alice.commandExpect("ketto leave", "You left the arena")
        server.awaitSign(duel.sign, "Join", "Waiting")
    }

    @Test
    fun `challenge expires and the arena stays joinable`(server: PaperServer) {
        val duel = DuelScenario(server, extraConfig = "challenge-timeout-seconds: 2\n")

        duel.alice.commandExpect("ketto challenge Bob e2e", "Challenge sent to Bob in arena e2e")
        duel.alice.awaitMessage { it.contains("Your challenge to Bob expired") }
        duel.bob.awaitMessage { it.contains("Alice's challenge to you expired") }
        duel.bob.commandExpect("ketto accept", "You have no pending challenge")
        server.awaitSign(duel.sign, "Join", "Waiting")

        server.waitTicks(20)
        duel.assertJoinableAgain()
    }
}
