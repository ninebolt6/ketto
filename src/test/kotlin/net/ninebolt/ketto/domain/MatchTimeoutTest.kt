package net.ninebolt.ketto.domain

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MatchTimeoutTest {

    @Test
    fun `enabled timeout requires positive seconds`() {
        val enabled = MatchTimeout.Enabled.of(1, MatchTimeoutRule.DRAW)
        assertEquals(1L, enabled.seconds)
        assertEquals(MatchTimeoutRule.DRAW, enabled.rule)

        assertFailsWith<IllegalArgumentException> {
            MatchTimeout.Enabled.of(0, MatchTimeoutRule.MOST_WINS)
        }
        assertFailsWith<IllegalArgumentException> {
            MatchTimeout.Enabled.of(-5, MatchTimeoutRule.DRAW)
        }
    }
}
