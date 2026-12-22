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
import net.ninebolt.ketto.e2e.fixtures.awaitHealthAbove
import net.ninebolt.ketto.e2e.fixtures.awaitItem
import net.ninebolt.ketto.e2e.fixtures.awaitMaxHealth
import net.ninebolt.ketto.e2e.fixtures.awaitNoPotionEffect
import net.ninebolt.ketto.e2e.fixtures.awaitPosition
import net.ninebolt.ketto.e2e.fixtures.awaitSelectedSlot
import net.ninebolt.ketto.e2e.fixtures.awaitSign
import net.ninebolt.ketto.e2e.fixtures.awaitXpState
import net.ninebolt.ketto.e2e.fixtures.commandExpect
import net.ninebolt.ketto.e2e.fixtures.equipMaxHealthChestplate
import net.ninebolt.ketto.e2e.fixtures.firstPotionDuration
import net.ninebolt.ketto.e2e.fixtures.gameTime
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
import kotlin.math.abs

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
        server.equipMaxHealthChestplate(duel.alice)
        server.awaitMaxHealth(duel.alice, 30.0)
        server.command("effect give Alice minecraft:instant_health 1 1")
        server.awaitHealthAbove(duel.alice, 20.0)

        duel.joinAndStart()
        server.awaitHealth(duel.alice, 20.0)

        duel.aliceDefeatsBob()
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)
        server.awaitMaxHealth(duel.alice, 30.0)
        server.awaitHealthAbove(duel.alice, 20.0)
    }

    @Test
    fun `vitals clamped by unsettled gear at a disconnect restore complete after reconnect`(server: PaperServer) {
        val duel = DuelScenario(server)
        server.equipMaxHealthChestplate(duel.alice)
        server.awaitMaxHealth(duel.alice, 30.0)
        server.command("effect give Alice minecraft:instant_health 1 1")
        server.awaitHealthAbove(duel.alice, 20.0)

        duel.joinAndStart()
        server.awaitHealth(duel.alice, 20.0)

        duel.alice.disconnect()
        duel.reconnectAlice()

        server.awaitMaxHealth(duel.alice, 30.0)
        server.awaitHealthAbove(duel.alice, 20.0)
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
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
    fun `match end restores the exact pre match player state`(server: PaperServer) {
        val duel = DuelScenario(server)
        server.standAt(duel.bob, StandingSpot(2.5, 64.0, 2.5), facing = duel.sign)
        server.command("effect give Alice minecraft:hunger 1 40")
        server.waitTicks(100)
        server.command("effect give Alice minecraft:absorption 300 1")
        server.command("damage Alice 2 minecraft:generic")
        server.awaitAbsorption(duel.alice, 6.0)
        server.command("experience add Alice 7 levels")
        server.command("experience add Alice 11 points")
        duel.joinAlice()
        server.waitTicks(2)
        val foodLevel = server.playerFoodLevel(duel.alice)
        val saturation = server.playerSaturation(duel.alice)
        val exhaustion = server.playerExhaustion(duel.alice)
        val xpLevel = server.playerXpLevel(duel.alice)
        val xpProgress = server.playerXpProgress(duel.alice)
        val totalExperience = server.playerTotalExperience(duel.alice)
        check(foodLevel < 20 || saturation < 5.0) {
            "hunger setup did not change Alice: food=$foodLevel saturation=$saturation"
        }
        check(xpLevel == 7 && xpProgress > 0.0) {
            "XP setup did not change Alice: level=$xpLevel progress=$xpProgress"
        }

        duel.startWithBob()
        server.command("experience set Alice 0 levels")
        server.awaitAbsorption(duel.alice, 0.0)
        server.command("effect give Alice minecraft:saturation 1 10")
        server.waitTicks(5)
        duel.aliceDefeatsBob()

        server.awaitXpState(duel.alice, xpLevel, xpProgress, totalExperience)
        server.awaitPosition(duel.bob, StandingSpot(2.5, 64.0, 2.5))
        server.awaitAbsorption(duel.alice, 6.0)
        server.awaitNoPotionEffect(duel.alice, "saturation")
        server.awaitFoodState(duel.alice, foodLevel, saturation, exhaustion)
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
        server.command("effect give Alice minecraft:speed 30 0")
        val effectStartedAt = server.gameTime()
        duel.joinAndStart()
        duel.bob.selectHotbar(4)
        server.awaitSelectedSlot(duel.bob, 4)
        server.command("save-all flush")

        server.kill()
        Thread.sleep(5000)
        server.start()
        duel.reconnectPlayers()
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)
        server.awaitSelectedSlot(duel.bob, 0)
        val expectedDuration = 600 - (server.gameTime() - effectStartedAt).toInt()
        val actualDuration = server.firstPotionDuration(duel.alice)
        check(abs(actualDuration - expectedDuration) < 25) {
            "speed duration was $actualDuration; expected about $expectedDuration after game-time elapsed restore"
        }

        server.standAt(duel.alice, duel.lobby, facing = duel.sign)
        server.standAt(duel.bob, duel.lobby, facing = duel.sign)
        duel.joinAndStart()
    }

    @Test
    fun `crash rollback does not revive expired potion effects`(server: PaperServer) {
        val duel = DuelScenario(server)
        server.command("effect give Alice minecraft:speed 8 0")
        duel.joinAndStart()
        server.waitTicks(140)
        val crashedAt = server.gameTime()

        server.kill()
        Thread.sleep(5000)
        server.start()
        val worldTimeAfterRestart = server.gameTime()
        check(worldTimeAfterRestart < crashedAt) {
            "world time did not roll back across the crash: before=$crashedAt after=$worldTimeAfterRestart"
        }
        duel.reconnectPlayers()

        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        server.awaitNoPotionEffect(duel.alice, "speed")
    }

    @Test
    fun `graceful stop returns players to the lobby on reconnect`(server: PaperServer) {
        val duel = DuelScenario(server)
        server.equipMaxHealthChestplate(duel.alice)
        server.awaitMaxHealth(duel.alice, 30.0)
        server.command("effect give Alice minecraft:instant_health 1 1")
        server.awaitHealthAbove(duel.alice, 20.0)
        duel.joinAndStart()

        server.stop()
        server.start()
        duel.reconnectPlayers()

        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)
        server.awaitMaxHealth(duel.alice, 30.0)
        server.awaitHealthAbove(duel.alice, 20.0)
    }

    @Test
    fun `death during the countdown aborts the match and lifts restrictions`(server: PaperServer) {
        val duel = DuelScenario(server)
        server.command("give Alice minecraft:diamond_sword")
        server.awaitItem(duel.alice, "hotbar.1", "minecraft:diamond_sword")
        duel.alice.selectHotbar(1)
        server.awaitSelectedSlot(duel.alice, 1)

        duel.joinAlice()
        val bobJoined = duel.bob.markMessages()
        duel.bob.useBlock(duel.sign.x, duel.sign.y, duel.sign.z, Direction.SOUTH)
        duel.bob.awaitMessage(after = bobJoined) { it.contains("Joined arena: e2e") }
        server.awaitSign(duel.sign, "Countdown", "Cannot join")

        val aliceNotice = duel.alice.markMessages()
        val bobNotice = duel.bob.markMessages()
        var noticed = false
        repeat(8) {
            if (!noticed) {
                duel.alice.attack(duel.bob)
                server.waitTicks(12)
                noticed = duel.alice.messagesSince(aliceNotice).any { message ->
                    message.contains("died during the countdown")
                }
            }
        }
        check(noticed) { "Bob did not die during the countdown: ${duel.alice.messages}\n${server.logTail()}" }

        duel.alice.awaitMessage(after = aliceNotice) {
            it.contains("Bob died during the countdown") && it.contains("The match was cancelled")
        }
        duel.bob.awaitMessage(after = bobNotice) {
            it.contains("Bob died during the countdown") && it.contains("The match was cancelled")
        }
        server.awaitSign(duel.sign, "Join", "Waiting")
        server.awaitPosition(duel.alice, duel.lobby)
        server.awaitItem(duel.alice, "hotbar.0", "minecraft:bread[count=3]")
        server.awaitItem(duel.alice, "hotbar.1", "minecraft:diamond_sword")
        duel.alice.commandExpect("ketto stats", "No stats found")
        duel.bob.commandExpect("ketto stats", "No stats found")
        duel.assertJoinableAgain()
    }

    @Test
    fun `players can leave during countdown and mid-match`(server: PaperServer) {
        val duel = DuelScenario(server)
        duel.joinAlice()
        val bobJoined = duel.bob.markMessages()
        duel.bob.useBlock(duel.sign.x, duel.sign.y, duel.sign.z, Direction.SOUTH)
        duel.bob.awaitMessage(after = bobJoined) { it.contains("Joined arena: e2e") }

        duel.alice.commandExpect("ketto stats", "You cannot use commands")
        val bobNotice = duel.bob.markMessages()
        duel.alice.commandExpect("ketto leave", "You left the arena")
        duel.bob.awaitMessage(after = bobNotice) {
            it.contains("Alice left during the countdown") && it.contains("Waiting for one more player")
        }
        server.waitTicks(120)
        server.awaitSign(duel.sign, "Join", "1 More")
        duel.alice.commandExpect("ketto stats", "No stats found")
        duel.bob.commandExpect("ketto stats", "No stats found")

        val aliceRejoined = duel.alice.markMessages()
        val bobStart = duel.bob.markMessages()
        duel.alice.useBlock(duel.sign.x, duel.sign.y, duel.sign.z, Direction.SOUTH)
        duel.alice.awaitMessage(after = aliceRejoined) { it.contains("Joined arena: e2e") }
        duel.alice.awaitMessage { it.contains("Game start!") }
        duel.bob.awaitMessage(after = bobStart) { it.contains("Game start!") }

        duel.bob.commandExpect("ketto stats", "You cannot use commands")
        val aliceWin = duel.alice.markMessages()
        duel.bob.commandExpect("ketto leave", "You left the match (counted as a loss)")
        duel.alice.awaitMessage(after = aliceWin) { it.contains("Alice won the match") }
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)
        duel.assertStats(duel.alice, wins = 1, losses = 0)
        duel.assertStats(duel.bob, wins = 0, losses = 1)
        duel.assertJoinableAgain()
    }
}
