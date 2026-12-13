package com.acaspro.pure.bridge

/**
 * The native equivalent of Tampermonkey's cross-tab value store and
 * GM_addValueChangeListener IPC ("CommLink").
 *
 * Two WebViews share one instance. A write made by one WebView is visible to
 * both immediately (in-memory cache) and synchronously dispatches the JS
 * callbacks registered by the *other* WebView. There is no polling: the
 * dispatch script is handed to the target WebView inside the write call.
 *
 * This class is pure Kotlin/JVM so it can be unit tested without Android.
 */
class GmCommLinkRelay(private val persistence: GmPersistence) {

    fun interface GmWebViewDispatcher {
        /** Must be safe to call from any thread. */
        fun dispatch(script: String)
    }

    private data class Listener(val id: String, val webViewId: String, val key: String)

    private val lock = Any()
    private val values = LinkedHashMap<String, String>()
    private val versions = HashMap<String, Long>()
    private val listeners = LinkedHashMap<String, Listener>()
    private val dispatchers = HashMap<String, GmWebViewDispatcher>()

    init {
        values.putAll(persistence.loadAll())
    }

    fun registerWebView(webViewId: String, dispatcher: GmWebViewDispatcher) {
        synchronized(lock) { dispatchers[webViewId] = dispatcher }
    }

    fun unregisterWebView(webViewId: String) {
        synchronized(lock) {
            dispatchers.remove(webViewId)
            listeners.entries.removeIf { it.value.webViewId == webViewId }
        }
    }

    fun getValue(webViewId: String, key: String): String? = synchronized(lock) { values[key] }

    fun listValues(webViewId: String): String = synchronized(lock) {
        values.keys.sorted().joinToString(",", "[", "]") { jsonQuote(it) }
    }

    fun setValue(webViewId: String, key: String, valueJson: String) {
        require(key.isNotBlank()) { "GM key must not be blank" }
        val scripts: List<Pair<GmWebViewDispatcher, String>> = synchronized(lock) {
            val oldValue = values[key]
            versions[key] = (versions[key] ?: 0L) + 1L
            values[key] = valueJson
            persistence.put(key, valueJson)
            dispatchScriptsLocked(webViewId, key, oldValue, valueJson)
        }
        dispatchAll(scripts)
    }

    fun deleteValue(webViewId: String, key: String) {
        require(key.isNotBlank()) { "GM key must not be blank" }
        val scripts: List<Pair<GmWebViewDispatcher, String>> = synchronized(lock) {
            val oldValue = values.remove(key) ?: return
            versions[key] = (versions[key] ?: 0L) + 1L
            persistence.remove(key)
            dispatchScriptsLocked(webViewId, key, oldValue, null)
        }
        dispatchAll(scripts)
    }

    fun addValueChangeListener(webViewId: String, listenerId: String, key: String) {
        require(listenerId.isNotBlank() && key.isNotBlank()) { "Listener id and key must not be blank" }
        synchronized(lock) {
            val existing = listeners[listenerId]
            require(existing == null || existing.webViewId == webViewId) {
                "Listener id already belongs to another WebView"
            }
            listeners[listenerId] = Listener(listenerId, webViewId, key)
        }
    }

    fun removeValueChangeListener(webViewId: String, listenerId: String): Boolean = synchronized(lock) {
        val listener = listeners[listenerId] ?: return false
        if(listener.webViewId != webViewId) return false
        listeners.remove(listenerId) != null
    }

    /** Called at document-start; listeners from a previous document are stale. */
    fun clearListeners(webViewId: String): Int = synchronized(lock) {
        val before = listeners.size
        listeners.entries.removeIf { it.value.webViewId == webViewId }
        before - listeners.size
    }

    fun versionOf(key: String): Long = synchronized(lock) { versions[key] ?: 0L }

    fun listenerCount(webViewId: String? = null): Int = synchronized(lock) {
        if(webViewId == null) listeners.size else listeners.values.count { it.webViewId == webViewId }
    }

    private fun dispatchScriptsLocked(
        originWebViewId: String,
        key: String,
        oldValue: String?,
        newValue: String?
    ): List<Pair<GmWebViewDispatcher, String>> {
        val result = ArrayList<Pair<GmWebViewDispatcher, String>>()
        for(listener in listeners.values) {
            if(listener.webViewId == originWebViewId || listener.key != key) continue
            val dispatcher = dispatchers[listener.webViewId] ?: continue
            result += dispatcher to dispatchScript(listener.id, key, oldValue, newValue)
        }
        return result
    }

    private fun dispatchAll(scripts: List<Pair<GmWebViewDispatcher, String>>) {
        // Never call out to WebView while holding the store lock.
        for((dispatcher, script) in scripts) dispatcher.dispatch(script)
    }

    companion object {
        /** JSON string literal, no external JSON library needed on Android or JVM. */
        fun jsonQuote(value: String): String = buildString(value.length + 2) {
            append('"')
            for(ch in value) {
                when(ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if(ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
                }
            }
            append('"')
        }

        /** The exact script pushed into the target WebView's JS context. */
        fun dispatchScript(
            listenerId: String,
            key: String,
            oldValueJson: String?,
            newValueJson: String?
        ): String {
            val payload = buildString {
                append("{\"listenerId\":").append(jsonQuote(listenerId))
                append(",\"key\":").append(jsonQuote(key))
                append(",\"oldValue\":").append(oldValueJson?.let { jsonQuote(it) } ?: "null")
                append(",\"newValue\":").append(newValueJson?.let { jsonQuote(it) } ?: "null")
                append(",\"remote\":true}")
            }
            return "window.__acasGmDispatch && window.__acasGmDispatch(${jsonQuote(payload)});"
        }
    }
}
