package com.messageredirect.app.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class RedirectRule(
    val sender: String = "",
    val receiver: String = "",
    val isEnabled: Boolean = false,
    val includeSenderHeader: Boolean = true
)

enum class ForwardStatus {
    SENT,
    FAILED,
    SKIPPED_LOOP
}

data class ForwardLogEntry(
    val id: Long,
    val sender: String,
    val receiver: String,
    val preview: String,
    val timestampMillis: Long,
    val status: ForwardStatus,
    val detail: String = ""
)

/**
 * Synchronous SharedPreferences-backed store so BroadcastReceiver reads rule state immediately
 * on cold process wake without coroutine race conditions.
 *
 * Only stores the user's rule and logs of matching redirected messages.
 * Non-matching SMS messages are never recorded.
 */
class RedirectPreferences(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadRule(): RedirectRule {
        return RedirectRule(
            sender = prefs.getString(KEY_SENDER, "").orEmpty(),
            receiver = prefs.getString(KEY_RECEIVER, "").orEmpty(),
            isEnabled = prefs.getBoolean(KEY_ENABLED, false),
            includeSenderHeader = prefs.getBoolean(KEY_INCLUDE_HEADER, true)
        )
    }

    fun saveRule(rule: RedirectRule) {
        prefs.edit()
            .putString(KEY_SENDER, rule.sender.trim())
            .putString(KEY_RECEIVER, rule.receiver.trim())
            .putBoolean(KEY_ENABLED, rule.isEnabled)
            .putBoolean(KEY_INCLUDE_HEADER, rule.includeSenderHeader)
            .apply()
    }

    fun setEnabled(enabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_ENABLED, enabled)
            .apply()
    }

    fun setIncludeSenderHeader(include: Boolean) {
        prefs.edit()
            .putBoolean(KEY_INCLUDE_HEADER, include)
            .apply()
    }

    fun loadLogs(): List<ForwardLogEntry> {
        val raw = prefs.getString(KEY_LOGS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val statusName = obj.optString("status", ForwardStatus.SENT.name)
                    val status = runCatching { ForwardStatus.valueOf(statusName) }
                        .getOrDefault(ForwardStatus.SENT)
                    add(
                        ForwardLogEntry(
                            id = obj.optLong("id", i.toLong()),
                            sender = obj.optString("sender"),
                            receiver = obj.optString("receiver"),
                            preview = obj.optString("preview"),
                            timestampMillis = obj.optLong("timestamp"),
                            status = status,
                            detail = obj.optString("detail")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun appendLog(entry: ForwardLogEntry) {
        val updated = (listOf(entry) + loadLogs()).take(MAX_LOG_ENTRIES)
        saveLogs(updated)
    }

    fun updateLogStatus(id: Long, status: ForwardStatus, detail: String = "") {
        val updated = loadLogs().map { entry ->
            if (entry.id == id) entry.copy(status = status, detail = detail) else entry
        }
        saveLogs(updated)
    }

    fun clearLogs() {
        prefs.edit().remove(KEY_LOGS).apply()
    }

    /**
     * Checks and records a recent message signature so the same SMS is never forwarded twice
     * when both the foreground-service runtime receiver and manifest receiver are active.
     */
    fun shouldSkipDuplicate(signature: String, nowMillis: Long, windowMillis: Long = 15_000L): Boolean {
        val lastSig = prefs.getString(KEY_LAST_DEDUP_SIG, null)
        val lastTime = prefs.getLong(KEY_LAST_DEDUP_TIME, 0L)
        if (lastSig == signature && (nowMillis - lastTime) in 0..windowMillis) {
            return true
        }
        prefs.edit()
            .putString(KEY_LAST_DEDUP_SIG, signature)
            .putLong(KEY_LAST_DEDUP_TIME, nowMillis)
            .commit()
        return false
    }

    private fun saveLogs(logs: List<ForwardLogEntry>) {
        val array = JSONArray()
        for (entry in logs) {
            val obj = JSONObject()
                .put("id", entry.id)
                .put("sender", entry.sender)
                .put("receiver", entry.receiver)
                .put("preview", entry.preview)
                .put("timestamp", entry.timestampMillis)
                .put("status", entry.status.name)
                .put("detail", entry.detail)
            array.put(obj)
        }
        prefs.edit().putString(KEY_LOGS, array.toString()).apply()
    }

    companion object {
        const val PREFS_NAME = "message_redirect_prefs"
        const val KEY_SENDER = "sender_number"
        const val KEY_RECEIVER = "receiver_number"
        const val KEY_ENABLED = "redirect_enabled"
        const val KEY_INCLUDE_HEADER = "include_sender_header"
        const val KEY_LOGS = "redirect_logs"
        private const val KEY_LAST_DEDUP_SIG = "last_dedup_sig"
        private const val KEY_LAST_DEDUP_TIME = "last_dedup_time"
        private const val MAX_LOG_ENTRIES = 20
    }
}
