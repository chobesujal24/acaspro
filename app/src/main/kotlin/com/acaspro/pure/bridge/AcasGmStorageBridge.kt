package com.acaspro.pure.bridge

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.widget.Toast

/**
 * The `AcasNative` JavascriptInterface exposed to WebView A (A.C.A.S GUI) and
 * WebView B (Chess.com / Lichess). One instance per WebView; both instances
 * share a single [GmCommLinkRelay].
 *
 * JS-side GM_* functions live in assets/native/gm_polyfill.js. Keeping the
 * listener registry in Kotlin is what makes cross-WebView CommLink IPC
 * immediate instead of polled.
 */
class AcasGmStorageBridge(
    private val relay: GmCommLinkRelay,
    private val webViewId: String,
    private val context: Context,
    private val onOpenInTab: (String) -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val appContext = context.applicationContext

    @JavascriptInterface
    fun getValue(key: String): String? = relay.getValue(webViewId, key)

    @JavascriptInterface
    fun setValue(key: String, valueJson: String) {
        relay.setValue(webViewId, key, valueJson)
    }

    @JavascriptInterface
    fun deleteValue(key: String) {
        relay.deleteValue(webViewId, key)
    }

    @JavascriptInterface
    fun listValues(): String = relay.listValues(webViewId)

    @JavascriptInterface
    fun addValueChangeListener(listenerId: String, key: String) {
        relay.addValueChangeListener(webViewId, listenerId, key)
    }

    @JavascriptInterface
    fun removeValueChangeListener(listenerId: String): Boolean =
        relay.removeValueChangeListener(webViewId, listenerId)

    /** A new document has a new JS context; old callback ids are unusable. */
    @JavascriptInterface
    fun resetListeners() {
        relay.clearListeners(webViewId)
    }

    /** Document-start scripts run in the page world, so unsafeWindow === window. */
    @JavascriptInterface
    fun unsafeWindow(): String = "window"

    /** A.C.A.S asks the userscript manager to open its GUI; ours is always mounted. */
    @JavascriptInterface
    fun openInTab(url: String) {
        mainHandler.post {
            try {
                onOpenInTab(url)
            } catch(ignored: Exception) {
                // The host Activity may already be gone.
            }
        }
    }

    @JavascriptInterface
    fun setClipboard(text: String) {
        mainHandler.post {
            val manager = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            manager?.setPrimaryClip(ClipData.newPlainText("A.C.A.S Pure", text))
        }
    }

    @JavascriptInterface
    fun notify(message: String) {
        mainHandler.post {
            try {
                Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
            } catch(ignored: Exception) {
                // Toast is best-effort only.
            }
        }
    }

    @JavascriptInterface
    fun bridgeInfo(): String =
        "{\"webViewId\":${GmCommLinkRelay.jsonQuote(webViewId)},\"version\":1}"
}
