package net.ninebolt.ketto.e2e.fixtures

import java.sql.DriverManager
import java.time.Duration
import kotlin.math.abs

data class StandingSpot(val x: Double, val y: Double, val z: Double)

data class SignBlock(val x: Int, val y: Int, val z: Int)

fun PaperServer.gameTime(): Long {
    val response = command("time query gametime")
    return checkNotNull(Regex("\\d+").find(response)) { response }.value.toLong()
}

fun PaperServer.waitTicks(ticks: Int) {
    require(ticks >= 0)
    val start = gameTime()
    await("$ticks game ticks", Duration.ofSeconds(20 + ticks / 10L)) { gameTime() - start >= ticks }
}

fun PaperServer.playerPosition(bot: Bot): StandingSpot = parsePosition(command("data get entity ${bot.name} Pos"))

fun PaperServer.entityPosition(entityType: String): StandingSpot {
    val response = command("data get entity @e[type=$entityType,limit=1] Pos")
    return parsePosition(response)
}

private fun parsePosition(response: String): StandingSpot {
    val coordinates = response.substringAfter('[')
        .substringBefore(']')
        .split(',')
        .map { it.trim().removeSuffix("d").toDouble() }
    check(coordinates.size == 3) { response }
    return StandingSpot(coordinates[0], coordinates[1], coordinates[2])
}

fun PaperServer.awaitPosition(bot: Bot, expected: StandingSpot) {
    await("${bot.name} at $expected") {
        val actual = playerPosition(bot)
        abs(actual.x - expected.x) < 0.1 && abs(actual.y - expected.y) < 0.1 && abs(actual.z - expected.z) < 0.1
    }
}

fun PaperServer.standAt(bot: Bot, spot: StandingSpot, facing: SignBlock? = null) {
    val direction = facing?.let { " facing ${it.x + 0.5} ${it.y + 0.5} ${it.z + 0.5}" }.orEmpty()
    command("execute anchored eyes run tp ${bot.name} ${spot.x} ${spot.y} ${spot.z}$direction")
    awaitPosition(bot, spot)
    bot.await("teleport to $spot") {
        bot.position?.let { abs(it.x - spot.x) < 0.1 && abs(it.y - spot.y) < 0.1 && abs(it.z - spot.z) < 0.1 } == true
    }
    waitTicks(2)
}

fun PaperServer.give(bot: Bot, item: String, count: Int = 1) {
    command("give ${bot.name} $item $count")
    awaitItem(bot, "hotbar.0", item)
}

fun PaperServer.awaitItem(bot: Bot, slot: String, item: String) {
    await("${bot.name} has $item in $slot") {
        command("execute if items entity ${bot.name} $slot $item").contains("Test passed")
    }
}

fun PaperServer.awaitNoItem(bot: Bot, item: String) {
    await("${bot.name} has no $item") {
        command("execute unless items entity ${bot.name} inventory.* $item").contains("Test passed") &&
            command("execute unless items entity ${bot.name} hotbar.* $item").contains("Test passed")
    }
}

fun PaperServer.awaitEntity(entityType: String) {
    await("$entityType exists") {
        command("execute if entity @e[type=$entityType]").contains("Test passed")
    }
}

fun PaperServer.awaitNoEntity(entityType: String) {
    await("no $entityType exists") {
        command("execute unless entity @e[type=$entityType]").contains("Test passed")
    }
}

fun PaperServer.awaitEntityData(entityType: String, path: String, expected: String) {
    await("$entityType $path contains $expected") {
        command("data get entity @e[type=$entityType,limit=1] $path").contains(expected)
    }
}

fun PaperServer.playerHealth(bot: Bot): Double {
    val response = command("data get entity ${bot.name} Health")
    return checkNotNull(Regex("(-?[\\d.]+)f").find(response)) { response }.value.toDouble()
}

fun PaperServer.awaitHealth(bot: Bot, expected: Double) {
    await("${bot.name} health is $expected") {
        abs(playerHealth(bot) - expected) < 0.05
    }
}

fun PaperServer.equipMaxHealthChestplate(bot: Bot) {
    command(
        """item replace entity ${bot.name} armor.chest with minecraft:leather_chestplate""" +
            """[minecraft:attribute_modifiers=[{type:"minecraft:max_health",""" +
            """amount:10.0,operation:"add_value",slot:"chest",""" +
            """id:"probe:max_health"}]]""",
    )
}

fun PaperServer.awaitMaxHealth(bot: Bot, expected: Double) {
    await("${bot.name} max health is $expected") {
        val response = command("attribute ${bot.name} minecraft:max_health get")
        val value = checkNotNull(Regex("(-?[\\d.]+)").findAll(response).lastOrNull()) { response }.value.toDouble()
        abs(value - expected) < 0.05
    }
}

fun PaperServer.awaitHealthAbove(bot: Bot, bound: Double) {
    await("${bot.name} health above $bound") {
        playerHealth(bot) > bound
    }
}

fun PaperServer.awaitHealthBelow(bot: Bot, bound: Double) {
    await("${bot.name} health below $bound") {
        playerHealth(bot) < bound
    }
}

