package net.ninebolt.ketto.e2e

import net.ninebolt.ketto.e2e.fixtures.DuelScenario
import net.ninebolt.ketto.e2e.fixtures.PaperServer
import net.ninebolt.ketto.e2e.fixtures.PaperServerExtension
import net.ninebolt.ketto.e2e.fixtures.StandingSpot
import net.ninebolt.ketto.e2e.fixtures.awaitAbsorption
import net.ninebolt.ketto.e2e.fixtures.awaitFlight
import net.ninebolt.ketto.e2e.fixtures.awaitFoodState
import net.ninebolt.ketto.e2e.fixtures.awaitGameMode
import net.ninebolt.ketto.e2e.fixtures.awaitHealth
import net.ninebolt.ketto.e2e.fixtures.awaitHealthBelow
import net.ninebolt.ketto.e2e.fixtures.awaitNoPotionEffect
import net.ninebolt.ketto.e2e.fixtures.awaitPosition
import net.ninebolt.ketto.e2e.fixtures.awaitSign
import net.ninebolt.ketto.e2e.fixtures.awaitXpState
import net.ninebolt.ketto.e2e.fixtures.commandExpect
import net.ninebolt.ketto.e2e.fixtures.markArenaWorldMissing
import net.ninebolt.ketto.e2e.fixtures.playerExhaustion
import net.ninebolt.ketto.e2e.fixtures.playerFoodLevel
import net.ninebolt.ketto.e2e.fixtures.playerSaturation
import net.ninebolt.ketto.e2e.fixtures.playerTotalExperience
import net.ninebolt.ketto.e2e.fixtures.playerXpLevel
import net.ninebolt.ketto.e2e.fixtures.playerXpProgress
import net.ninebolt.ketto.e2e.fixtures.standAt
import net.ninebolt.ketto.e2e.fixtures.waitTicks
import org.geysermc.mcprotocollib.protocol.data.game.entity.`object`.Direction
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(PaperServerExtension::class)
class MatchE2ETest {
    @Test
    fun `sign joins do not start a match when the arena world is missing`(server: PaperServer) {
        val duel = DuelScenario(server)
        server.stop()
        server.markArenaWorldMissing("missing-world")
        server.start()
        duel.reconnectPlayers()
        server.standAt(duel.alice, duel.lobby, facing = duel.sign)
        server.standAt(duel.bob, duel.lobby, facing = duel.sign)

        val aliceJoined = duel.alice.markMessages()
        duel.alice.useBlock(duel.sign.x, duel.sign.y, duel.sign.z, Direction.SOUTH)
        duel.alice.awaitMessage(after = aliceJoined) { it.contains("Joined arena: e2e") }
        val bobJoined = duel.bob.markMessages()
        duel.bob.useBlock(duel.sign.x, duel.sign.y, duel.sign.z, Direction.SOUTH)
        duel.bob.awaitMessage(after = bobJoined) { it.contains("Joined arena: e2e") }

        server.waitTicks(130)

        server.awaitSign(duel.sign, "Join", "Waiting")
        server.awaitPosition(duel.alice, duel.lobby)
        server.awaitPosition(duel.bob, duel.lobby)
    }

