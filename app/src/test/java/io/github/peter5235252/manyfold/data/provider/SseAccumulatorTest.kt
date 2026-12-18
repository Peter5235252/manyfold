package io.github.peter5235252.manyfold.data.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SseAccumulatorTest {

    @Test
    fun `dispatches multi-line data on blank line`() {
        val accumulator = SseAccumulator()
        assertNull(accumulator.line("event: message"))
        assertNull(accumulator.line("data: hello"))
        assertNull(accumulator.line("data: world"))
        val frame = accumulator.line("")
        assertEquals("message", frame?.event)
        assertEquals("hello\nworld", frame?.data)
    }

    @Test
    fun `ignores comments and handles CRLF endings`() {
        val accumulator = SseAccumulator()
        assertNull(accumulator.line(": keep-alive\r"))
        assertNull(accumulator.line("data: ok\r"))
        assertEquals("ok", accumulator.line("\r")?.data)
    }

    @Test
    fun `does not dispatch when an event has no data`() {
        val accumulator = SseAccumulator()
        assertNull(accumulator.line("event: ping"))
        assertNull(accumulator.line(""))
        assertNull(accumulator.dispatch())
    }

    @Test
    fun `removes at most one leading space from data`() {
        val accumulator = SseAccumulator()
        assertNull(accumulator.line("data:  two spaces"))
        assertEquals(" two spaces", accumulator.line("")?.data)
    }
}
