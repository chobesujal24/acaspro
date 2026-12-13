package com.acaspro.pure.bridge

/**
 * Persistent backing store for Tampermonkey values. Values are already encoded
 * as JSON text; this interface never interprets them.
 */
interface GmPersistence {
    fun loadAll(): Map<String, String>
    fun put(key: String, valueJson: String)
    fun remove(key: String)
}

/** Test/standalone persistence with no Android dependency. */
class InMemoryGmPersistence : GmPersistence {
    private val values = java.util.concurrent.ConcurrentHashMap<String, String>()

    override fun loadAll(): Map<String, String> = HashMap(values)

    override fun put(key: String, valueJson: String) {
        values[key] = valueJson
    }

    override fun remove(key: String) {
        values.remove(key)
    }
}
