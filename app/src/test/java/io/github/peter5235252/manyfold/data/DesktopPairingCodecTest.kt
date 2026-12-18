package io.github.peter5235252.manyfold.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class DesktopPairingCodecTest {

    private val fingerprint = "0123456789abcdef".repeat(4)

    private fun payloadJson(
        name: String = "cachyos-desktop",
        urls: List<String> = listOf("https://192.168.1.50:8765", "https://100.64.0.10:8765"),
        token: String = "pairing-token-1234567890",
    ): String = JSONObject()
        .put("v", 1)
        .put("name", name)
        .put("urls", JSONArray(urls))
        .put("pt", token)
        .put("fp", fingerprint)
        .toString()

    private fun encodeLink(json: String): String {
        val data = Base64.getUrlEncoder().withoutPadding().encodeToString(json.toByteArray())
        return "manyfold://pair?d=$data"
    }

    @Test
    fun `parses the QR deep link payload`() {
        val payload = DesktopPairingCodec.parse(encodeLink(payloadJson()))
        assertEquals("cachyos-desktop", payload.name)
        assertEquals(listOf("https://192.168.1.50:8765", "https://100.64.0.10:8765"), payload.urls)
        assertEquals("pairing-token-1234567890", payload.pairingToken)
        assertEquals(fingerprint, payload.fingerprint)
    }

    @Test
    fun `parses raw JSON payload and normalizes trailing slashes`() {
        val payload = DesktopPairingCodec.parse(payloadJson(urls = listOf("https://nas.local:8765/")))
        assertEquals(listOf("https://nas.local:8765"), payload.urls)
    }

    @Test
    fun `rejects unrelated QR text and unsafe URLs`() {
        assertThrows(DesktopException::class.java) { DesktopPairingCodec.parse("https://example.com") }
        assertThrows(DesktopException::class.java) {
            DesktopPairingCodec.parse(payloadJson(urls = listOf("http://192.168.1.50:8765")))
        }
        assertThrows(DesktopException::class.java) {
            DesktopPairingCodec.parse(payloadJson(token = "short"))
        }
        assertThrows(DesktopException::class.java) {
            DesktopPairingCodec.parse(payloadJson(urls = emptyList()))
        }
    }

    @Test
    fun `stored pairing round-trips without losing fields`() {
        val pairing = DesktopPairing(
            name = "cachyos-desktop",
            urls = listOf("https://192.168.1.50:8765"),
            fingerprint = fingerprint,
            deviceId = "device-abc",
            token = "device-token-1234567890",
        )
        val encoded = DesktopPairingCodec.encodeStored(pairing)
        assertEquals(pairing, DesktopPairingCodec.parseStored(encoded))
    }

    @Test
    fun `corrupt stored pairing is ignored`() {
        assertNull(DesktopPairingCodec.parseStored("not json"))
        assertNull(DesktopPairingCodec.parseStored("""{"urls":[],"fp":"x","device_id":"a","token":"b"}"""))
    }

    @Test
    fun `tool output clipping keeps both ends`() {
        val long = "A".repeat(50) + "MIDDLE" + "Z".repeat(50)
        val clipped = DesktopClient.clipOutput(long, 40)
        assertTrue(clipped.length <= 40)
        assertTrue(clipped.startsWith("A"))
        assertTrue(clipped.endsWith("Z"))
        assertTrue(clipped.contains("…"))
        assertNotNull(DesktopClient.clipOutput("short", 40))
        assertEquals("short", DesktopClient.clipOutput("short", 40))
    }
}
