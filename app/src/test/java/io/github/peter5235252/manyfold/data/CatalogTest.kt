package io.github.peter5235252.manyfold.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogTest {

    @Test
    fun `model IDs are unique and every provider is present`() {
        val ids = ModelCatalog.models.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        for (provider in ProviderId.entries) {
            assertTrue("Missing provider info for $provider", ModelCatalog.providers.any { it.id == provider })
        }
    }

    @Test
    fun `current December 2026 flagship models are in the catalog`() {
        val expected = setOf(
            "gpt-6.3-astra", "gpt-6.2-sol", "gpt-6.1-terra", "gpt-6-luna",
            "claude-fable-5-2", "claude-opus-5-5", "claude-sonnet-5-5", "claude-haiku-5-5",
            "gemini-4-carbon", "gemini-4-neon", "gemini-4-hydrogen",
            "deepseek-flash",
            "local-openai-compatible", "demo-stream",
        )
        assertTrue(ModelCatalog.models.map { it.id }.containsAll(expected))
    }

    @Test
    fun `retired argon is not selectable and aliases to carbon`() {
        assertTrue(ModelCatalog.models.none { it.id == "gemini-4-argon" })
        assertEquals("gemini-4-carbon", ModelCatalog.deprecatedAliases["gemini-4-argon"])
        assertEquals("gemini-4-carbon", ModelCatalog.byId("gemini-4-argon").id)
    }

    @Test
    fun `default model is offline demo and needs no setup`() {
        val demo = ModelCatalog.byId(ModelCatalog.DEFAULT_MODEL_ID)
        assertEquals("demo-stream", demo.id)
        assertEquals(SetupKind.NONE, demo.setup)
        assertNotNull(ModelCatalog.byId("does-not-exist"))
    }

    @Test
    fun `local server needs setup while cloud models need keys`() {
        assertEquals(SetupKind.LOCAL_SERVER, ModelCatalog.byId("local-openai-compatible").setup)
        assertEquals(SetupKind.CLOUD_KEY, ModelCatalog.byId("gpt-6.3-astra").setup)
        assertFalse(ModelCatalog.models.isEmpty())
    }

    @Test
    fun `picker metadata stays terse`() {
        assertTrue(ModelCatalog.models.all { it.meta.length <= 28 })
        assertTrue(ModelCatalog.models.none { it.meta.contains("2026") || it.meta.contains("Released") })
    }
}
