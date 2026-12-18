package io.github.peter5235252.manyfold.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LegacySanitizeTest {

    @Test
    fun `strips repeated null prefixes from legacy DeepSeek replies`() {
        val corrupted = "null".repeat(37) + "I'll test the connection."
        assertEquals("I'll test the connection.", sanitizeLegacyNullSpam(corrupted))
    }

    @Test
    fun `strips repeated null suffixes from legacy reasoning`() {
        val corrupted = "Checking the desktop." + "null".repeat(12)
        assertEquals("Checking the desktop.", sanitizeLegacyNullSpam(corrupted))
    }

    @Test
    fun `leaves ordinary uses of the word null untouched`() {
        assertEquals("A null pointer is null.", sanitizeLegacyNullSpam("A null pointer is null."))
        assertEquals("null", sanitizeLegacyNullSpam("null"))
        assertEquals("nullable", sanitizeLegacyNullSpam("nullable"))
    }
}
