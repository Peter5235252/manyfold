package io.github.peter5235252.manyfold.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class SystemPromptTest {

    private val zone = ZoneId.of("Europe/Budapest")
    private val winterMorning = ZonedDateTime.of(2026, 12, 18, 9, 5, 0, 0, zone)

    @Test
    fun `date-time prefix is first and includes date time period and zone`() {
        assertEquals(
            "Current date and time: Friday, 18 December 2026, 09:00 (morning; Europe/Budapest, UTC+01:00).",
            SystemPrompt.dateTimePrefix(winterMorning),
        )
    }

    @Test
    fun `prefix is stable within an hour and rolls over on the hour`() {
        val atStart = winterMorning.withMinute(0).withSecond(0).withNano(0)
        val atEnd = winterMorning.withMinute(59).withSecond(59).withNano(999_000_000)
        assertEquals(SystemPrompt.dateTimePrefix(atStart), SystemPrompt.dateTimePrefix(atEnd))
        assertEquals(
            "Current date and time: Friday, 18 December 2026, 10:00 (morning; Europe/Budapest, UTC+01:00).",
            SystemPrompt.dateTimePrefix(atEnd.plusHours(1)),
        )
    }

    @Test
    fun `time of day follows the hour`() {
        assertTrue(SystemPrompt.dateTimePrefix(winterMorning.withHour(4)).contains("(night;"))
        assertTrue(SystemPrompt.dateTimePrefix(winterMorning.withHour(11)).contains("(morning;"))
        assertTrue(SystemPrompt.dateTimePrefix(winterMorning.withHour(12)).contains("(afternoon;"))
        assertTrue(SystemPrompt.dateTimePrefix(winterMorning.withHour(16)).contains("(afternoon;"))
        assertTrue(SystemPrompt.dateTimePrefix(winterMorning.withHour(17)).contains("(evening;"))
        assertTrue(SystemPrompt.dateTimePrefix(winterMorning.withHour(20)).contains("(evening;"))
        assertTrue(SystemPrompt.dateTimePrefix(winterMorning.withHour(21)).contains("(night;"))
    }

    @Test
    fun `summer time uses the daylight-saving offset`() {
        val summer = ZonedDateTime.of(2026, 7, 1, 14, 30, 0, 0, zone)
        assertEquals(
            "Current date and time: Wednesday, 1 July 2026, 14:00 (afternoon; Europe/Budapest, UTC+02:00).",
            SystemPrompt.dateTimePrefix(summer),
        )
    }

    @Test
    fun `every system prompt starts with the date prefix`() {
        val plain = SystemPrompt.build(winterMorning, webSearchEnabled = false, desktopEnabled = false)
        assertTrue(plain.startsWith(SystemPrompt.dateTimePrefix(winterMorning)))
        assertTrue(plain.contains("never describe dates on or before today as future events"))
        assertTrue(plain.contains("hour-precise"))
        assertTrue(plain.contains("authoritative"))
        assertTrue(plain.contains("Do not question, doubt, or add caveats about this date or clock accuracy"))
        assertTrue(plain.contains("straw-man counterarguments"))
        assertTrue(plain.contains("'what it is not' or 'what it will not replace'"))
        assertTrue(plain.contains("'strip away the hype'"))
        assertTrue(plain.contains("Assume the user is intelligent"))
        assertTrue(plain.contains("Answer the user's actual question directly"))
        assertFalse(plain.contains("injected"))
        assertFalse(plain.contains("Web search is enabled"))
        assertFalse(plain.contains("desktop-exec"))

        val web = SystemPrompt.build(winterMorning, webSearchEnabled = true, desktopEnabled = false)
        assertTrue(web.startsWith(SystemPrompt.dateTimePrefix(winterMorning)))
        assertTrue(web.contains("Web search is enabled"))
        assertTrue(web.contains("Cite the sources"))

        val desktop = SystemPrompt.build(
            winterMorning,
            webSearchEnabled = true,
            desktopEnabled = true,
            desktopName = "cachyos-desktop",
        )
        assertTrue(desktop.startsWith(SystemPrompt.dateTimePrefix(winterMorning)))
        assertTrue(desktop.contains("cachyos-desktop"))
        assertTrue(desktop.contains("```desktop-exec"))
        assertTrue(desktop.contains("at most one desktop-exec block per reply"))

        val nativeDesktop = SystemPrompt.build(
            winterMorning,
            webSearchEnabled = true,
            desktopEnabled = true,
            desktopName = "cachyos-desktop",
            desktopNativeTool = true,
        )
        assertTrue(nativeDesktop.contains("`desktop_exec` tool"))
        assertTrue(nativeDesktop.contains("Never use fetch_url or web search to inspect or change the user's own PC"))
        assertFalse(nativeDesktop.contains("The only accepted format is one fenced code block"))
    }
}