fun PaperServer.entityDataDouble(bot: Bot, path: String): Double {
    val response = command("data get entity ${bot.name} $path")
    val serialized = response.substringAfterLast(':').trim()
    val numeric = serialized.dropLastWhile { it in "bBsSlLfFdD" }
    return checkNotNull(numeric.toDoubleOrNull()) { response }
}

fun PaperServer.entityDataInt(bot: Bot, path: String): Int = entityDataDouble(bot, path).toInt()

fun PaperServer.playerFoodLevel(bot: Bot): Int = entityDataInt(bot, "foodLevel")

fun PaperServer.playerSaturation(bot: Bot): Double = entityDataDouble(bot, "foodSaturationLevel")

fun PaperServer.playerExhaustion(bot: Bot): Double = entityDataDouble(bot, "foodExhaustionLevel")

fun PaperServer.playerSelectedSlot(bot: Bot): Int = entityDataInt(bot, "SelectedItemSlot")

fun PaperServer.playerXpLevel(bot: Bot): Int = entityDataInt(bot, "XpLevel")

fun PaperServer.playerXpProgress(bot: Bot): Double = entityDataDouble(bot, "XpP")

fun PaperServer.playerTotalExperience(bot: Bot): Int = entityDataInt(bot, "XpTotal")

fun PaperServer.firstPotionDuration(bot: Bot): Int = entityDataInt(bot, "active_effects[0].duration")

fun PaperServer.awaitSelectedSlot(bot: Bot, expected: Int) {
    await("${bot.name} selected hotbar slot is $expected") {
        playerSelectedSlot(bot) == expected
    }
}

fun PaperServer.awaitFoodState(bot: Bot, foodLevel: Int, saturation: Double, exhaustion: Double) {
    await("${bot.name} food state is $foodLevel/$saturation/$exhaustion") {
        playerFoodLevel(bot) == foodLevel &&
            abs(playerSaturation(bot) - saturation) < 0.05 &&
            abs(playerExhaustion(bot) - exhaustion) < 0.05
    }
}

fun PaperServer.awaitXpState(bot: Bot, level: Int, progress: Double, total: Int) {
    await("${bot.name} XP state is $level/$progress/$total") {
        playerXpLevel(bot) == level &&
            abs(playerXpProgress(bot) - progress) < 0.01 &&
            playerTotalExperience(bot) == total
    }
}

fun PaperServer.awaitNoPotionEffect(bot: Bot, effect: String) {
    await("${bot.name} has no $effect effect") {
        !command("data get entity ${bot.name} active_effects").contains("minecraft:$effect")
    }
}

fun PaperServer.awaitAbsorption(bot: Bot, expected: Double) {
    await("${bot.name} absorption is $expected") {
        val response = command("data get entity ${bot.name} AbsorptionAmount")
        val value = Regex("(-?[\\d.]+)f").find(response)?.value?.toDouble() ?: 0.0
        abs(value - expected) < 0.05
    }
}

fun PaperServer.awaitXpLevel(bot: Bot, expected: Int) {
    await("${bot.name} xp level is $expected") {
        playerXpLevel(bot) == expected
    }
}

fun PaperServer.awaitGameMode(bot: Bot, gameMode: String) {
    await("${bot.name} is $gameMode") {
        command("execute if entity @a[name=${bot.name},gamemode=$gameMode]").contains("Test passed")
    }
}

fun PaperServer.awaitFlight(bot: Bot, allowed: Boolean) {
    val serialized = if (allowed) "1b" else "0b"
    await("${bot.name} flight allowed is $allowed") {
        command("data get entity ${bot.name} abilities.mayfly").contains(serialized)
    }
}

fun PaperServer.placeSign(sign: SignBlock) {
    command("setblock ${sign.x} ${sign.y} ${sign.z - 1} minecraft:stone")
    command("setblock ${sign.x} ${sign.y} ${sign.z} minecraft:oak_wall_sign[facing=south]")
}

fun PaperServer.awaitBlock(x: Int, y: Int, z: Int, block: String) {
    await("block $x $y $z is $block") {
        command("execute if block $x $y $z $block").contains("Test passed")
    }
}

fun PaperServer.awaitSign(sign: SignBlock, vararg text: String) {
    await("sign contains ${text.toList()}") {
        val response = (1..3).joinToString("\n") { line ->
            command("data get block ${sign.x} ${sign.y} ${sign.z} front_text.messages[$line]")
        }
        text.all(response::contains)
    }
}

fun PaperServer.markArenaWorldMissing(world: String) {
    DriverManager.getConnection("jdbc:sqlite:${pluginDirectory.resolve("data.db")}").use { connection ->
        connection.prepareStatement(
            "UPDATE arenas SET spawn1_world = ?, spawn2_world = ? WHERE name = 'e2e'",
        ).use { statement ->
            statement.setString(1, world)
            statement.setString(2, world)
            check(statement.executeUpdate() == 1)
        }
    }
}

fun Bot.commandExpect(command: String, message: String) {
    val reply = markMessages()
    command(command)
    awaitMessage(after = reply, description = "reply containing '$message'") { it.contains(message) }
}
