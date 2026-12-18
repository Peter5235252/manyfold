package io.github.peter5235252.manyfold.data

import org.json.JSONObject

/**
 * Reads a string field without org.json's surprising JSONObject.NULL behaviour.
 *
 * `JSONObject.optString("content")` returns the literal text "null" when the
 * field exists with a JSON null value. Streaming APIs such as DeepSeek send
 * `"content": null` on reasoning-only deltas (and `"reasoning_content": null`
 * on answer deltas), which used to inject "null" into every reply. Missing or
 * null fields must read as an empty string instead.
 */
internal fun JSONObject.optText(name: String): String = if (isNull(name)) "" else optString(name)
