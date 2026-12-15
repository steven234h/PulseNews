package com.pulse.news.data.scheduler

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.pulse.news.PulseNewsApplication

/**
 * Re-arms the next 09:00 / 12:00 / 19:00 WorkManager refresh after device reboot.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val app = context.applicationContext as? PulseNewsApplication ?: return
            app.container.hotNewsRefreshScheduler.scheduleNextSlot()
        }
    }
}
