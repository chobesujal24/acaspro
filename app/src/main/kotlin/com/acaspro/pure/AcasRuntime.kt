package com.acaspro.pure

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.util.Log
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.acaspro.pure.bridge.AcasGmStorageBridge
import com.acaspro.pure.bridge.GmCommLinkRelay
import com.acaspro.pure.bridge.SharedPreferencesGmPersistence
import com.acaspro.pure.bridge.WebViewGmDispatcher
import com.acaspro.pure.injection.AcasScriptProvider
import com.acaspro.pure.injection.AndroidAssetReader
import com.acaspro.pure.injection.SiteScope
import com.acaspro.pure.server.AcasAssetServer
import com.acaspro.pure.server.AndroidAssetSource

enum class AcasView { PLAY, CONTROL_PANEL }

data class AcasPopup(val id: Long, val webView: WebView)

/**
 * Owns both always-mounted WebViews, the shared GM_* relay and the loopback
 * asset server. Created once per Activity; configChanges in the manifest keeps
 * it (and the loaded WASM engines) alive across rotations.
 */
class AcasRuntime(private val activity: ComponentActivity) {
    companion object {
        private const val TAG = "AcasRuntime"
        private const val GUI_ID = "acas-gui"
        private const val SITE_ID = "chess-site"
        private const val CHROME_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val reader = AndroidAssetReader(activity.assets)
    private val relay = GmCommLinkRelay(SharedPreferencesGmPersistence(activity))
    val server: AcasAssetServer = AcasAssetServer(AndroidAssetSource(activity.assets)).start()
    private val guiUrl: String = server.urlFor("app/index.html")
    private val guiScript: String = AcasScriptProvider.buildGuiScript(reader)
    private val siteScript: String = AcasScriptProvider.buildSiteScript(reader, guiUrl)
    private val documentStartSupported: Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    val guiWebView: WebView
    val siteWebView: WebView
    val popups = mutableStateListOf<AcasPopup>()
    /** Incremented when upstream asks to open its backend tab. */
    val controlPanelRequest = mutableStateOf(0)

    @Volatile
    var arrowsVisible: Boolean = true
        private set

    private var nextPopupId = 1L
    private var loadedSite: SiteScope.PlaySite? = null

    init {
        guiWebView = createWebView(GUI_ID, guiScript, setOf(server.origin))
        siteWebView = createWebView(SITE_ID, siteScript, SiteScope.ALLOWED_ORIGIN_RULES)
        relay.registerWebView(GUI_ID, WebViewGmDispatcher(guiWebView))
        relay.registerWebView(SITE_ID, WebViewGmDispatcher(siteWebView))

        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(siteWebView, true)
        }
        if(!documentStartSupported) {
            Log.w(TAG, "Document-start scripts unsupported; using onPageStarted fallback")
        }
    }

    fun start() {
        guiWebView.loadUrl(guiUrl)
        loadSite(SiteScope.PlaySite.CHESS_COM)
    }

    fun loadSite(site: SiteScope.PlaySite) {
        if(loadedSite == site && siteWebView.url != null) return
        loadedSite = site
        mainHandler.post { siteWebView.loadUrl(site.homeUrl) }
    }

    fun reload(view: AcasView) {
        mainHandler.post {
            when(view) {
                AcasView.PLAY -> siteWebView.reload()
                AcasView.CONTROL_PANEL -> guiWebView.reload()
            }
        }
    }

    fun setArrowsVisible(visible: Boolean) {
        arrowsVisible = visible
        val script = "window.__acasPureSetArrowsVisible && window.__acasPureSetArrowsVisible($visible);"
        mainHandler.post { siteWebView.evaluateJavascript(script, null) }
    }

    fun closePopup(id: Long) {
        mainHandler.post {
            val index = popups.indexOfFirst { it.id == id }
            if(index >= 0) {
                val popup = popups.removeAt(index)
                popup.webView.destroy()
            }
        }
    }

    fun goBackInSite(): Boolean {
        if(popups.isNotEmpty()) {
            closePopup(popups.last().id)
            return true
        }
        return if(siteWebView.canGoBack()) {
            siteWebView.goBack()
            true
        } else false
    }

    fun destroy() {
        relay.unregisterWebView(GUI_ID)
        relay.unregisterWebView(SITE_ID)
        popups.forEach { it.webView.destroy() }
        popups.clear()
        guiWebView.destroy()
        siteWebView.destroy()
        server.close()
        CookieManager.getInstance().flush()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configure(webView: WebView) {
        webView.setBackgroundColor(Color.TRANSPARENT)
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            mediaPlaybackRequiresUserGesture = false
            userAgentString = CHROME_USER_AGENT
        }
    }

    private fun createWebView(id: String, script: String, originRules: Set<String>): WebView {
        val webView = WebView(activity)
        configure(webView)
        val bridge = AcasGmStorageBridge(relay, id, activity) { url ->
            if(url == guiUrl || url.startsWith("${server.origin}/")) {
                // Upstream "Open GUI" / backend-ready fallback: reveal WebView A.
                mainHandler.post { controlPanelRequest.value++ }
            } else {
                // No external browser and no arbitrary hosts: the native port
                // deliberately ignores any other GM_openInTab destination.
                Log.d(TAG, "Ignoring external GM_openInTab($url)")
            }
        }
        webView.addJavascriptInterface(bridge, "AcasNative")

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url.toString()
                return if(id == GUI_ID) {
                    !url.startsWith(server.origin) && url != "about:blank" && !url.startsWith("data:")
                } else {
                    !SiteScope.isAllowedNavigation(url)
                }
            }

            override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                if(!documentStartSupported && shouldInject(id, url)) {
                    view.evaluateJavascript(script, null)
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                if(id == SITE_ID && SiteScope.isInjectionAllowed(url)) {
                    setArrowsVisible(arrowsVisible)
                }
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                if(id != SITE_ID || resultMsg == null) return false
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                val popup = createPopupWebView()
                transport.webView = popup.webView
                resultMsg.sendToTarget()
                popups.add(popup)
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                val popup = popups.firstOrNull { it.webView == window } ?: return
                closePopup(popup.id)
            }
        }

        if(documentStartSupported) {
            WebViewCompat.addDocumentStartJavaScript(webView, script, originRules)
        }
        return webView
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createPopupWebView(): AcasPopup {
        val popupWebView = WebView(activity)
        configure(popupWebView)
        CookieManager.getInstance().setAcceptThirdPartyCookies(popupWebView, true)
        val popup = AcasPopup(nextPopupId++, popupWebView)
        popupWebView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                !SiteScope.isAllowedNavigation(request.url.toString())
        }
        popupWebView.webChromeClient = object : WebChromeClient() {
            override fun onCloseWindow(window: WebView?) = closePopup(popup.id)
        }
        return popup
    }

    private fun shouldInject(id: String, url: String): Boolean =
        if(id == GUI_ID) url.startsWith(server.origin) else SiteScope.isInjectionAllowed(url)
}
