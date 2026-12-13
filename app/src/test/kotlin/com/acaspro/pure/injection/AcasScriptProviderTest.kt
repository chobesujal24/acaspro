package com.acaspro.pure.injection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AcasScriptProviderTest {

    private class FakeReader(private val files: Map<String, String>) : AcasAssetReader {
        override fun readText(path: String): String = files[path]
            ?: throw NoSuchFileException(path)
    }

    private class NoSuchFileException(path: String) : Exception(path)

    private fun reader(): AcasAssetReader {
        val files = AcasScriptProvider.requiredAssetPaths().associateWith { "/* $it */" }.toMutableMap()
        return FakeReader(files)
    }

    @Test
    fun `GUI script contains polyfill and GUI shim but never the userscript`() {
        val script = AcasScriptProvider.buildGuiScript(reader())
        assertTrue(script.contains("/* native/gm_polyfill.js */"))
        assertTrue(script.contains("/* native/gui_shim.js */"))
        assertFalse(script.contains("/* acas/acas.user.js */"))
        assertFalse(script.contains("UniversalBoardDrawer"))
        assertTrue(script.trimStart().startsWith("(function(){"))
    }

    @Test
    fun `site script orders guard polyfill components shim and userscript`() {
        val script = AcasScriptProvider.buildSiteScript(reader())
        val positions = listOf(
            "location.protocol !== 'https:'",
            "/* native/gm_polyfill.js */",
            "/* acas/userscript-components/LegacyGM.js */",
            "/* acas/userscript-components/CommLink.js */",
            "/* acas/userscript-components/UniversalBoardDrawer.js */",
            "/* acas/userscript-components/DynamicSettings.js */",
            "/* acas/userscript-components/AutomaticMove.js */",
            "/* acas/userscript-components/BoardChangeParser.js */",
            "globalThis.CommLinkHandler = CommLinkHandler;",
            "/* native/site_shim.js */",
            "/* acas/acas.user.js */"
        ).map { marker ->
            val index = script.indexOf(marker)
            assertTrue("missing marker: $marker", index >= 0)
            index
        }
        assertEquals(positions.sorted(), positions)
        assertTrue(script.contains("globalThis.unsafeWindow") || script.contains("/* native/gm_polyfill.js */"))
    }

    @Test
    fun `site script scoping guard is generated from SiteScope`() {
        val script = AcasScriptProvider.buildSiteScript(reader())
        assertTrue(script.contains(SiteScope.documentStartGuardJs().trim()))
        assertTrue(script.contains("window.top !== window"))
    }

    @Test
    fun `site script injects the loopback GUI URL as a safe JS string literal`() {
        val url = "http://127.0.0.1:41234/acas/app/index.html"
        val script = AcasScriptProvider.buildSiteScript(reader(), url)
        assertTrue(script.contains("globalThis.__ACAS_PURE_BACKEND_URL__ = \"$url\";"))
        assertTrue(script.indexOf("globalThis.__ACAS_PURE_BACKEND_URL__") >
            script.indexOf("/* native/gm_polyfill.js */"))
        assertTrue(script.indexOf("globalThis.__ACAS_PURE_BACKEND_URL__") <
            script.indexOf("/* acas/userscript-components/LegacyGM.js */"))
        assertFalse(AcasScriptProvider.buildSiteScript(reader()).contains("__ACAS_PURE_BACKEND_URL__"))
    }

    @Test
    fun `required asset paths include the real upstream userscript components`() {
        val paths = AcasScriptProvider.requiredAssetPaths()
        assertTrue(paths.contains("acas/acas.user.js"))
        assertTrue(paths.contains("acas/userscript-components/CommLink.js"))
        assertTrue(paths.contains("acas/userscript-components/UniversalBoardDrawer.js"))
        assertTrue(paths.contains("native/gm_polyfill.js"))
        assertEquals(paths.distinct().size, paths.size)
    }

    @Test(expected = IllegalStateException::class)
    fun `a missing bundled asset fails loudly instead of injecting a broken script`() {
        AcasScriptProvider.buildSiteScript(FakeReader(emptyMap()))
    }
}
