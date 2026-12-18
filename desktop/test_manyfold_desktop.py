"""Unit tests for pure helpers in the Manyfold Desktop Bridge (stdlib only)."""
import base64
import json
import unittest

import manyfold_desktop as bridge


class DesktopBridgeTests(unittest.TestCase):
    def test_clip_text_keeps_head_and_tail(self):
        text = "A" * 50 + "MIDDLE" + "Z" * 50
        clipped = bridge.clip_text(text, 40)
        self.assertLessEqual(len(clipped), 40)
        self.assertTrue(clipped.startswith("A"))
        self.assertTrue(clipped.endswith("Z"))
        self.assertIn("truncated", clipped)
        self.assertEqual(bridge.clip_text("short", 40), "short")

    def test_pairing_uri_round_trip(self):
        payload = bridge.build_pairing_payload(
            "cachyos-desktop",
            ["https://192.168.1.50:8765", "https://100.64.0.10:8765"],
            "one-time-token-1234567890",
            "ab" * 32,
        )
        uri = bridge.build_pairing_uri(payload)
        self.assertTrue(uri.startswith("manyfold://pair?d="))
        encoded = uri.split("d=", 1)[1]
        decoded = json.loads(bridge.b64url_decode(encoded))
        self.assertEqual(decoded["v"], 1)
        self.assertEqual(decoded["name"], "cachyos-desktop")
        self.assertEqual(decoded["urls"], ["https://192.168.1.50:8765", "https://100.64.0.10:8765"])
        self.assertEqual(decoded["pt"], "one-time-token-1234567890")
        self.assertEqual(decoded["fp"], "ab" * 32)

    def test_device_token_hash_is_sha256_hex(self):
        digest = bridge.device_token_hash("secret-token")
        self.assertEqual(len(digest), 64)
        self.assertEqual(digest, bridge.device_token_hash("secret-token"))
        self.assertNotEqual(digest, bridge.device_token_hash("other-token"))

    def test_pairing_uri_has_no_padding(self):
        encoded = bridge.b64url_encode(b"hello")
        self.assertEqual(encoded, "aGVsbG8")
        self.assertEqual(bridge.b64url_decode(encoded), b"hello")


if __name__ == "__main__":
    unittest.main()
