package com.acaspro.pure.injection

import com.acaspro.pure.bridge.GmCommLinkRelay

/** Reads a UTF-8 text asset from app/src/main/assets/. */
interface AcasAssetReader {
    fun readText(path: String): String
}

/**
 * Builds the two document-start scripts. Upstream files are concatenated
 * verbatim (their @require dependencies are the matching files in
 * acas/userscript-components/); only our own polyfill and shims are added.
 */
object AcasScriptProvider {
    private const val POLYFILL = "native/gm_polyfill.js"
    private const val GUI_SHIM = "native/gui_shim.js"
    private const val SITE_SHIM = "native/site_shim.js"

    private val SITE_COMPONENTS = listOf(
        "acas/userscript-components/LegacyGM.js",
        "acas/userscript-components/CommLink.js",
        "acas/userscript-components/UniversalBoardDrawer.js",
        "acas/userscript-components/DynamicSettings.js",
        "acas/userscript-components/AutomaticMove.js",
        "acas/userscript-components/BoardChangeParser.js"
    )

    private val COMPONENT_EXPORTS = """
        globalThis.LOAD_LEGACY_GM_SUPPORT = LOAD_LEGACY_GM_SUPPORT;
        globalThis.CommLinkHandler = CommLinkHandler;
        globalThis.UniversalBoardDrawer = UniversalBoardDrawer;
        globalThis.DynamicSettingsCore = DynamicSettingsCore;
        globalThis.AutomaticMove = AutomaticMove;
        globalThis.BoardChangeParser = BoardChangeParser;
        globalThis.__ACAS_PURE_SITE__ = true;
    """.trimIndent()

    fun buildGuiScript(reader: AcasAssetReader): String = wrap(
        listOf(reader.require(POLYFILL), reader.require(GUI_SHIM))
    )

    /**
     * [backendUrl] is the loopback URL of the always-mounted GUI WebView. The
     * site shim uses it to keep the upstream "open backend tab" flow in-app.
     */
    fun buildSiteScript(reader: AcasAssetReader, backendUrl: String? = null): String {
        val parts = mutableListOf<String>()
        parts += SiteScope.documentStartGuardJs()
        parts += reader.require(POLYFILL)
        if(!backendUrl.isNullOrBlank()) {
            parts += "globalThis.__ACAS_PURE_BACKEND_URL__ = ${GmCommLinkRelay.jsonQuote(backendUrl)};"
        }
        SITE_COMPONENTS.forEach { parts += reader.require(it) }
        parts += COMPONENT_EXPORTS
        parts += reader.require(SITE_SHIM)
        parts += reader.require("acas/acas.user.js")
        return wrap(parts)
    }

    /** Asset paths that must exist for injection to work. */
    fun requiredAssetPaths(): List<String> = listOf(POLYFILL, GUI_SHIM, SITE_SHIM) +
        SITE_COMPONENTS + listOf("acas/acas.user.js")

    private fun wrap(parts: List<String>): String = buildString {
        append("(function(){\n'use strict';\n")
        parts.forEach { append(it).append('\n') }
        append("})();\n")
    }

    private fun AcasAssetReader.require(path: String): String =
        try {
            readText(path)
        } catch(error: Exception) {
            throw IllegalStateException("Missing bundled A.C.A.S asset: $path", error)
        }
}
