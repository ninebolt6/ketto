package net.ninebolt.ketto.domain

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RequiredWinsTest {
    @Test
    fun `required wins must be positive`() {
        assertEquals(1, RequiredWins.of(1).count)
        assertFailsWith<IllegalArgumentException> {
            RequiredWins.of(0)
        }
    }
}
