package com.messageredirect.app.receiver

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Telephony
import android.telephony.SubscriptionManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.messageredirect.app.data.RedirectPreferences
import com.messageredirect.app.logic.PhoneNumberMatcher
import com.messageredirect.app.logic.SmsForwarder

/**
 * Listens for incoming SMS broadcasts without interfering with any other app or message.
 */
class SmsRedirectReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val prefs = RedirectPreferences(context)
        val rule = prefs.loadRule()
        if (!rule.isEnabled || rule.sender.isBlank() || rule.receiver.isBlank()) return

        val hasSendPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.SEND_SMS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasSendPermission) {
            Log.w(TAG, "SEND_SMS permission is not granted.")
            return
        }

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) return

        val groupedBySender = linkedMapOf<String, StringBuilder>()
        for (sms in messages) {
            val sender = sms.displayOriginatingAddress ?: sms.originatingAddress ?: continue
            val bodyPart = sms.displayMessageBody ?: sms.messageBody ?: ""
            groupedBySender.getOrPut(sender) { StringBuilder() }.append(bodyPart)
        }

        val subscriptionId = extractSubscriptionId(intent)

        for ((sender, bodyBuilder) in groupedBySender) {
            if (!PhoneNumberMatcher.matches(sender, rule.sender)) continue

            Log.i(TAG, "SMS sender matched; forwarding.")
            SmsForwarder.forward(
                context = context,
                sender = sender,
                body = bodyBuilder.toString(),
                receiver = rule.receiver,
                includeSenderHeader = rule.includeSenderHeader,
                subscriptionId = subscriptionId
            )
        }
    }

    private fun extractSubscriptionId(intent: Intent): Int {
        val candidates = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX)
            }
            add("subscription")
            add("sub_id")
        }
        for (key in candidates) {
            val value = intent.getIntExtra(key, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
            if (value != SubscriptionManager.INVALID_SUBSCRIPTION_ID && value >= 0) {
                return value
            }
        }
        return SubscriptionManager.INVALID_SUBSCRIPTION_ID
    }

    companion object {
        private const val TAG = "MessageRedirect"
    }
}
