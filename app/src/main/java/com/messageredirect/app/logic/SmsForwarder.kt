package com.messageredirect.app.logic

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import com.messageredirect.app.R
import com.messageredirect.app.data.ForwardLogEntry
import com.messageredirect.app.data.ForwardStatus
import com.messageredirect.app.data.RedirectPreferences
import com.messageredirect.app.receiver.SmsSentStatusReceiver
import com.messageredirect.app.util.NotificationHelper

/**
 * Handles forwarding a matched incoming SMS message using the modern Android SmsManager API.
 */
object SmsForwarder {

    private val dedupLock = Any()

    fun forward(
        context: Context,
        sender: String,
        body: String,
        receiver: String,
        includeSenderHeader: Boolean,
        subscriptionId: Int
    ) {
        val prefs = RedirectPreferences(context)
        val destination = PhoneNumberMatcher.normalizePhoneNumber(receiver)
        val logId = System.currentTimeMillis()
        val preview = body.trim().replace('\n', ' ').take(90)

        val senderKey = PhoneNumberMatcher.canonicalSenderKey(sender)
        val signature = "$senderKey|${body.trim()}"
        val isDuplicate = synchronized(dedupLock) {
            prefs.shouldSkipDuplicate(signature, logId)
        }
        if (isDuplicate) {
            return
        }

        if (!PhoneNumberMatcher.isValidPhoneNumber(destination)) {
            prefs.appendLog(
                ForwardLogEntry(
                    id = logId,
                    sender = sender,
                    receiver = receiver,
                    preview = preview,
                    timestampMillis = logId,
                    status = ForwardStatus.FAILED,
                    detail = "Invalid receiver number"
                )
            )
            return
        }

        if (PhoneNumberMatcher.wouldLoop(sender, destination)) {
            prefs.appendLog(
                ForwardLogEntry(
                    id = logId,
                    sender = sender,
                    receiver = destination,
                    preview = preview,
                    timestampMillis = logId,
                    status = ForwardStatus.SKIPPED_LOOP,
                    detail = "Skipped to avoid redirect loop"
                )
            )
            NotificationHelper.showRedirectNotification(
                context = context,
                notificationId = (logId and 0x7FFFFFFF).toInt(),
                title = context.getString(R.string.notif_skipped_title),
                text = context.getString(R.string.notif_loop_text, sender)
            )
            return
        }

        val messageText = SmsForwardFormatter.format(
            originalBody = body,
            originalSender = sender,
            includeSenderHeader = includeSenderHeader
        )

        val smsManager = resolveSmsManager(context, subscriptionId)
        if (smsManager == null) {
            val reason = "SMS service unavailable on this device"
            prefs.appendLog(
                ForwardLogEntry(
                    id = logId,
                    sender = sender,
                    receiver = destination,
                    preview = preview,
                    timestampMillis = logId,
                    status = ForwardStatus.FAILED,
                    detail = reason
                )
            )
            NotificationHelper.showRedirectNotification(
                context = context,
                notificationId = (logId and 0x7FFFFFFF).toInt(),
                title = context.getString(R.string.notif_failed_title),
                text = context.getString(R.string.notif_failed_text, destination, reason)
            )
            return
        }
        val parts = smsManager.divideMessage(messageText)

        // Store pending log first so SmsSentStatusReceiver can update it if sending fails.
        prefs.appendLog(
            ForwardLogEntry(
                id = logId,
                sender = sender,
                receiver = destination,
                preview = preview,
                timestampMillis = logId,
                status = ForwardStatus.SENT,
                detail = if (parts.size > 1) "${parts.size} parts" else "Dispatched"
            )
        )

        runCatching {
            val sentIntents = ArrayList<PendingIntent>(parts.size)
            for (index in parts.indices) {
                val callbackIntent = Intent(context, SmsSentStatusReceiver::class.java).apply {
                    putExtra(SmsSentStatusReceiver.EXTRA_LOG_ID, logId)
                    putExtra(SmsSentStatusReceiver.EXTRA_RECEIVER, destination)
                    putExtra(SmsSentStatusReceiver.EXTRA_PART_INDEX, index)
                }
                val requestCode = ((logId + index) and 0x7FFFFFFF).toInt()
                sentIntents.add(
                    PendingIntent.getBroadcast(
                        context,
                        requestCode,
                        callbackIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
            }

            if (parts.size == 1) {
                smsManager.sendTextMessage(destination, null, parts[0], sentIntents[0], null)
            } else {
                smsManager.sendMultipartTextMessage(destination, null, parts, sentIntents, null)
            }
        }.onSuccess {
            NotificationHelper.showRedirectNotification(
                context = context,
                notificationId = (logId and 0x7FFFFFFF).toInt(),
                title = context.getString(R.string.notif_forwarded_title),
                text = context.getString(R.string.notif_forwarded_text, sender, destination)
            )
        }.onFailure { error ->
            val reason = error.localizedMessage ?: error.javaClass.simpleName
            prefs.updateLogStatus(logId, ForwardStatus.FAILED, reason)
            NotificationHelper.showRedirectNotification(
                context = context,
                notificationId = (logId and 0x7FFFFFFF).toInt(),
                title = context.getString(R.string.notif_failed_title),
                text = context.getString(R.string.notif_failed_text, destination, reason)
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveSmsManager(context: Context, incomingSubscriptionId: Int): SmsManager? {
        val baseManager: SmsManager? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            SmsManager.getDefault()
        }

        if (baseManager == null) return null

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Prefer the device's default outbound SMS SIM so dual-SIM phones that receive alerts
            // on a secondary/no-SMS-pack SIM still forward reliably through the primary SMS SIM.
            val defaultSmsSubId = runCatching {
                SmsManager.getDefaultSmsSubscriptionId()
            }.getOrDefault(SubscriptionManager.INVALID_SUBSCRIPTION_ID)

            val preferredSubId = when {
                defaultSmsSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID -> defaultSmsSubId
                incomingSubscriptionId != SubscriptionManager.INVALID_SUBSCRIPTION_ID -> incomingSubscriptionId
                else -> SubscriptionManager.INVALID_SUBSCRIPTION_ID
            }

            if (preferredSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                val subManager = runCatching {
                    baseManager.createForSubscriptionId(preferredSubId)
                }.getOrNull()
                if (subManager != null) return subManager
            }
        }

        return baseManager
    }
}
