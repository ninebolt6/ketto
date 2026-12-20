package net.ninebolt.ketto.infrastructure.paper.command

import net.ninebolt.ketto.domain.BlockPosition
import net.ninebolt.ketto.infrastructure.paper.fixtures.TestEnv
import net.ninebolt.ketto.infrastructure.paper.fixtures.drainMessages
import net.ninebolt.ketto.infrastructure.paper.fixtures.fallIntoVoid
import net.ninebolt.ketto.infrastructure.paper.fixtures.opPlayer
import net.ninebolt.ketto.infrastructure.paper.fixtures.runCommand
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArenaInfoCommandTest {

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

    @Test
    fun `arena info shows state and players during match`() {
        val viewer = env.player("Viewer")
        env.runCommand(viewer, "arena", "missing")
        assertTrue(viewer.drainMessages().any { it.contains("That arena does not exist") })

        val arena = env.newArena()
        val p1 = env.player("Alice")
        val p2 = env.player("Bob")
        env.join(p1, arena)
        env.join(p2, arena)
        env.tick(6)
        fallIntoVoid(p2)

        env.runCommand(viewer, "arena", "arena1")
        val msgs = viewer.drainMessages()
        assertTrue(msgs.any { it.contains("=== Arena[arena1] ===") })
        assertTrue(msgs.any { it.contains("State: Ingame") })
        assertTrue(msgs.any { it.contains("[Alice] vs [Bob]") })
        assertTrue(msgs.any { it.contains("Wins: 1-0") })
        assertFalse(msgs.any { it.contains("No kit is set") })
        assertFalse(msgs.any { it.contains("Lobby is not set") })
    }

    @Test
    fun `arena name alone defaults to info`() {
        val viewer = env.player("Viewer")
        env.newArena()
        env.runCommand(viewer, "arena", "arena1")
        assertTrue(viewer.drainMessages().any { it.contains("Arena[arena1]") })
    }

    @Test
    fun `arena info shows disabled state and unset items to admins`() {
        val op = env.opPlayer("Op")
        val viewer = env.player("Viewer")
        env.runCommand(op, "arena", "create", "fresh")
        op.drainMessages()

        env.runCommand(viewer, "arena", "fresh")
        val viewerMsgs = viewer.drainMessages()
        assertTrue(viewerMsgs.any { it.contains("State: Disabled") })
        assertFalse(viewerMsgs.any { it.contains("Spawn 1, 2 is not set") })
        assertFalse(viewerMsgs.any { it.contains("No kit is set") })

        env.runCommand(op, "arena", "fresh")
        val opMsgs = op.drainMessages()
        assertTrue(opMsgs.any { it.contains("State: Disabled") })
        assertTrue(opMsgs.any { it.contains("Spawn 1, 2 is not set for arena fresh") })
        assertTrue(opMsgs.any { it.contains("No kit is set for arena fresh") })
        assertTrue(opMsgs.any { it.contains("Lobby is not set") })
        assertTrue(opMsgs.any { it.contains("No join sign is set for arena fresh") })
    }

    @Test
    fun `arena info omits warnings for configured items`() {
        val op = env.opPlayer("Op")
        val arena = env.newArena("ready")
        env.runCommand(op, "arena", "ready", "kit", "set")
        env.runCommand(op, "lobby", "set")
        env.signService.setSign(arena, BlockPosition.new(env.world().name, 3, 65, 3))
        op.drainMessages()

        env.runCommand(op, "arena", "ready")
        val msgs = op.drainMessages()
        assertTrue(msgs.any { it.contains("State: Waiting") })
        assertFalse(msgs.any { it.contains("Spawn") })
        assertFalse(msgs.any { it.contains("No kit is set") })
        assertFalse(msgs.any { it.contains("Lobby is not set") })
        assertFalse(msgs.any { it.contains("No join sign is set") })
    }

    @Test
    fun `setup warnings quote arena names with spaces in suggested commands`() {
        val op = env.opPlayer("Op")
        env.runCommand(op, "arena", "create", "\"my arena\"")
        op.drainMessages()

        env.runCommand(op, "arena", "\"my arena\"")
        val msgs = op.drainMessages()
        assertTrue(msgs.any { it.contains("/ketto arena \"my arena\" spawn set <1|2>") })
        assertTrue(msgs.any { it.contains("/ketto arena \"my arena\" kit set") })
        assertTrue(msgs.any { it.contains("/ketto arena \"my arena\" sign set") })
    }
}
