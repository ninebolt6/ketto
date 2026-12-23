package net.ninebolt.ketto.e2e

import net.ninebolt.ketto.e2e.fixtures.Bot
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
    fun `challenge accept starts a match`(server: PaperServer) {
        val duel = DuelScenario(server)

        duel.alice.commandExpect("ketto challenge Bob e2e", "Challenge sent to Bob in arena e2e")
        duel.bob.awaitMessage { it.contains("Alice has challenged you in arena e2e (first to 1, kit included)!") }
        duel.bob.commandExpect("ketto accept", "You accepted Alice's challenge!")
        duel.alice.awaitMessage { it.contains("Bob accepted your challenge!") }
        server.awaitSign(duel.sign, "Countdown", "Cannot join")
        duel.alice.awaitMessage { it.contains("Game start!") }
        duel.bob.awaitMessage { it.contains("Game start!") }
        server.awaitItem(duel.alice, "weapon.mainhand", "minecraft:diamond_sword")
        server.awaitPosition(duel.alice, duel.firstSpawn)
        server.awaitPosition(duel.bob, duel.secondSpawn)
    }

    @Test
    fun `challenge first-to count continues the match until the second round`(server: PaperServer) {
        val duel = DuelScenario(server)

        duel.alice.commandExpect("ketto challenge Bob e2e 2", "Challenge sent to Bob in arena e2e")
        duel.bob.awaitMessage { it.contains("Alice has challenged you in arena e2e (first to 2, kit included)!") }
        duel.bob.commandExpect("ketto accept", "You accepted Alice's challenge!")
        duel.alice.awaitMessage { it.contains("Game start!") }
        duel.bob.awaitMessage { it.contains("Game start!") }

        attackUntil(server, duel.alice, duel.bob, "Round[1] winner: Alice")
        check(duel.alice.messages.none { it.contains("won the match") }) {
            "the match ended before Alice reached two wins: ${duel.alice.messages}"
        }

        attackUntil(server, duel.alice, duel.bob, "Alice won the match")
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)
        duel.assertStats(duel.alice, wins = 1, losses = 0)
    }

    @Test
    fun `accepting a challenge drops other challenges to the accepted players`(server: PaperServer) {
        val duel = DuelScenario(server)
        val carol = server.bot("Carol")

        carol.commandExpect("ketto challenge Alice e2e", "Challenge sent to Alice in arena e2e")
        duel.alice.commandExpect("ketto challenge Bob e2e", "Challenge sent to Bob in arena e2e")
        duel.bob.commandExpect("ketto accept", "You accepted Alice's challenge!")

        carol.commandExpect("ketto cancel", "You have no pending challenge")
    }

    @Test
    fun `challenge deny leaves the arena open for sign joins`(server: PaperServer) {
        val duel = DuelScenario(server)

        duel.alice.commandExpect("ketto challenge Bob e2e", "Challenge sent to Bob in arena e2e")
        duel.bob.commandExpect("ketto deny", "You denied Alice's challenge")
        duel.alice.awaitMessage { it.contains("Bob denied your challenge") }
        duel.bob.commandExpect("ketto accept", "You have no pending challenge")

        duel.assertJoinableAgain()
    }

    @Test
    fun `challenge cancel notifies both players and leaves the arena open`(server: PaperServer) {
        val duel = DuelScenario(server)

        duel.alice.commandExpect("ketto challenge Bob e2e", "Challenge sent to Bob in arena e2e")
        duel.bob.awaitMessage { it.contains("Alice has challenged you in arena e2e") }
        duel.alice.commandExpect("ketto cancel", "You cancelled your challenge to Bob")
        duel.bob.awaitMessage { it.contains("Alice cancelled their challenge") }
        duel.bob.commandExpect("ketto accept", "You have no pending challenge")

        duel.assertJoinableAgain()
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
        duel.assertJoinableAgain()
    }

    private fun attackUntil(server: PaperServer, attacker: Bot, target: Bot, expected: String) {
        val marker = attacker.markMessages()
        repeat(30) {
            attacker.attack(target)
            server.waitTicks(20)
            if (attacker.messagesSince(marker).any { message -> message.contains(expected) }) {
                attacker.awaitMessage(after = marker) { message -> message.contains(expected) }
                return
            }
        }
        error("${attacker.name} did not see '$expected': ${attacker.messages}\n${server.logTail()}")
    }
}
