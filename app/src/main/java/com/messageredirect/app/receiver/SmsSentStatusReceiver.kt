package com.messageredirect.app.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager
import com.messageredirect.app.R
import com.messageredirect.app.data.ForwardStatus
import com.messageredirect.app.data.RedirectPreferences
import com.messageredirect.app.util.NotificationHelper

/**
 * Receives delivery/send result callbacks from SmsManager so failures (no signal, invalid number,
 * carrier block) are reflected in the recent redirect log and notification.
 */
class SmsSentStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val logId = intent.getLongExtra(EXTRA_LOG_ID, -1L)
        if (logId == -1L) return

        val receiver = intent.getStringExtra(EXTRA_RECEIVER).orEmpty()
        val partIndex = intent.getIntExtra(EXTRA_PART_INDEX, 0)
        val carrierErrorCode = intent.getIntExtra("errorCode", -1)

        val baseReason = when (resultCode) {
            Activity.RESULT_OK -> null
            SmsManager.RESULT_ERROR_NO_SERVICE -> "No cellular service"
            SmsManager.RESULT_ERROR_NULL_PDU -> "Null PDU error"
            SmsManager.RESULT_ERROR_RADIO_OFF -> "Radio off / Airplane mode"
            SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "Carrier rejected or generic failure"
            SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> "SMS rate limit exceeded"
            SmsManager.RESULT_ERROR_SHORT_CODE_NOT_ALLOWED -> "Short code not allowed"
            else -> "Send failed (code $resultCode)"
        }

        val failureReason = baseReason?.let { reason ->
            if (carrierErrorCode != -1) "$reason (errorCode $carrierErrorCode)" else reason
        }

        if (failureReason != null) {
            val prefs = RedirectPreferences(context)
            val detail = if (partIndex > 0) "Part ${partIndex + 1}: $failureReason" else failureReason
            prefs.updateLogStatus(logId, ForwardStatus.FAILED, detail)
            NotificationHelper.showRedirectNotification(
                context = context,
                notificationId = (logId and 0x7FFFFFFF).toInt(),
                title = context.getString(R.string.notif_failed_title),
                text = context.getString(R.string.notif_failed_text, receiver, detail)
            )
        }
    }

    companion object {
        const val EXTRA_LOG_ID = "extra_log_id"
        const val EXTRA_RECEIVER = "extra_receiver"
        const val EXTRA_PART_INDEX = "extra_part_index"
    }
}
