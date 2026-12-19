package com.messageredirect.app.logic

/**
 * Formats outgoing forwarded SMS body text cleanly.
 */
object SmsForwardFormatter {
    fun format(
        originalBody: String,
        originalSender: String,
        includeSenderHeader: Boolean
    ): String {
        val body = originalBody.trimEnd()
        if (!includeSenderHeader) return body
        val cleanSender = originalSender.trim().ifEmpty { "Unknown" }
        return "[From: $cleanSender]\n$body"
    }
}
