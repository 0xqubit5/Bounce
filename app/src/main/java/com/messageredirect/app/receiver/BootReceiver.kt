package com.messageredirect.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.messageredirect.app.service.RedirectForegroundService

/**
 * Restarts the background monitor service after device reboot or app update when redirecting
 * is enabled.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            RedirectForegroundService.syncWithRule(context)
        }
    }
}
