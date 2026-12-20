package net.ninebolt.ketto.e2e

import net.ninebolt.ketto.e2e.fixtures.DuelScenario
import net.ninebolt.ketto.e2e.fixtures.PaperServer
import net.ninebolt.ketto.e2e.fixtures.PaperServerExtension
import net.ninebolt.ketto.e2e.fixtures.commandExpect
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import kotlin.test.assertTrue

@ExtendWith(PaperServerExtension::class)
class RecoveryE2ETest {
    @Test
    fun `recovery list reports pending backups to admins and console while gating non admins`(server: PaperServer) {
        val duel = DuelScenario(server)

        duel.admin.commandExpect("ketto recovery list", "No pending recoveries")
        assertTrue(server.command("ketto recovery list").contains("No pending recoveries"))

        val rejected = duel.alice.markMessages()
        duel.alice.command("ketto recovery list")
        duel.alice.awaitMessage(after = rejected) {
            it.contains("command.unknown.argument") || it.contains("Incorrect argument")
        }

        duel.joinAndStart()
        duel.admin.commandExpect("ketto recovery list", "No pending recoveries")
        server.command("save-all flush")

        server.kill()
        server.start()

        val consoleOutput = server.command("ketto recovery list").replace(Regex("§."), "")
        assertTrue(consoleOutput.contains("Pending recoveries (2):"), consoleOutput)
        assertTrue(consoleOutput.contains("Alice [offline]"), consoleOutput)
        assertTrue(consoleOutput.contains("Bob [offline]"), consoleOutput)

        val admin = server.bot("Admin")
        val pending = admin.markMessages()
        admin.command("ketto recovery list")
        admin.awaitMessage(after = pending) { it.contains("Pending recoveries (2):") }
        admin.awaitMessage { it.contains("Alice") && it.contains("[offline]") }
        admin.awaitMessage { it.contains("Bob") && it.contains("[offline]") }

        duel.reconnectPlayers()
        duel.awaitRestored(duel.alice, "minecraft:bread", count = 3)
        duel.awaitRestored(duel.bob, "minecraft:apple", count = 5)
        admin.commandExpect("ketto recovery list", "No pending recoveries")
    }
}
