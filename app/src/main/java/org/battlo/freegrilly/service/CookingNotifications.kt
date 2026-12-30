package org.battlo.freegrilly.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.battlo.freegrilly.MainActivity
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.Capabilities
import org.battlo.freegrilly.data.device.model.DeviceTimer
import org.battlo.freegrilly.data.device.model.GrillState
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.di.ApplicationScope
import org.battlo.freegrilly.domain.AlarmController
import org.battlo.freegrilly.domain.CookingNoticeKind
import org.battlo.freegrilly.domain.CookingNoticeMonitor
import org.battlo.freegrilly.domain.StepAlertMonitor
import org.battlo.freegrilly.domain.TimerMonitor
import org.battlo.freegrilly.domain.TrackedTimer
import org.battlo.freegrilly.receiver.TimerAcknowledgeReceiver

data class TimerDisplay(
    val running: List<TrackedTimer> = emptyList(),
    val finished: List<TrackedTimer> = emptyList(),
    val occupiedSlots: Int = 0,
)

@Singleton
class CookingNotifications @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    // Ensure the existing alarm channel is created before posting a timer.
    @Suppress("UNUSED_PARAMETER") alarmController: AlarmController,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val timerTag = "grilly_timer_${UUID.randomUUID()}"
    private val timers = TimerMonitor()
    private var notices = CookingNoticeMonitor()
    private var steps = StepAlertMonitor()
    private var demo = false
    private var lastTimerReadingAt: Long? = null
    private val silenceJobs = mutableMapOf<Int, Job>()
    private val demoCompletions = mutableSetOf<Int>()
    private val mutableDisplay = MutableStateFlow(TimerDisplay())
    val display = mutableDisplay.asStateFlow()

    init {
        manager.createNotificationChannel(
            NotificationChannel(NOTICE_CHANNEL, context.getString(R.string.cooking_notices), NotificationManager.IMPORTANCE_DEFAULT),
        )
    }

    @Synchronized
    fun onReading(status: GrillState, flags: Set<String>, disabled: Set<CookingNoticeKind>) {
        val now = SystemClock.elapsedRealtime()
        if (Capabilities.TIMERS in flags) {
            lastTimerReadingAt = now
            timers.update(now, status.diagnostics.uptimeSeconds, status.timers)
            publishTimers()
        }
        if (demo) return
        if (Capabilities.STEPS in flags) {
            steps.update(status.probes).forEach { (probe, alert) ->
                showNotice(STEP_TAG, probe.id, context.getString(R.string.step_now, alert.action), probeName(probe))
            }
        }
        notices.update(now, status.copy(identity = status.identity.copy(capabilities = flags)))
            .filterNot { it.kind in disabled }
            .forEach { notice ->
                val title = if (notice.kind == CookingNoticeKind.BATTERY) {
                    context.getString(R.string.notice_battery_threshold, notice.batteryThreshold)
                } else context.getString(notice.kind.titleResource())
                showNotice(NOTICE_TAG + notice.kind.name, notice.probe?.id ?: 0, title, notice.probe?.let(::probeName))
            }
    }

    @Synchronized
    fun onTimerStarted(timer: DeviceTimer) {
        val now = SystemClock.elapsedRealtime()
        lastTimerReadingAt = now
        timers.started(now, timer)
        publishTimers()
    }

    @Synchronized
    fun updateTimers(status: GrillState) {
        val now = SystemClock.elapsedRealtime()
        lastTimerReadingAt = now
        timers.update(now, status.diagnostics.uptimeSeconds, status.timers)
        publishTimers()
    }

    @Synchronized
    fun tick() {
        val now = SystemClock.elapsedRealtime()
        val lastReadingAt = lastTimerReadingAt ?: return
        // While status readings are fresh, let the firmware confirm expiry or an external cancellation.
        if (now - lastReadingAt >= TIMER_STATUS_TIMEOUT_MS) {
            timers.tick(now)
            publishTimers()
        }
    }

    @Synchronized
    fun onTimerCancelled(token: Int) {
        timers.cancel(token)
        publishTimers()
    }

    @Synchronized
    fun acknowledge(token: Int, tag: String = timerTag) {
        if (tag == timerTag) {
            timers.acknowledge(token)
            silenceJobs.remove(token)?.cancel()
            demoCompletions.remove(token)
            publishTimers()
        }
        manager.cancel(tag, token)
    }

    @Synchronized
    fun selectDevice(deviceKey: String?, demo: Boolean) {
        demoCompletions.forEach(timers::acknowledge)
        demoCompletions.clear()
        timers.selectDevice(deviceKey)
        lastTimerReadingAt = SystemClock.elapsedRealtime()
        notices = CookingNoticeMonitor()
        steps = StepAlertMonitor()
        this.demo = demo
        publishTimers()
    }

    private fun publishTimers() {
        val previous = mutableDisplay.value
        val current = TimerDisplay(timers.running, timers.unacknowledged, timers.occupiedSlots)
        mutableDisplay.value = current
        val newCompletions = current.finished.filter { timer -> previous.finished.none { it.token == timer.token } }
        if (demo) {
            demoCompletions.addAll(newCompletions.map { it.token })
            return
        }
        newCompletions.forEach { timer ->
            val timestamp = System.currentTimeMillis()
            showTimer(timer, timestamp, insistent = true)
            silenceJobs[timer.token] = scope.launch {
                delay(5 * 60_000L)
                silenceTimer(timer, timestamp)
            }
        }
    }

    @Synchronized
    private fun silenceTimer(timer: TrackedTimer, timestamp: Long) {
        if (mutableDisplay.value.finished.none { it.token == timer.token }) return
        silenceJobs.remove(timer.token)
        manager.cancel(timerTag, timer.token)
        showTimer(timer, timestamp, insistent = false)
    }

    private fun showTimer(timer: TrackedTimer, timestamp: Long, insistent: Boolean) {
        val acknowledge = Intent(context, TimerAcknowledgeReceiver::class.java)
            .setAction(timerTag)
            .putExtra(TimerAcknowledgeReceiver.EXTRA_TAG, timerTag)
            .putExtra(TimerAcknowledgeReceiver.EXTRA_TOKEN, timer.token)
        val action = PendingIntent.getBroadcast(
            context, timer.token, acknowledge, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, AlarmController.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_thermometer)
            .setContentTitle(context.getString(R.string.timer_finished, timer.timer.name))
            .setContentIntent(openApp())
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(timestamp)
            .setShowWhen(true)
            .setOngoing(true)
            .setSilent(!insistent)
            .addAction(R.drawable.ic_thermometer, context.getString(R.string.alarm_action_acknowledge), action)
            .build()
        if (insistent) notification.flags = notification.flags or Notification.FLAG_INSISTENT
        post(timerTag, timer.token, notification)
    }

    private fun showNotice(tag: String, id: Int, title: String, text: String?) {
        val notification = NotificationCompat.Builder(context, NOTICE_CHANNEL)
            .setSmallIcon(R.drawable.ic_thermometer)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        post(tag, id, notification)
    }

    private fun post(tag: String, id: Int, notification: Notification) {
        try {
            manager.notify(tag, id, notification)
        } catch (e: SecurityException) {
            Log.w("CookingNotifications", "Notification permission is unavailable", e)
        }
    }

    private fun probeName(probe: Probe): String =
        probe.name.ifBlank { context.getString(R.string.probe_slot, probe.id) }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private companion object {
        const val TIMER_STATUS_TIMEOUT_MS = 8_000L
        const val NOTICE_CHANNEL = "grilly_cooking_notices"
        const val NOTICE_TAG = "grilly_cooking_notice_"
        const val STEP_TAG = "grilly_step_notice"
    }
}

fun CookingNoticeKind.titleResource(): Int = when (this) {
    CookingNoticeKind.ALMOST_READY -> R.string.notice_almost_ready
    CookingNoticeKind.STALLED -> R.string.notice_stalled
    CookingNoticeKind.LID_OPEN -> R.string.notice_lid_open
    CookingNoticeKind.BATTERY -> R.string.notice_battery
    CookingNoticeKind.AUTO_OFF -> R.string.notice_auto_off
    CookingNoticeKind.UNPLUGGED -> R.string.notice_unplugged
}
