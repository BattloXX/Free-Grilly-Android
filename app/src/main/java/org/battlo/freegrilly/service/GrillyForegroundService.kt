package org.battlo.freegrilly.service

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.GrillyRepository
import org.battlo.freegrilly.data.GrillyUiState
import org.battlo.freegrilly.domain.AlarmController
import javax.inject.Inject

@AndroidEntryPoint
class GrillyForegroundService : Service() {

    companion object {
        const val ACTION_STOP = "org.battlo.freegrilly.STOP_MONITORING"
        private const val LOCK_TIMEOUT_MS = 24 * 60 * 60_000L
        private const val NOTIFICATION_INTERVAL_MS = 5_000L
    }

    @Inject lateinit var repository: GrillyRepository
    @Inject lateinit var alarmController: AlarmController
    @Inject lateinit var monitoringController: MonitoringController

    private var startReported = false
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var monitoringJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            monitoringJob?.cancel()
            alarmController.clearConnectionLost()
            alarmController.acknowledge(null)
            serviceScope.launch {
                monitoringController.stop()
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (monitoringJob != null) return START_NOT_STICKY
        try {
            val notification = alarmController.buildForegroundNotification()
            ServiceCompat.startForeground(
                this, AlarmController.FOREGROUND_NOTIFICATION_ID, notification,
                if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0,
            )
            acquireLocks()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("GrillyForegroundService", "Could not start foreground service", e)
            stopSelf()
            return START_NOT_STICKY
        }
        monitoringJob = serviceScope.launch {
            val started = monitoringController.onStarted()
            startReported = true
            if (!started || repository.isDemo.value) {
                stopSelf()
                return@launch
            }
            repository.startPolling()
            var autoStop = MonitorAutoStop.State(noProbesSince = SystemClock.elapsedRealtime())
            val connectionAlert = MonitorConnectionAlert()
            var text = getString(R.string.foreground_notification_text)
            var lastText = text
            var lastLocales = resources.configuration.locales
            var lastNotificationAt = SystemClock.elapsedRealtime()
            launch {
                repository.statusFlow.collect { state ->
                    val now = SystemClock.elapsedRealtime()
                    val connected = when (state) {
                        is GrillyUiState.Connected -> true
                        is GrillyUiState.Disconnected -> false
                        is GrillyUiState.Demo -> {
                            stopSelf()
                            return@collect
                        }
                        is GrillyUiState.Loading -> null
                    }
                    val status = (state as? GrillyUiState.Connected)?.status
                    val hasProbe = status?.probes?.any { it.connected } == true
                    val hasActiveTimer = status?.timerActive == true
                    if (connected != null) autoStop = MonitorAutoStop.update(autoStop, now, !connected, hasProbe || hasActiveTimer)
                    if (connectionAlert.onStatus(now, connected, hasProbe) == MonitorConnectionAlert.Change.HIDE) {
                        alarmController.clearConnectionLost()
                    }
                    text = when (state) {
                        is GrillyUiState.Connected -> MonitorNotificationText.format(
                            state.status.probes, state.status.temperatureUnit, getString(R.string.monitor_no_probes),
                        )
                        is GrillyUiState.Disconnected -> getString(R.string.monitor_disconnected)
                        is GrillyUiState.Loading -> getString(R.string.foreground_notification_text)
                        is GrillyUiState.Demo -> return@collect
                    }
                }
            }
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                if (repository.firmwareTransfer.value) {
                    autoStop = MonitorAutoStop.State()
                    connectionAlert.onStatus(now, true, false)
                    alarmController.clearConnectionLost()
                    delay(1_000)
                    continue
                }
                val stopReason = MonitorAutoStop.reason(autoStop, now)
                if (stopReason != null && repository.timers.value.running.isEmpty()) {
                    alarmController.clearConnectionLost()
                    alarmController.showMonitoringEnded(stopReason == MonitorAutoStop.Reason.DISCONNECTED)
                    monitoringController.stop()
                    break
                }
                if (connectionAlert.tick(now) == MonitorConnectionAlert.Change.SHOW) {
                    alarmController.showConnectionLost()
                }
                val locales = resources.configuration.locales
                if ((text != lastText || locales != lastLocales) && now - lastNotificationAt >= NOTIFICATION_INTERVAL_MS) {
                    val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    manager.notify(AlarmController.FOREGROUND_NOTIFICATION_ID, alarmController.buildForegroundNotification(text))
                    lastText = text
                    lastLocales = locales
                    lastNotificationAt = now
                }
                delay(1_000)
            }
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FreeGrilly:monitor").apply {
            acquire(LOCK_TIMEOUT_MS)
        }
        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        wifiLock = wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "FreeGrilly:monitor").apply {
            acquire()
        }
    }

    override fun onTimeout(startId: Int) {
        stopSelf()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        if (!startReported) monitoringController.onStartFailed()
        monitoringController.onDestroyed()
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
        runCatching { wifiLock?.let { if (it.isHeld) it.release() } }
        alarmController.clearConnectionLost()
        if (monitoringJob != null) repository.onBackgroundMonitoringStopped()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
