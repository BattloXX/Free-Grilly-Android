package org.battlo.freegrilly.domain

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlin.math.roundToInt
import org.battlo.freegrilly.MainActivity
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.receiver.AlarmMuteReceiver
import org.battlo.freegrilly.service.GrillyForegroundService
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AlarmController @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    companion object {
        const val MONITOR_CHANNEL_ID = "grilly_monitor"
        const val CHANNEL_ID = "grilly_alarm"
        const val NOTIFICATION_ID_BASE = 1001
        const val FOREGROUND_NOTIFICATION_ID = 1000
    }

    private val notificationManager =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val tracker = AlarmProbeTracker()

    init {
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.alarm_channel_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.alarm_channel_description)
            enableVibration(true)
        }
        notificationManager.createNotificationChannel(channel)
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

    /** Applies the firmware's alarm state; it never infers an alarm from temperatures locally. */
    fun onAlarmStateChanged(alarmSounding: Boolean, probes: List<Probe>, unit: String) {
        val probesById = probes.associateBy { it.id }
        val change = tracker.update(alarmSounding, probes.map { AlarmProbe(it.id, it.alarm) })
        change.stopped.forEach(::cancelProbeNotification)
        change.started.forEach { probeId -> probesById[probeId]?.let { showProbeNotification(it, unit) } }
    }

    /** Hides notifications after an explicit mute, retaining firmware state until it clears. */
    fun dismissNotifications(probeId: Int?) {
        if (probeId == null) tracker.activeIds.forEach(::cancelProbeNotification)
        else cancelProbeNotification(probeId)
    }

    private fun showProbeNotification(probe: Probe, unit: String) {
        val notificationId = notificationId(probe.id)
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            context, notificationId, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val muteIntent = Intent(context, AlarmMuteReceiver::class.java).apply {
            action = AlarmMuteReceiver.ACTION_MUTE_ALARM
            putExtra(AlarmMuteReceiver.EXTRA_PROBE_ID, probe.id)
        }
        val mutePi = PendingIntent.getBroadcast(
            context, notificationId, muteIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val reason = ProbeAlarm.reason(probe)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_thermometer)
            .setContentTitle(context.getString(probeAlarmTitle(reason), probe.name))
            .setContentText(context.probeAlarmText(probe, reason, unit))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .addAction(R.drawable.ic_thermometer, context.getString(R.string.alarm_action_mute), mutePi)
            .addAction(R.drawable.ic_thermometer, context.getString(R.string.alarm_action_open), pi)
            .setAutoCancel(true)
            .build()
        notificationManager.notify(notificationId, notification)
    }

    private fun cancelProbeNotification(probeId: Int) = notificationManager.cancel(notificationId(probeId))

    private fun notificationId(probeId: Int) = NOTIFICATION_ID_BASE + probeId

    fun buildForegroundNotification(text: String? = null): Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            context, FOREGROUND_NOTIFICATION_ID, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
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
            .setContentIntent(pi)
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
