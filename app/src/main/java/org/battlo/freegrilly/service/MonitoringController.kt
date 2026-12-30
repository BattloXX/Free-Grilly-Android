package org.battlo.freegrilly.service

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.DeviceStore
import org.battlo.freegrilly.ui.UserMessages
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MonitoringController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val deviceStore: DeviceStore,
    private val userMessages: UserMessages,
) {
    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    val appVisible: Boolean
        get() = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    private val startGate = ServiceStartGate()
    private val transition = Mutex()
    private var starting = false
    private var reportInterruption = false

    /** Called after startForeground, before polling starts. */
    internal suspend fun onStarted(): Boolean = transition.withLock {
        starting = false
        if (!startGate.onStarted()) return@withLock false
        val recorded = try {
            deviceStore.markMonitoringRunning()
        } catch (e: IOException) {
            // Monitoring matters more than being able to report an interruption later.
            Log.w("MonitoringController", "Could not record monitoring start", e)
            true
        }
        if (!recorded) return@withLock false
        _isRunning.value = true
        if (reportInterruption) userMessages.show(R.string.monitor_interrupted)
        reportInterruption = false
        true
    }

    /** An older service may be destroyed while the next start is already pending. */
    internal fun onDestroyed() {
        _isRunning.value = false
    }

    /** The service was requested but never reported that it started. */
    internal fun onStartFailed() {
        starting = false
        reportInterruption = false
        startGate.onStartFailed()
    }

    suspend fun startOnAppOpen(allowFirstStart: Boolean) = transition.withLock {
        when (deviceStore.monitoringOnAppOpen(starting || isRunning.value, allowFirstStart)) {
            MonitoringOnOpen.NONE -> Unit
            MonitoringOnOpen.START -> requestStart(interrupted = false)
            MonitoringOnOpen.RESUME_INTERRUPTED -> requestStart(interrupted = true)
        }
    }

    suspend fun start() = transition.withLock { requestStart(interrupted = false) }

    private fun requestStart(interrupted: Boolean) {
        if (isRunning.value) return
        // Also withdraws a stop that is still waiting for the pending start.
        startGate.onStartRequested()
        if (starting) return
        starting = true
        reportInterruption = interrupted
        try {
            ContextCompat.startForegroundService(context, Intent(context, GrillyForegroundService::class.java))
        } catch (e: CancellationException) {
            onStartFailed()
            throw e
        } catch (e: Exception) {
            onStartFailed()
            Log.w("MonitoringController", "Could not start monitoring", e)
        }
    }

    suspend fun stop() = withContext(NonCancellable) {
        transition.withLock {
            reportInterruption = false
            val stopNow = startGate.stopNow()
            try {
                deviceStore.markMonitoringEnded()
            } catch (e: IOException) {
                Log.w("MonitoringController", "Could not record monitoring end", e)
            } finally {
                if (stopNow) {
                    _isRunning.value = false
                    context.stopService(Intent(context, GrillyForegroundService::class.java))
                }
            }
        }
    }
}
