package io.github.peter5235252.manyfold.data

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Builds the system prompt shared by every provider. The current date and
 * time-of-day prefix is always first so models stop treating recent releases
 * and events as being "in the future".
 */
object SystemPrompt {

    private val DATE_FORMAT = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy, HH:mm", Locale.ENGLISH)

    const val DESKTOP_TOOL_PROMPT =
        "Desktop tool: you may request shell commands on the user's paired desktop. " +
            "The only accepted format is one fenced code block whose language tag is exactly desktop-exec and whose body is one shell command, for example:\n" +
            "```desktop-exec\nuname -sm\n```\n" +
            "Rules: emit at most one desktop-exec block per reply; do not use JSON, XML or any other tool syntax for desktop commands; never wrap it in another code block. " +
            "The user must approve each command in the app; the output is returned to you in the next user message. " +
            "Use it only when the user's request needs the desktop."

    internal fun timeOfDay(hour: Int): String = when (hour) {
        in 5..11 -> "morning"
        in 12..16 -> "afternoon"
        in 17..20 -> "evening"
        else -> "night"
    }

    /**
     * Truncated to the start of the current hour (12:00, 13:00, 14:00 …).
     * Keeping the prefix byte-stable for an hour preserves provider prompt
     * cache hits; computing it per request makes it roll over on the hour
     * without a timer.
     */
    fun dateTimePrefix(now: ZonedDateTime = ZonedDateTime.now()): String {
        val hour = now.truncatedTo(ChronoUnit.HOURS)
        val offset = hour.offset.id.let { if (it == "Z") "UTC" else "UTC$it" }
        return "Current date and time: ${hour.format(DATE_FORMAT)} " +
            "(${timeOfDay(hour.hour)}; ${hour.zone.id}, $offset)."
    }

    const val DESKTOP_NATIVE_TOOL_PROMPT =
        "Desktop tool: use the `desktop_exec` tool with {\"command\": \"...\"} to run a shell command on the user's paired desktop. " +
            "The user must approve each command in the app and the output is returned as the tool result. " +
            "Use desktop_exec for anything on the user's own computer — system state, files, apps, wallpaper, settings and diagnostics. " +
            "Never use fetch_url or web search to inspect or change the user's own PC. Do not write desktop-exec code blocks when the desktop_exec tool is available."

    fun build(
        now: ZonedDateTime = ZonedDateTime.now(),
        webSearchEnabled: Boolean,
        desktopEnabled: Boolean,
        desktopName: String? = null,
        desktopNativeTool: Boolean = false,
    ): String = buildString {
        append(dateTimePrefix(now))
        append(" This hour-precise value comes from the device's system clock and is authoritative. ")
        append("Use it as the current date and hour when interpreting relative dates and judging whether information is recent; ")
        append("never describe dates on or before today as future events. ")
        append("Do not question, doubt, or add caveats about this date or clock accuracy unless the user asks about clock reliability. ")
        append("Answer the user's actual question directly and on its own terms. Assume the user is intelligent and asking in good faith. Do not invent naïve misinterpretations, straw-man counterarguments, 'what it is not' or 'what it will not replace' disclaimers, or patronizing preemptive clarifications the user did not ask for. Never use debunking or lecturing framing such as 'strip away the hype', 'hype vs reality', 'reality check', 'myth-busting', or 'let me set you straight'; do not pad answers with obvious limitations or basic caveats.")
        if (webSearchEnabled) {
            append("\n\nWeb search is enabled. Use it for recent events, releases, prices, schedules, and anything time-sensitive. Cite the sources you use.")
        }
        if (desktopEnabled) {
            if (!desktopName.isNullOrBlank()) {
                append("\n\nA desktop named ").append(desktopName).append(" is paired with this app for shell commands.")
            }
            append("\n\n").append(if (desktopNativeTool) DESKTOP_NATIVE_TOOL_PROMPT else DESKTOP_TOOL_PROMPT)
        }
    }
}
