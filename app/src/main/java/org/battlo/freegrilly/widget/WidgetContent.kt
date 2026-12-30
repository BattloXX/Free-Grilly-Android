package org.battlo.freegrilly.widget

import kotlinx.serialization.Serializable
import org.battlo.freegrilly.data.GrillyUiState
import org.battlo.freegrilly.data.device.model.GrillState
import org.battlo.freegrilly.domain.AlarmMode
import org.battlo.freegrilly.domain.ProbeAlarm
import org.battlo.freegrilly.domain.ProbeStatus
import org.battlo.freegrilly.domain.TempUtils
import org.battlo.freegrilly.domain.connectedProbes
import kotlin.math.roundToInt

internal const val WIDGET_DEMO_DEVICE = "demo"
internal const val WIDGET_FRESH_MS = 30_000L
internal const val WIDGET_UPDATE_MS = 15_000L
internal const val WIDGET_MAX_PROBES = 4

@Serializable
internal data class WidgetSnapshot(
    val deviceId: String,
    val readingAtMs: Long,
    val unit: String,
    val probes: List<WidgetProbe>,
)

@Serializable
internal data class WidgetProbe(
    val id: Int,
    val name: String,
    val temperatureC: Float?,
    val targetC: Float?,
    val minimumC: Float?,
    val status: ProbeStatus,
)

internal data class WidgetCache(val deviceId: String?, val lastReading: WidgetSnapshot? = null)

internal data class WidgetReading(val snapshot: WidgetSnapshot, val elapsedMs: Long) {
    fun isFresh(activeSinceMs: Long?, nowMs: Long): Boolean =
        activeSinceMs != null && elapsedMs >= activeSinceMs &&
            nowMs - elapsedMs in 0 until WIDGET_FRESH_MS
}

internal fun widgetReading(state: GrillyUiState, alarms: Set<Int>): WidgetReading? = when (state) {
    is GrillyUiState.Connected -> state.readingElapsedMs?.let {
        WidgetReading(widgetSnapshot(state.deviceUuid, state.status, state.readingAtMs, alarms), it)
    }
    is GrillyUiState.Demo -> state.status?.let { status ->
        state.readingElapsedMs?.let {
            WidgetReading(widgetSnapshot(WIDGET_DEMO_DEVICE, status, state.readingAtMs, alarms), it)
        }
    }
    is GrillyUiState.Disconnected, is GrillyUiState.Loading -> null
}

private fun widgetSnapshot(deviceId: String, state: GrillState, timeMs: Long, alarms: Set<Int>): WidgetSnapshot =
    WidgetSnapshot(
        deviceId, timeMs, state.temperatureUnit,
        connectedProbes(state.probes, alarms).take(WIDGET_MAX_PROBES).map { probe ->
            val clean = probe.copy(
                temperatureC = probe.temperatureC?.takeIf(Float::isFinite),
                targetTemperatureC = probe.targetTemperatureC?.takeIf(Float::isFinite),
                minimumTemperatureC = probe.minimumTemperatureC?.takeIf(Float::isFinite),
            )
            val mode = ProbeAlarm.mode(clean)
            WidgetProbe(
                clean.id, clean.name.trim().take(80), clean.temperatureC,
                clean.targetTemperatureC.takeUnless { mode == AlarmMode.OFF },
                clean.minimumTemperatureC.takeIf { mode == AlarmMode.RANGE },
                ProbeStatus.from(clean, clean.id in alarms),
            )
        },
    )

internal enum class WidgetStatus { NO_DEVICE, NO_CONNECTION, NO_PROBES, LIVE, STALE }

internal data class WidgetContent(
    val status: WidgetStatus,
    val demo: Boolean = false,
    val readingMinute: Long? = null,
    val unitSymbol: String = "",
    val rows: List<WidgetRow> = emptyList(),
) {
    fun withRowLimit(limit: Int): WidgetContent = copy(rows = rows.take(limit))
}

internal data class WidgetRow(
    val id: Int,
    val name: String,
    val temperature: Int?,
    val target: Int?,
    val minimum: Int?,
    val status: ProbeStatus,
)

internal fun widgetContent(
    cache: WidgetCache,
    reading: WidgetReading?,
    activeSinceMs: Long?,
    nowMs: Long,
): WidgetContent {
    val deviceId = cache.deviceId ?: return WidgetContent(WidgetStatus.NO_DEVICE)
    val demo = deviceId == WIDGET_DEMO_DEVICE
    val current = reading?.takeIf { it.snapshot.deviceId == deviceId && it.isFresh(activeSinceMs, nowMs) }
    val snapshot = current?.snapshot ?: cache.lastReading?.takeIf { it.deviceId == deviceId }
        ?: return WidgetContent(WidgetStatus.NO_CONNECTION, demo)
    val status = when {
        current == null -> WidgetStatus.STALE
        snapshot.probes.isEmpty() -> WidgetStatus.NO_PROBES
        else -> WidgetStatus.LIVE
    }
    fun display(celsius: Float?): Int? = celsius?.let {
        TempUtils.displayTemp(it, snapshot.unit).takeIf(Float::isFinite)?.roundToInt()
    }
    return WidgetContent(
        status, demo, snapshot.readingAtMs.takeIf { it > 0 }?.div(60_000),
        TempUtils.unitSymbol(snapshot.unit),
        snapshot.probes.map {
            WidgetRow(
                it.id, it.name, display(it.temperatureC), display(it.targetC), display(it.minimumC),
                if (current == null) ProbeStatus.OFFLINE else it.status,
            )
        },
    )
}

internal fun widgetRowLimit(heightDp: Int): Int =
    ((heightDp - 60) / 40).coerceIn(1, WIDGET_MAX_PROBES)

internal class WidgetUpdateThrottle {
    private var lastContent: WidgetContent? = null
    private var lastUpdateMs = 0L

    fun waitMillis(content: WidgetContent, nowMs: Long): Long? = when {
        content == lastContent -> null
        // A new widget starts without a reading and should not wait to show the first one.
        lastContent == null || lastContent?.status == WidgetStatus.NO_CONNECTION -> 0L
        else -> (WIDGET_UPDATE_MS - (nowMs - lastUpdateMs)).coerceAtLeast(0)
    }

    fun record(content: WidgetContent, nowMs: Long) {
        lastContent = content
        lastUpdateMs = nowMs
    }
}
