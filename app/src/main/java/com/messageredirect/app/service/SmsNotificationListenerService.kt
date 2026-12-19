package com.messageredirect.app.service

import android.Manifest
import android.app.Notification
import android.app.Person
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.messageredirect.app.data.RedirectPreferences
import com.messageredirect.app.logic.ContactMatcher
import com.messageredirect.app.logic.SmsForwarder

/**
 * Zero-interference listener that reads notifications only from SMS/Messages apps
 * (Google Messages, Samsung Messages, Truecaller, default SMS app) without canceling
 * or modifying any notification.
 */
class SmsNotificationListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName == packageName || sbn.isOngoing) return

        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if (!isMessagingPackage(sbn.packageName)) return

        val rule = RedirectPreferences(this).loadRule()
        if (!rule.isEnabled || rule.sender.isBlank() || rule.receiver.isBlank()) return

        val hasSendPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasSendPermission) return

        val extras = notification.extras ?: return
        val (sender, body, personUri) = extractLatestMessage(extras) ?: return
        if (sender.isBlank() || body.isBlank()) return
        if (body.equals("Sensitive notification content hidden", ignoreCase = true)) {
            Log.w(TAG, "Android hid a sensitive OTP notification from ${sbn.packageName}.")
            return
        }

        val matchedCanonicalSender = ContactMatcher.matchAndResolveSender(
            context = this,
            notificationSender = sender,
            personUri = personUri,
            configuredSender = rule.sender
        ) ?: return

        Log.i(TAG, "Notification matched (${sbn.packageName}); forwarding.")
        SmsForwarder.forward(
            context = this,
            sender = matchedCanonicalSender,
            body = body,
            receiver = rule.receiver,
            includeSenderHeader = rule.includeSenderHeader,
            subscriptionId = SubscriptionManager.INVALID_SUBSCRIPTION_ID
        )
    }

    private fun isMessagingPackage(pkg: String): Boolean {
        if (pkg in KNOWN_MESSAGING_PACKAGES) return true
        val defaultSmsPkg = runCatching { Telephony.Sms.getDefaultSmsPackage(this) }.getOrNull()
        if (!defaultSmsPkg.isNullOrBlank() && pkg == defaultSmsPkg) return true
        val lower = pkg.lowercase()
        return lower.contains(".messaging") || lower.contains(".mms") || lower.endsWith(".sms")
    }

    private data class ExtractedMessage(
        val sender: String,
        val body: String,
        val personUri: String?
    )

    @Suppress("DEPRECATION")
    private fun extractLatestMessage(extras: Bundle): ExtractedMessage? {
        val rawMessages = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (!rawMessages.isNullOrEmpty()) {
            val latest = rawMessages.lastOrNull() as? Bundle
            if (latest != null) {
                val msgText = latest.getCharSequence("text")?.toString().orEmpty().trim()
                val person = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    latest.getParcelable<Person>("sender_person")
                } else {
                    null
                }
                val msgSender = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    person?.name?.toString() ?: latest.getCharSequence("sender")?.toString()
                } else {
                    latest.getCharSequence("sender")?.toString()
                }).orEmpty().trim()

                val personUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    person?.uri?.toString()
                } else {
                    null
                }

                val resolvedSender = msgSender.ifBlank {
                    extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
                }
                if (resolvedSender.isNotBlank() && msgText.isNotBlank()) {
                    return ExtractedMessage(resolvedSender, msgText, personUri)
                }
            }
        }

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty().trim()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().trim()
        val body = bigText.ifBlank { text }

        return if (title.isNotBlank() && body.isNotBlank()) {
            ExtractedMessage(title, body, null)
        } else {
            null
        }
    }

    companion object {
        private const val TAG = "MessageRedirect"

        private val KNOWN_MESSAGING_PACKAGES = setOf(
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.truecaller",
            "com.android.mms",
            "com.oneplus.mms",
            "com.coloros.mms",
            "com.vivo.message",
            "com.motorola.messaging",
            "com.asus.message",
            "com.miui.sms"
        )
    }
}
