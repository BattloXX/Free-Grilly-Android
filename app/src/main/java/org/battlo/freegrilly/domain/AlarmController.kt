package org.battlo.freegrilly.domain

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import org.battlo.freegrilly.MainActivity
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.di.ApplicationScope
import org.battlo.freegrilly.receiver.AlarmMuteReceiver
import org.battlo.freegrilly.service.GrillyForegroundService
import javax.inject.Inject
import javax.inject.Singleton

class UnacknowledgedAlarm internal constructor(
    internal val reading: ProbeAlarmMonitor.Alarm,
    val timestampMs: Long,
) {
    val probeId: Int get() = reading.probe.id
    val probeName: String get() = reading.probe.name
    val reason: AlarmReason? get() = reading.reason
    val probe: Probe get() = reading.probe
}

@Singleton
class AlarmController @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
) {
    companion object {
        const val MONITOR_CHANNEL_ID = "grilly_monitor"
        const val CHANNEL_ID = "grilly_alarm_v2"
        private const val CONNECTION_CHANNEL_ID = "grilly_connection"
        private const val CONNECTION_NOTIFICATION_ID = 1
        private const val MONITORING_ENDED_NOTIFICATION_ID = 2
        private const val MUTE_FAILED_NOTIFICATION_ID = 3
        private const val PROBE_NOTIFICATION_TAG = "grilly_probe_alarm"
        private const val INSISTENT_DURATION_MS = 5 * 60_000L
        const val FOREGROUND_NOTIFICATION_ID = 1000
    }

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val monitor = ProbeAlarmMonitor()
    private val silenceJobs = mutableMapOf<Int, Job>()
    private val pending = MutableStateFlow<Map<Int, UnacknowledgedAlarm>>(emptyMap())
    val unacknowledged = pending.asStateFlow()

    init {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.alarm_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.alarm_channel_description)
            enableVibration(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build(),
            )
        }
        notificationManager.createNotificationChannel(channel)
        notificationManager.deleteNotificationChannel("grilly_alarm")
        notificationManager.createNotificationChannel(
            NotificationChannel(
                CONNECTION_CHANNEL_ID,
                context.getString(R.string.connection_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
        val monitorChannel = NotificationChannel(
            MONITOR_CHANNEL_ID,
            context.getString(R.string.monitor_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.monitor_channel_description)
            setSound(null, null)
            enableVibration(false)
        }
        notificationManager.createNotificationChannel(monitorChannel)
    }

    @Synchronized
    fun onReading(probes: List<Probe>, unit: String, demo: Boolean) {
        monitor.update(SystemClock.elapsedRealtime(), probes)
        val readings = monitor.unacknowledged
        val previous = pending.value
        val current = readings.mapValues { (id, reading) ->
            previous[id]?.takeIf { it.reading === reading }
                ?: UnacknowledgedAlarm(reading, System.currentTimeMillis())
        }
        pending.value = current
        (previous.keys - current.keys).forEach(::cancelProbeNotification)
        if (!demo) current.values.forEach { alarm ->
            if (previous[alarm.probeId] !== alarm) {
                cancelProbeNotification(alarm.probeId)
                showProbeNotification(alarm, unit, insistent = true)
                silenceJobs[alarm.probeId] = scope.launch {
                    delay(INSISTENT_DURATION_MS)
                    silence(alarm, unit)
                }
            }
        }
    }

    @Synchronized
    fun acknowledge(probeId: Int?) {
        val ids = pending.value.keys
        monitor.acknowledge(probeId)
        if (probeId == null) {
            pending.value = emptyMap()
            ids.forEach(::cancelProbeNotification)
        } else {
            pending.value = pending.value - probeId
            cancelProbeNotification(probeId)
        }
    }

    @Synchronized
    fun clearAll() {
        monitor.clearAll()
        acknowledge(null)
        notificationManager.cancel(MUTE_FAILED_NOTIFICATION_ID)
    }

    @Synchronized
    private fun silence(alarm: UnacknowledgedAlarm, unit: String) {
        if (pending.value[alarm.probeId] !== alarm) return
        silenceJobs.remove(alarm.probeId)
        notificationManager.cancel(PROBE_NOTIFICATION_TAG, alarm.probeId)
        showProbeNotification(alarm, unit, insistent = false)
    }

    private fun showProbeNotification(alarm: UnacknowledgedAlarm, unit: String, insistent: Boolean) {
        val probe = alarm.probe
        val pi = openApp(0)
        val muteIntent = Intent(context, AlarmMuteReceiver::class.java).apply {
            action = AlarmMuteReceiver.ACTION_MUTE_ALARM
            putExtra(AlarmMuteReceiver.EXTRA_PROBE_ID, probe.id)
        }
        val mutePi = PendingIntent.getBroadcast(
            context, probe.id, muteIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val reason = alarm.reason
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_thermometer)
            .setContentTitle(context.getString(probeAlarmTitle(reason), probe.name))
            .setContentText(context.probeAlarmText(probe, reason, unit))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setWhen(alarm.timestampMs)
            .setShowWhen(true)
            .setAutoCancel(false)
            .setOngoing(true)
            .setSilent(!insistent)
            .addAction(R.drawable.ic_thermometer, context.getString(R.string.alarm_action_acknowledge), mutePi)
            .addAction(R.drawable.ic_thermometer, context.getString(R.string.alarm_action_open), pi)
            .build()
        if (insistent) notification.flags = notification.flags or Notification.FLAG_INSISTENT
        notificationManager.notify(PROBE_NOTIFICATION_TAG, probe.id, notification)
    }

    private fun cancelProbeNotification(probeId: Int) {
        silenceJobs.remove(probeId)?.cancel()
        notificationManager.cancel(PROBE_NOTIFICATION_TAG, probeId)
    }

    fun showConnectionLost() {
        showNotice(
            CONNECTION_NOTIFICATION_ID, CONNECTION_CHANNEL_ID,
            R.string.connection_lost_title, R.string.connection_lost_text,
        )
    }

    fun clearConnectionLost() = notificationManager.cancel(CONNECTION_NOTIFICATION_ID)

    fun clearMonitoringNotices() {
        clearConnectionLost()
        notificationManager.cancel(MONITORING_ENDED_NOTIFICATION_ID)
    }

    fun showMonitoringEnded(disconnected: Boolean) {
        showNotice(
            MONITORING_ENDED_NOTIFICATION_ID,
            if (disconnected) CONNECTION_CHANNEL_ID else MONITOR_CHANNEL_ID,
            R.string.monitor_ended_title,
            if (disconnected) R.string.monitor_ended_disconnected else R.string.monitor_ended_no_probes,
        )
    }

    fun showMuteFailed() {
        showNotice(MUTE_FAILED_NOTIFICATION_ID, MONITOR_CHANNEL_ID, R.string.alarm_mute_failed)
    }

    private fun showNotice(id: Int, channel: String, title: Int, text: Int? = null) {
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_thermometer)
            .setContentTitle(context.getString(title))
            .setContentIntent(openApp(id))
            .setSilent(channel == MONITOR_CHANNEL_ID)
            .setAutoCancel(true)
        if (text != null) {
            val message = context.getString(text)
            notification.setContentText(message).setStyle(NotificationCompat.BigTextStyle().bigText(message))
        }
        notificationManager.notify(id, notification.build())
    }

    private fun openApp(requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context, requestCode, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    fun buildForegroundNotification(text: String? = null): Notification {
        val stopIntent = Intent(context, GrillyForegroundService::class.java).apply {
            action = GrillyForegroundService.ACTION_STOP
        }
        val stopPi = PendingIntent.getService(
            context, FOREGROUND_NOTIFICATION_ID, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, MONITOR_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_thermometer)
            .setContentTitle(context.getString(R.string.foreground_notification_title))
            .setContentText(text ?: context.getString(R.string.foreground_notification_text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp(FOREGROUND_NOTIFICATION_ID))
            .addAction(R.drawable.ic_thermometer, context.getString(R.string.monitor_action_stop), stopPi)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
    }
}

internal fun probeAlarmTitle(reason: AlarmReason?): Int = when (reason) {
    AlarmReason.READY -> R.string.alarm_notification_title
    AlarmReason.TOO_COLD -> R.string.alarm_notification_too_cold
    AlarmReason.TOO_HOT -> R.string.alarm_notification_too_hot
    AlarmReason.OUTSIDE_RANGE -> R.string.alarm_notification_outside_range
    null -> R.string.alarm_notification_generic
}

internal fun Context.probeAlarmText(probe: Probe, reason: AlarmReason?, unit: String): String? {
    if (reason == null) return null
    fun degrees(celsius: Float) = TempUtils.displayTemp(celsius, unit).roundToInt()
    val symbol = TempUtils.unitSymbol(unit)
    val target = degrees(probe.resolvedTargetTemperature)
    if (reason == AlarmReason.READY) {
        return getString(R.string.alarm_notification_text, probe.name, target, symbol)
    }
    val minimum = degrees(probe.resolvedMinimumTemperature)
    return probe.temperatureC?.let { current ->
        getString(R.string.alarm_notification_range_text, degrees(current), symbol, minimum, target)
    } ?: getString(R.string.alarm_notification_range_only, minimum, target, symbol)
}
