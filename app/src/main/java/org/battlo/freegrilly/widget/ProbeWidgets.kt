package org.battlo.freegrilly.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.DeviceStore
import org.battlo.freegrilly.data.GrillyRepository
import org.battlo.freegrilly.di.ApplicationScope
import org.battlo.freegrilly.domain.AlarmController
import org.battlo.freegrilly.service.MonitoringController
import org.battlo.freegrilly.ui.UserMessages
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class ProbeWidgets @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val deviceStore: DeviceStore,
    private val repository: Lazy<GrillyRepository>,
    private val alarms: Lazy<AlarmController>,
    private val monitoring: MonitoringController,
    private val messages: UserMessages,
) {
    private val manager get() = AppWidgetManager.getInstance(context)
    private val component = ComponentName(context, ProbeWidgetProvider::class.java)
    private val lifecycle get() = ProcessLifecycleOwner.get().lifecycle
    private val renderer = WidgetViews(context)
    private var observer: Job? = null
    private var latest: Input? = null
    private var saveFailed = false

    private data class Input(
        val cache: WidgetCache,
        val reading: WidgetReading?,
        val activeSinceMs: Long?,
        val lastMeasured: WidgetSnapshot? = null,
    )

    // Called on the main thread. A cold widget update never starts a connection or a service.
    fun start() {
        if (observer?.isActive == true || manager.getAppWidgetIds(component).isEmpty()) return
        observer = scope.launch(Dispatchers.Main.immediate) {
            val changed = Channel<Unit>(Channel.CONFLATED)
            val throttle = WidgetUpdateThrottle()
            val activeSince = combine(lifecycle.currentStateFlow, monitoring.isRunning) { lifecycleState, running ->
                lifecycleState.isAtLeast(Lifecycle.State.STARTED) || running
            }.distinctUntilChanged().map { active -> SystemClock.elapsedRealtime().takeIf { active } }

            launch {
                combine(
                    deviceStore.widgetCache,
                    repository.get().statusFlow,
                    alarms.get().unacknowledged,
                    activeSince,
                ) { cache, status, pending, since ->
                    Input(cache, widgetReading(status, pending.keys), since)
                }.collectLatest { input ->
                    val now = SystemClock.elapsedRealtime()
                    val lastMeasured = input.reading?.takeIf {
                        it.snapshot.deviceId == input.cache.deviceId && it.isFresh(activeSince(input), now)
                    }?.snapshot ?: latest?.lastMeasured?.takeIf { it.deviceId == input.cache.deviceId }
                    latest = input.copy(lastMeasured = lastMeasured)
                    changed.trySend(Unit)
                    if (input.reading?.isFresh(input.activeSinceMs, now) == true) {
                        delay(input.reading.elapsedMs + WIDGET_FRESH_MS - now)
                        changed.trySend(Unit)
                    }
                }
            }

            for (event in changed) {
                while (true) {
                    val input = latest ?: break
                    val now = SystemClock.elapsedRealtime()
                    val content = content(input.cache, input, now)
                    val wait = throttle.waitMillis(content, now) ?: break
                    if (wait > 0) {
                        delay(wait)
                        continue
                    }
                    val ids = manager.getAppWidgetIds(component)
                    if (ids.isEmpty()) break
                    renderer.update(manager, ids, content)
                    throttle.record(content, now)
                    input.lastMeasured?.takeIf { it != input.cache.lastReading }?.let { save(it) }
                    break
                }
            }
        }
    }

    private fun activeSince(input: Input?): Long? =
        input?.activeSinceMs?.takeIf { monitoring.appVisible || monitoring.isRunning.value }

    private fun content(cache: WidgetCache, input: Input?, now: Long): WidgetContent {
        val lastMeasured = input?.lastMeasured?.takeIf { it.deviceId == cache.deviceId }
        val fallback = lastMeasured?.let { cache.copy(lastReading = it) } ?: cache
        return widgetContent(fallback, input?.reading, activeSince(input), now)
    }

    private suspend fun save(snapshot: WidgetSnapshot) {
        try {
            deviceStore.saveWidgetReading(snapshot)
            saveFailed = false
        } catch (e: IOException) {
            Log.w("ProbeWidgets", "Could not save widget reading", e)
            if (!saveFailed) messages.show(R.string.widget_save_failed)
            saveFailed = true
        }
    }

    suspend fun refresh(ids: IntArray, force: Boolean = false) {
        val cache = deviceStore.widgetCache.first()
        renderer.update(manager, ids, content(cache, latest, SystemClock.elapsedRealtime()), force)
    }

    fun configurationChanged() {
        val ids = manager.getAppWidgetIds(component)
        if (ids.isNotEmpty()) scope.launch(Dispatchers.Main.immediate) { refresh(ids, force = true) }
    }

    fun forget(ids: IntArray) = renderer.forget(ids)

    fun stop() {
        observer?.cancel()
        observer = null
        latest = null
    }
}
