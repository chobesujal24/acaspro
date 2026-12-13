package com.acaspro.pure.bridge

import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import java.lang.ref.WeakReference

/** evaluateJavascript must run on the WebView's UI thread. */
class WebViewGmDispatcher(webView: WebView) : GmCommLinkRelay.GmWebViewDispatcher {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val webViewRef = WeakReference(webView)

    override fun dispatch(script: String) {
        mainHandler.post {
            try {
                webViewRef.get()?.evaluateJavascript(script, null)
            } catch(ignored: Exception) {
                // WebView was destroyed during a configuration teardown.
            }
        }
    }
}
