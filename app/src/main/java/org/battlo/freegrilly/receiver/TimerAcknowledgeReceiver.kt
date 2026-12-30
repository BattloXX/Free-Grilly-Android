package org.battlo.freegrilly.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.battlo.freegrilly.service.CookingNotifications

@AndroidEntryPoint
class TimerAcknowledgeReceiver : BroadcastReceiver() {
    @Inject lateinit var notifications: CookingNotifications

    override fun onReceive(context: Context, intent: Intent) {
        val tag = intent.getStringExtra(EXTRA_TAG) ?: return
        val token = intent.getIntExtra(EXTRA_TOKEN, 0)
        if (token > 0) notifications.acknowledge(token, tag)
    }

    companion object {
        const val EXTRA_TAG = "timer_notification_tag"
        const val EXTRA_TOKEN = "timer_token"
    }
}
