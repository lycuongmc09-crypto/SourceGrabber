package com.sourcegrabber.app.data

import android.content.Context
import com.sourcegrabber.app.core.SourceRef
import com.sourcegrabber.app.core.SourceSnapshot

class SessionStore(context: Context) {
    private val prefs = try {
        context.applicationContext.getSharedPreferences("sourcegrabber_sessions", Context.MODE_PRIVATE)
    } catch (_: Exception) { null }

    fun save(ref: SourceRef, snapshot: SourceSnapshot) {
        try {
            val encoded = SessionCodec.encode(ref, snapshot)
            if (encoded.length > MAX_ENCODED_LENGTH) return
            prefs?.edit()?.putString(KEY_LAST_SESSION, encoded)?.apply()
        } catch (_: Exception) { }
    }

    fun load(): SavedSession? = try {
        val raw = prefs?.getString(KEY_LAST_SESSION, null) ?: return null
        SessionCodec.decode(raw)
    } catch (_: Exception) { null }

    fun clear() {
        try { prefs?.edit()?.remove(KEY_LAST_SESSION)?.apply() } catch (_: Exception) { }
    }

    companion object {
        private const val KEY_LAST_SESSION = "last_session"
        private const val MAX_ENCODED_LENGTH = 2_000_000
    }
}