    @Test
    fun `players complete a match and recover their pre-match state at the lobby`(server: PaperServer) {
        val duel = DuelScenario(server)
        duel.bob.commandExpect("ketto arena create e2e", "command.unknown.argument")
        server.command("gamemode creative Alice")
        server.awaitGameMode(duel.alice, "creative")
        server.awaitFlight(duel.alice, allowed = true)

        duel.joinAndStart()
        server.awaitGameMode(duel.alice, "survival")
        server.awaitFlight(duel.alice, allowed = false)
        duel.aliceDefeatsBob()
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        server.awaitGameMode(duel.alice, "creative")
        server.awaitFlight(duel.alice, allowed = true)
        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)
        duel.assertStats(duel.alice, wins = 1, losses = 0)
        duel.assertStats(duel.bob, wins = 0, losses = 1)
        val japaneseViewer = server.bot("Viewer", locale = "ja_jp")
        japaneseViewer.commandExpect("ketto stats Alice", "Win: 1")
        japaneseViewer.awaitMessage(description = "Japanese W/L ratio label") { it.contains("W/L(比率): 1.00") }
        duel.assertJoinableAgain()
    }

    @Test
    fun `hardcore final death restores the loser game mode after respawn`(server: PaperServer) {
        server.configureServer(mapOf("hardcore" to "true"))
        val duel = DuelScenario(server)
        duel.joinAndStart()
        server.command("tick rate 5")

        duel.aliceDefeatsBob(attackIntervalTicks = 10)

        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)
        server.awaitGameMode(duel.bob, "survival")
    }

    @Test
    fun `match start heals players and match end restores pre match vitals`(server: PaperServer) {
        val duel = DuelScenario(server)
        server.command("damage Alice 19 minecraft:generic")
        server.awaitHealthBelow(duel.alice, 20.0)

        duel.joinAndStart()
        server.awaitHealth(duel.alice, 20.0)

        duel.aliceDefeatsBob()
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)
        server.awaitHealthBelow(duel.alice, 20.0)
    }

    @Test
    fun `a low health winner survives the champion firework`(server: PaperServer) {
        val duel = DuelScenario(server)
        server.command("damage Alice 19 minecraft:generic")
        server.awaitHealth(duel.alice, 1.0)
        server.command("fill -2 66 1 3 66 5 minecraft:stone")

        duel.joinAndStart()
        duel.aliceDefeatsBob()

        server.waitTicks(40)
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
    }

    @Test
    fun `match end restores scalar player state and the pre match position`(server: PaperServer) {
        val duel = DuelScenario(server)
        server.standAt(duel.bob, StandingSpot(2.5, 64.0, 2.5), facing = duel.sign)
        server.command("effect give Bob minecraft:hunger 1 40")
        server.waitTicks(100)
        server.command("effect give Bob minecraft:absorption 300 1")
        server.command("damage Bob 2 minecraft:generic")
        server.awaitAbsorption(duel.bob, 6.0)
        server.command("experience add Bob 7 levels")
        server.command("experience add Bob 11 points")
        duel.joinAlice()
        server.waitTicks(2)
        val foodLevel = server.playerFoodLevel(duel.bob)
        val saturation = server.playerSaturation(duel.bob)
        val exhaustion = server.playerExhaustion(duel.bob)
        val xpLevel = server.playerXpLevel(duel.bob)
        val xpProgress = server.playerXpProgress(duel.bob)
        val totalExperience = server.playerTotalExperience(duel.bob)
        check(foodLevel < 20 || saturation < 5.0) {
            "hunger setup did not change Bob: food=$foodLevel saturation=$saturation"
        }
        check(xpLevel == 7 && xpProgress > 0.0) {
            "XP setup did not change Bob: level=$xpLevel progress=$xpProgress"
        }

        duel.startWithBob()
        server.command("experience set Bob 0 levels")
        server.awaitAbsorption(duel.bob, 0.0)
        server.command("effect give Bob minecraft:saturation 1 10")
        server.waitTicks(5)
        duel.aliceDefeatsBob()

        server.awaitXpState(duel.bob, xpLevel, xpProgress, totalExperience)
        server.awaitPosition(duel.bob, StandingSpot(2.5, 64.0, 2.5))
        server.awaitAbsorption(duel.bob, 6.0)
        server.awaitNoPotionEffect(duel.bob, "saturation")
        server.awaitFoodState(duel.bob, foodLevel, saturation, exhaustion)
    }

    @Test
    fun `disconnect forfeits the match and reconnect restores the loser`(server: PaperServer) {
        val duel = DuelScenario(server)
        duel.joinAndStart()

        val victory = duel.alice.markMessages()
        duel.bob.disconnect()
        duel.alice.awaitMessage(after = victory) { it.contains("Alice won the match") }
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        duel.assertStats(duel.alice, wins = 1, losses = 0)
        duel.reconnectBob()
        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)
        duel.assertStats(duel.bob, wins = 0, losses = 1)
        server.standAt(duel.bob, duel.lobby, facing = duel.sign)
        duel.assertJoinableAgain(duel.bob)
    }

    @Test
    fun `crashed matches recover inventories and allow a new match`(server: PaperServer) {
        val duel = DuelScenario(server)
        duel.joinAndStart()
        server.command("save-all flush")

        server.kill()
        server.start()
        duel.reconnectPlayers()
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)

        server.standAt(duel.alice, duel.lobby, facing = duel.sign)
        server.standAt(duel.bob, duel.lobby, facing = duel.sign)
        duel.joinAndStart()
    }

    @Test
    fun `graceful stop returns players to the lobby on reconnect`(server: PaperServer) {
        val duel = DuelScenario(server)
        duel.joinAndStart()

        server.stop()
        server.start()
        duel.reconnectPlayers()

        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)
    }
}
