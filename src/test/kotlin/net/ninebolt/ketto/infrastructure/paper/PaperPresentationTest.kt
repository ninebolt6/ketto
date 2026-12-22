package net.ninebolt.ketto.infrastructure.paper

import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import io.mockk.verify
import net.kyori.adventure.text.Component
import net.ninebolt.ketto.domain.ArenaState
import net.ninebolt.ketto.domain.BlockPosition
import net.ninebolt.ketto.domain.WorldPosition
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.drainMessages
import net.ninebolt.ketto.infrastructure.paper.fixtures.plainBlock
import net.ninebolt.ketto.infrastructure.paper.fixtures.signBlock
import net.ninebolt.ketto.infrastructure.paper.fixtures.twoPlayerIngame
import net.ninebolt.ketto.infrastructure.paper.fixtures.uuid
import org.bukkit.block.Sign
import org.bukkit.block.sign.Side
import org.bukkit.entity.Firework
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.mockbukkit.mockbukkit.entity.FireworkMock
import java.io.File
import java.util.logging.Handler
import java.util.logging.LogRecord
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PaperPresentationTest {

    @TempDir
    lateinit var folder: File

    private lateinit var env: TestEnv

    @BeforeEach
    fun setup() {
        env = TestEnv(folder)
    }

    @AfterEach
    fun tearDown() {
        env.close()
    }

    private fun captureLog(): MutableList<String> {
        val messages = mutableListOf<String>()
        env.logger.addHandler(
            object : Handler() {
                override fun publish(record: LogRecord) {
                    messages += record.message
                }

                override fun flush() = Unit

                override fun close() = Unit
            },
        )
        return messages
    }

    @Test
    fun `sign update for an unloaded world warns and leaves other worlds untouched`() {
        env.newArena()
        val arena = env.sessions.findArena("arena1")!!
        val sign = env.signBlock(1, 64, 1)
        val warnings = captureLog()

        env.display.updateSign(arena, BlockPosition.new("missing-world", 1, 64, 1), ArenaState.Kind.ONEMORE)

        assertTrue(warnings.any { "missing-world" in it })
        assertEquals(Component.empty(), (sign.state as Sign).getSide(Side.FRONT).line(0))
    }

    @Test
    fun `sign update on a non sign block is ignored`() {
        env.newArena()
        val arena = env.sessions.findArena("arena1")!!
        val block = env.plainBlock()
        val warnings = captureLog()

        env.display.updateSign(arena, BlockPosition.new("world", 9, 64, 9), ArenaState.Kind.ONEMORE)

        assertFalse(block.state is Sign)
        assertTrue(warnings.none { "not loaded" in it })
    }

    @Test
    fun `champion firework detonates above the winner`() {
        val (p1, _) = env.twoPlayerIngame()
        mockkConstructor(FireworkMock::class)
        every { anyConstructed<FireworkMock>().detonate() } just Runs
        try {
            env.presentation.championFirework(p1.uuid)
            verify { anyConstructed<FireworkMock>().detonate() }
        } finally {
            unmockkConstructor(FireworkMock::class)
        }

        val firework = env.world().entities.filterIsInstance<Firework>().single()
        assertEquals(p1.location.y + 8.0, firework.location.y, 0.001)
    }

    @Test
    fun `calls with unresolvable players or worlds are ignored`() {
        val (p1, p2) = env.twoPlayerIngame()
        p1.drainMessages()
        env.disconnectWithoutQuitHandler(p2)
        val ids = listOf(p1.uuid, p2.uuid)

        env.presentation.countdownTick(ids, 3)
        env.presentation.roundCountdownTick(ids, 3)
        env.presentation.matchStart(ids)
        env.presentation.roundStart(ids)
        env.presentation.roundWon(ids, 1, p1.name)
        env.presentation.championFirework(p2.uuid)
        env.display.clearScoreboard(p2.uuid)
        env.presentation.roundEndSound(WorldPosition.new("missing-world", 0.0, 64.0, 0.0))

        assertEquals(5, p1.drainMessages().size)
    }

    @Test
    fun `scoreboard update skips an offline participant and still updates the online one`() {
        val (p1, p2) = env.twoPlayerIngame()
        val match = env.participation.findMatchIn("arena1")!!
        env.disconnectWithoutQuitHandler(p2)

        env.display.updateScoreboard(match)

        assertSame(env.boards.last(), p1.scoreboard)
    }

    @Test
    fun `countdownCancelled notifies online opponent according to return state and ignores offline opponent`() {
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        p1.drainMessages()

        env.presentation.countdownCancelled(p1.uuid, p2.name, opponentReturnedToWaiting = true)
        assertTrue(
            p1.drainMessages().any {
                it.contains("Bob left during the countdown") && it.contains("Waiting for one more player")
            },
        )

        env.presentation.countdownCancelled(p1.uuid, p2.name, opponentReturnedToWaiting = false)
        assertTrue(
            p1.drainMessages().any {
                it.contains("Bob left during the countdown") && it.contains("The match was cancelled")
            },
        )

        env.disconnectWithoutQuitHandler(p2)
        env.presentation.countdownCancelled(p2.uuid, p1.name, opponentReturnedToWaiting = true)
    }

    @Test
    fun `countdownAborted notifies both online participants and ignores offline ones`() {
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        p1.drainMessages()
        p2.drainMessages()

        env.presentation.countdownAborted(listOf(p1.uuid, p2.uuid), p1.name)
        listOf(p1, p2).forEach { player ->
            assertTrue(
                player.drainMessages().any {
                    it.contains("Alice died during the countdown") && it.contains("The match was cancelled")
                },
                player.name,
            )
        }

        env.disconnectWithoutQuitHandler(p2)
        env.presentation.countdownAborted(listOf(p1.uuid, p2.uuid), p1.name)
    }
}
