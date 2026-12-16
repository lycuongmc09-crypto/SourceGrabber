package com.sourcegrabber.app.data

import android.content.Context
import org.json.JSONArray

/** Tiny SharedPreferences-backed store: URL history + optional GitHub token. Stays on-device. */
class PrefsStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("sourcegrabber", Context.MODE_PRIVATE)
    private val secureTokenStore = SecureTokenStore(context)

    fun loadHistory(): List<String> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addHistory(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        val next = (listOf(trimmed) + loadHistory().filter { it != trimmed }).take(MAX_HISTORY)
        prefs.edit().putString(KEY_HISTORY, JSONArray(next).toString()).apply()
    }

    fun removeHistory(url: String) {
        val next = loadHistory().filter { it != url }
        prefs.edit().putString(KEY_HISTORY, JSONArray(next).toString()).apply()
    }

    fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    fun loadToken(): String {
        secureTokenStore.loadToken()?.let { return it }
        val legacy = prefs.getString(KEY_TOKEN, null)?.trim().orEmpty()
        if (legacy.isEmpty()) return ""
        secureTokenStore.saveToken(legacy)
        prefs.edit().remove(KEY_TOKEN).apply()
        return legacy
    }

    fun saveToken(token: String) {
        val trimmed = token.trim()
        if (trimmed.isEmpty()) {
            secureTokenStore.clearToken()
        } else {
            secureTokenStore.saveToken(trimmed)
        }
        prefs.edit().remove(KEY_TOKEN).apply()
    }

    companion object {
        private const val KEY_HISTORY = "history_urls"
        private const val KEY_TOKEN = "github_token"
        private const val MAX_HISTORY = 20
    }
}
