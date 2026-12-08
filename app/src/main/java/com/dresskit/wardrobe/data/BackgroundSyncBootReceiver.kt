package com.dresskit.wardrobe.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Re-registers background WorkManager notification & wishlist price checks after device reboot
 * or app update so notifications continue arriving even before the user reopens the app.
 */
class BackgroundSyncBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action !in SUPPORTED_ACTIONS) return
        val appCtx = context.applicationContext
        runCatching { SocialNotificationService.schedulePeriodicChecks(appCtx, forceUpdate = true) }
        runCatching { PriceTrackerService.schedulePeriodicPriceCheck(appCtx, forceUpdate = true) }
    }

    companion object {
        private val SUPPORTED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON"
        )
    }
}
