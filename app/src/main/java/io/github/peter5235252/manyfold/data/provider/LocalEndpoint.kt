package io.github.peter5235252.manyfold.data.provider

import java.net.URI

/**
 * Validation and URL normalization for user-supplied local model servers.
 * Cleartext HTTP is allowed only for loopback, LAN, link-local, CGNAT/Tailscale
 * and single-label host names; public hosts must use HTTPS.
 */
object LocalEndpoint {

    fun chatCompletionsUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        return when {
            trimmed.endsWith("/chat/completions") -> trimmed
            trimmed.endsWith("/v1") -> "$trimmed/chat/completions"
            else -> "$trimmed/v1/chat/completions"
        }
    }

    /** Returns a user-facing error, or null when [baseUrl] is acceptable. */
    fun validate(baseUrl: String): String? {
        val trimmed = baseUrl.trim()
        if (trimmed.isEmpty()) return "Enter your local server URL."
        if (trimmed.any { it.isWhitespace() }) return "The server URL must not contain spaces."
        val uri = runCatching { URI(trimmed) }.getOrNull()
            ?: return "That does not look like a valid URL."
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return "Use an http:// or https:// URL."
        val host = uri.host?.lowercase()?.removeSurrounding("[", "]")
        if (host.isNullOrBlank()) return "The URL needs a host name or IP address."
        if (uri.port != -1 && uri.port !in 1..65535) return "The URL has an invalid port."
        if (scheme == "http" && !isPrivateHost(host)) {
            return "Use HTTPS for non-local servers. HTTP is allowed only for private or LAN addresses."
        }
        return null
    }

    fun isPrivateHost(rawHost: String): Boolean {
        val host = rawHost.lowercase().removeSurrounding("[", "]")
        if (host == "localhost" || host == "::1") return true
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home.arpa")) return true

        // IPv6 unique-local (fc00::/7) and link-local (fe80::/10).
        if (host.contains(':')) {
            return host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80")
        }

        val parts = host.split('.')
        if (parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 }) {
            val a = parts[0].toInt()
            val b = parts[1].toInt()
            return when {
                a == 127 -> true                         // loopback
                a == 10 -> true                          // RFC 1918
                a == 192 && b == 168 -> true             // RFC 1918
                a == 172 && b in 16..31 -> true          // RFC 1918
                a == 169 && b == 254 -> true             // link-local
                a == 100 && b in 64..127 -> true         // CGNAT / Tailscale
                else -> false
            }
        }

        // Single-label names like "nas" or "desktop" are resolved on the local network.
        return parts.size == 1 && !host.contains(':')
    }
}
