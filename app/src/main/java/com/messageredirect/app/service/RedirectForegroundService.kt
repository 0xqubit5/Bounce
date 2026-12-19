package com.messageredirect.app.service

import android.Manifest
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Telephony
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.messageredirect.app.MainActivity
import com.messageredirect.app.R
import com.messageredirect.app.data.RedirectPreferences
import com.messageredirect.app.receiver.SmsRedirectReceiver
import com.messageredirect.app.util.NotificationHelper

/**
 * Persistent foreground service that keeps SMS monitoring active in the background even when
 * the user closes the app from Recents or the phone uses aggressive battery management.
 *
 * Duplicate delivery between this runtime receiver and the manifest receiver is prevented by
 * the short-window deduplication guard in SmsForwarder.
 */
class RedirectForegroundService : Service() {

    private var runtimeReceiver: SmsRedirectReceiver? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannel(this)
        registerRuntimeSmsReceiver()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val prefs = RedirectPreferences(this)

        if (intent?.action == ACTION_PAUSE) {
            prefs.setEnabled(false)
            stopSelfSafely()
            return START_NOT_STICKY
        }

        val rule = prefs.loadRule()
        val hasSmsPermissions = hasRequiredSmsPermissions(this)
        if (!rule.isEnabled || rule.sender.isBlank() || rule.receiver.isBlank() || !hasSmsPermissions) {
            stopSelfSafely()
            return START_NOT_STICKY
        }

        val notification = buildMonitorNotification(rule.sender, rule.receiver)
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }

        runCatching {
            ServiceCompat.startForeground(
                this,
                NotificationHelper.MONITOR_NOTIFICATION_ID,
                notification,
                serviceType
            )
        }.onFailure { error ->
            Log.w(TAG, "Unable to enter foreground: ${error.localizedMessage}")
            stopSelf()
            return START_NOT_STICKY
        }

        registerRuntimeSmsReceiver()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val prefs = RedirectPreferences(this)
        val rule = prefs.loadRule()
        if (rule.isEnabled && rule.sender.isNotBlank() && rule.receiver.isNotBlank() &&
            hasRequiredSmsPermissions(this)
        ) {
            startOrUpdate(applicationContext)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        unregisterRuntimeSmsReceiver()
        super.onDestroy()
    }

    private fun registerRuntimeSmsReceiver() {
        if (runtimeReceiver != null) return
        val receiver = SmsRedirectReceiver()
        val filter = IntentFilter(Telephony.Sms.Intents.SMS_RECEIVED_ACTION).apply {
            priority = 999
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                receiver,
                filter,
                Manifest.permission.BROADCAST_SMS,
                null,
                ContextCompat.RECEIVER_EXPORTED
            )
            runtimeReceiver = receiver
            Log.d(TAG, "Runtime SMS receiver registered.")
        }.onFailure { error ->
            Log.w(TAG, "Failed to register runtime SMS receiver: ${error.localizedMessage}")
        }
    }

    private fun unregisterRuntimeSmsReceiver() {
        val receiver = runtimeReceiver ?: return
        runCatching { unregisterReceiver(receiver) }
        runtimeReceiver = null
    }

    private fun buildMonitorNotification(sender: String, receiver: String) =
        NotificationCompat.Builder(this, NotificationHelper.MONITOR_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.monitor_notif_title))
            .setContentText(getString(R.string.monitor_notif_text, sender, receiver))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .addAction(
                0,
                getString(R.string.monitor_action_pause),
                PendingIntent.getService(
                    this,
                    1,
                    Intent(this, RedirectForegroundService::class.java).apply {
                        action = ACTION_PAUSE
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

    private fun stopSelfSafely() {
        runCatching {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    companion object {
        private const val TAG = "MessageRedirect"
        private const val ACTION_PAUSE = "com.messageredirect.app.ACTION_PAUSE_MONITOR"

        fun hasRequiredSmsPermissions(context: Context): Boolean {
            val receiveGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECEIVE_SMS
            ) == PackageManager.PERMISSION_GRANTED
            val sendGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.SEND_SMS
            ) == PackageManager.PERMISSION_GRANTED
            return receiveGranted && sendGranted
        }

        fun syncWithRule(context: Context) {
            val rule = RedirectPreferences(context).loadRule()
            if (rule.isEnabled && rule.sender.isNotBlank() && rule.receiver.isNotBlank() &&
                hasRequiredSmsPermissions(context)
            ) {
                startOrUpdate(context)
            } else {
                stop(context)
            }
        }

        fun startOrUpdate(context: Context) {
            val intent = Intent(context.applicationContext, RedirectForegroundService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context.applicationContext, intent)
            }.onFailure { error ->
                Log.w(TAG, "Background service start deferred: ${error.localizedMessage}")
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context.applicationContext, RedirectForegroundService::class.java)
            runCatching {
                context.applicationContext.stopService(intent)
            }
        }
    }
}
