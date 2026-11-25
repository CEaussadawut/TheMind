package com.themind.game.network

import android.util.Log

/** Logcat wrapper that stays silent in plain-JVM unit tests (where android.util.Log is a stub). */
internal object LanLog {
    private const val TAG = "MindLan"

    fun d(message: String) {
        runCatching { Log.d(TAG, message) }
    }

    fun w(message: String, error: Throwable? = null) {
        runCatching { Log.w(TAG, message, error) }
    }
}
