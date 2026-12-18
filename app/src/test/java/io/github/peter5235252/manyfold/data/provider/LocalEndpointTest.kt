package io.github.peter5235252.manyfold.data.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalEndpointTest {

    @Test
    fun `normalizes common local server base URLs`() {
        assertEquals(
            "http://192.168.1.50:11434/v1/chat/completions",
            LocalEndpoint.chatCompletionsUrl("http://192.168.1.50:11434"),
        )
        assertEquals(
            "http://192.168.1.50:11434/v1/chat/completions",
            LocalEndpoint.chatCompletionsUrl("http://192.168.1.50:11434/"),
        )
        assertEquals(
            "https://llm.example.ts.net/v1/chat/completions",
            LocalEndpoint.chatCompletionsUrl("https://llm.example.ts.net/v1"),
        )
        assertEquals(
            "http://localhost:8080/v1/chat/completions",
            LocalEndpoint.chatCompletionsUrl("http://localhost:8080/v1/chat/completions"),
        )
    }

    @Test
    fun `allows http only for private and local hosts`() {
        assertNull(LocalEndpoint.validate("http://192.168.1.50:11434"))
        assertNull(LocalEndpoint.validate("http://10.0.0.5:8080/v1"))
        assertNull(LocalEndpoint.validate("http://172.20.1.2:8080"))
        assertNull(LocalEndpoint.validate("http://localhost:11434"))
        assertNull(LocalEndpoint.validate("http://nas.local:8080"))
        assertNull(LocalEndpoint.validate("http://desktop:11434"))
        assertNull(LocalEndpoint.validate("http://100.100.1.2:11434")) // Tailscale / CGNAT
        assertNull(LocalEndpoint.validate("http://[::1]:11434"))
    }

    @Test
    fun `rejects cleartext public hosts and malformed URLs`() {
        assertNotNull(LocalEndpoint.validate("http://example.com:11434"))
        assertNotNull(LocalEndpoint.validate("http://8.8.8.8"))
        assertNotNull(LocalEndpoint.validate("ftp://192.168.1.2"))
        assertNotNull(LocalEndpoint.validate("not a url"))
        assertNotNull(LocalEndpoint.validate(""))
        assertNotNull(LocalEndpoint.validate("http://192.168.1.2:99999"))
    }

    @Test
    fun `allows https for public hosts`() {
        assertNull(LocalEndpoint.validate("https://llm.example.com/v1"))
        assertNull(LocalEndpoint.validate("https://llm.example.ts.net"))
    }

    @Test
    fun `classifies private hosts`() {
        assertTrue(LocalEndpoint.isPrivateHost("127.0.0.1"))
        assertTrue(LocalEndpoint.isPrivateHost("192.168.0.1"))
        assertTrue(LocalEndpoint.isPrivateHost("172.16.0.1"))
        assertTrue(LocalEndpoint.isPrivateHost("172.31.255.254"))
        assertTrue(LocalEndpoint.isPrivateHost("fd00::1"))
        assertTrue(LocalEndpoint.isPrivateHost("::1"))
        assertFalse(LocalEndpoint.isPrivateHost("172.32.0.1"))
        assertFalse(LocalEndpoint.isPrivateHost("example.com"))
    }
}
