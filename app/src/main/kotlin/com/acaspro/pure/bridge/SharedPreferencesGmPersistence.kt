package com.acaspro.pure.bridge

import android.content.Context
import android.content.SharedPreferences

/** SharedPreferences-backed GM_* store. apply() is asynchronous and coalesces
 *  the high-frequency CommLink packet writes; the relay keeps the hot copy. */
class SharedPreferencesGmPersistence(context: Context) : GmPersistence {
    private val preferences: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

    override fun loadAll(): Map<String, String> {
        val result = HashMap<String, String>()
        for((key, value) in preferences.all) {
            if(key.startsWith(KEY_PREFIX) && value is String) {
                result[key.removePrefix(KEY_PREFIX)] = value
            }
        }
        return result
    }

    override fun put(key: String, valueJson: String) {
        preferences.edit().putString(KEY_PREFIX + key, valueJson).apply()
    }

    override fun remove(key: String) {
        preferences.edit().remove(KEY_PREFIX + key).apply()
    }

    private companion object {
        const val PREFERENCES_NAME = "acas_pure_gm_values"
        const val KEY_PREFIX = "gm:v1:"
    }
}
