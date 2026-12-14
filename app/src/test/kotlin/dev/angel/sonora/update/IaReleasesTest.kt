package dev.angel.sonora.update

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.angel.sonora.core.domain.recommendation.IaVariant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Los modelos de IA publicados (ADR 0035): cuál se ofrece y qué se comprueba al bajarlo. */
@RunWith(AndroidJUnit4::class)
class IaReleasesTest {
    private val base = "https://github.com/angelarzu2003/sonora-releases/releases/download"

    private fun asset(name: String, tag: String, size: Long = 10) =
        """{"name": "$name", "size": $size, "browser_download_url": "$base/$tag/$name"}"""

    private fun release(tag: String, files: List<String> = IaReleases.FILES + IaSignature.FILE, draft: Boolean = false) =
        """{"tag_name": "$tag", "draft": $draft, "prerelease": true, "body": "Mejoras de $tag",
            "assets": [${files.joinToString { asset(it, tag) }}]}"""

    @Test
    fun `the newest complete release of each model is offered`() {
        val json = "[" + listOf(
            release("ia-ligero-v1"),
            release("ia-ligero-v2"),
            release("ia-ligero-v3", draft = true),
            release("ia-completo-v1", files = IaReleases.FILES - "mapa.bin"),
            release("v2.0.49"),
        ).joinToString() + "]"
        val found = IaReleases.parse(json)
        assertEquals(setOf(IaVariant.LIGHT), found.keys)
        val light = found.getValue(IaVariant.LIGHT)
        assertEquals(2, light.release.version)
        assertEquals("ia-ligero-v2", light.tag)
        assertEquals(60L, light.release.bytes)
        assertEquals("Mejoras de ia-ligero-v2", light.release.notes)
    }

    @Test
    fun `each file also comes with its copy in the Cloudflare mirror`() {
        val light = IaReleases.parse("[" + release("ia-ligero-v3") + "]").getValue(IaVariant.LIGHT)
        val map = light.assets.first { it.name == "mapa.bin" }
        assertEquals("https://surco-modelos.surco-angel.workers.dev/ia-ligero-v3/mapa.bin", map.mirror)
        assertEquals("$base/ia-ligero-v3/mapa.bin", map.url)
    }

    @Test
    fun `a model on the second page of the list is also found`() {
        val first = "[" + (List(49) { release("v2.0.$it") } + release("ia-ligero-v3")).joinToString() + "]"
        val second = "[" + listOf(release("ia-completo-v2"), release("ia-completo-v3")).joinToString() + "]"
        val found = IaReleases.parse(listOf(first, second))
        assertEquals(3, found.getValue(IaVariant.FULL).release.version)
        assertEquals(3, found.getValue(IaVariant.LIGHT).release.version)
    }

    @Test
    fun `only files from the official repository are downloaded`() {
        assertTrue(IaReleases.isOfficial("https://github.com/angelarzu2003/sonora-releases/releases/download/ia-ligero-v1/mapa.bin"))
        assertFalse(IaReleases.isOfficial("https://example.com/angelarzu2003/sonora-releases/releases/download/ia-ligero-v1/mapa.bin"))
    }

    @Test
    fun `the published list of ai artists skips comments and blank lines`() {
        val text = "# Artistas de música hecha con IA\n\nDrift & Dusk\n  The Velvet Sundown  \n# dudoso: Otro\n"
        assertEquals(setOf("Drift & Dusk", "The Velvet Sundown"), IaReleases.parseAiList(text))
        assertTrue("Breaking Rust" in IaReleases.BUILT_IN_AI_ARTISTS)
    }

    /** El manifiesto no lista su propia suma: no por eso la descarga es inválida. */
    @Test
    fun `checksums come from the manifest, which does not list itself`() {
        val manifest = """
            {"version": "2026-11-29-paso596k",
             "archivos": {"mapa.bin": {"bytes": 3, "sha256": "ABC"}, "prueba.json": {"sha256": "def"}}}
        """.trimIndent()
        assertEquals(mapOf("mapa.bin" to "abc", "prueba.json" to "def"), IaReleases.checksums(manifest))
        assertFalse("manifiesto.json" in IaReleases.checksums(manifest))
        assertEquals("2026-11-29-paso596k", IaReleases.manifestVersion(manifest))
        assertEquals(emptyMap<String, String>(), IaReleases.checksums("no es json"))
    }

    @Test
    fun `a release without the signed manifest is not offered`() {
        val json = "[" + release("ia-ligero-v4", files = IaReleases.FILES) + "]"
        assertEquals(emptyMap<IaVariant, Any>(), IaReleases.parse(json))
    }

    @Test
    fun `only the models on the phone update by themselves, both if both are there, none without a model`() {
        val published = mapOf(IaVariant.LIGHT to 1, IaVariant.FULL to 2)
        assertEquals(listOf(IaVariant.FULL), IaReleases.updatesFor(mapOf(IaVariant.FULL to 1), published))
        assertEquals(emptyList<IaVariant>(), IaReleases.updatesFor(mapOf(IaVariant.LIGHT to 1), published))
        val both = mapOf(IaVariant.LIGHT to 1, IaVariant.FULL to 1)
        assertEquals(listOf(IaVariant.LIGHT, IaVariant.FULL), IaReleases.updatesFor(both, published + (IaVariant.LIGHT to 2)))
        assertEquals(emptyList<IaVariant>(), IaReleases.updatesFor(emptyMap(), published))
        // Copiado a mano (versión 0): no se toca.
        assertEquals(emptyList<IaVariant>(), IaReleases.updatesFor(mapOf(IaVariant.FULL to 0), published))
    }
}
