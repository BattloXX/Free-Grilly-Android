package org.battlo.freegrilly

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.battlo.freegrilly.data.GrillyUiState
import org.battlo.freegrilly.data.device.model.GrillState
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.domain.ProbeStatus
import org.battlo.freegrilly.widget.WIDGET_DEMO_DEVICE
import org.battlo.freegrilly.widget.WidgetCache
import org.battlo.freegrilly.widget.WidgetReading
import org.battlo.freegrilly.widget.WidgetSnapshot
import org.battlo.freegrilly.widget.WidgetStatus
import org.battlo.freegrilly.widget.WidgetUpdateThrottle
import org.battlo.freegrilly.widget.widgetContent
import org.battlo.freegrilly.widget.widgetReading
import org.battlo.freegrilly.widget.widgetRowLimit
import org.junit.Assert.*
import org.junit.Test

class WidgetContentTest {
    private val cache = WidgetCache("grill")
    private val elapsedMs = 10_000L
    private val wallMs = 120_000L
    private val probe = Probe(
        id = 1, name = "Steak", connected = true, temperatureC = 58f, targetTemperatureC = 62f,
    )

    @Test
    fun connectedProbesAreLimitedAndAlarmsComeFirst() {
        val probes = (1..6).map { probe.copy(id = it) } + probe.copy(id = 0, connected = false)
        val reading = reading(probes, alarms = setOf(6))
        val content = widgetContent(cache, reading, 0, elapsedMs)

        assertEquals(listOf(6, 1, 2, 3), content.rows.map { it.id })
        assertEquals(
            listOf(ProbeStatus.ALARM, ProbeStatus.ALMOST, ProbeStatus.ALMOST, ProbeStatus.ALMOST),
            content.rows.map { it.status },
        )
        assertEquals("Steak", content.rows.first().name)
        assertEquals(2L, content.readingMinute)
        assertEquals(1, content.withRowLimit(widgetRowLimit(100)).rows.size)
        assertEquals(4, content.withRowLimit(widgetRowLimit(220)).rows.size)
    }

    @Test
    fun temperaturesStayCelsiusInCacheAndDisplayInDeviceUnit() {
        val reading = reading(listOf(probe.copy(minimumTemperatureC = 55f)), unit = "fahrenheit")
        val content = widgetContent(cache, reading, 0, elapsedMs)
        val row = content.rows.single()

        assertEquals(58f, reading.snapshot.probes.single().temperatureC)
        assertEquals("F", content.unitSymbol)
        assertEquals(136, row.temperature)
        assertEquals(144, row.target)
        assertEquals(131, row.minimum)
        assertEquals(ProbeStatus.IN_RANGE, row.status)
    }

    @Test
    fun legacyOrInvalidTemperaturesHaveNoFakeTargetsOrReadings() {
        val reading = reading(listOf(probe.copy(temperatureC = Float.NaN, targetTemperatureC = null)))
        val row = widgetContent(cache, reading, 0, elapsedMs).rows.single()

        assertNull(row.temperature)
        assertNull(row.target)
        assertNull(row.minimum)
        assertEquals(ProbeStatus.IDLE, row.status)
    }

    @Test
    fun emptyStatesAndDemoAreDistinct() {
        val noProbes = reading(emptyList())
        val demo = widgetReading(
            GrillyUiState.Demo(GrillState(probes = listOf(probe)), wallMs, readingElapsedMs = elapsedMs),
            emptySet(),
        )

        assertEquals(WidgetStatus.NO_DEVICE, widgetContent(WidgetCache(null), null, 0, elapsedMs).status)
        assertEquals(WidgetStatus.NO_CONNECTION, widgetContent(cache, null, 0, elapsedMs).status)
        assertEquals(WidgetStatus.NO_PROBES, widgetContent(cache, noProbes, 0, elapsedMs).status)
        assertTrue(widgetContent(WidgetCache(WIDGET_DEMO_DEVICE), demo, 0, elapsedMs).demo)
        assertEquals(WidgetStatus.NO_CONNECTION, widgetContent(cache, demo, 0, elapsedMs).status)
    }

    @Test
    fun cachedReadingIsStaleOnColdStartAndNeverShownForAnotherDevice() {
        val snapshot = Json.decodeFromString<WidgetSnapshot>(Json.encodeToString(reading().snapshot))
        val cached = WidgetCache("grill", snapshot)
        val coldStart = widgetContent(cached, null, null, 1_000L)

        assertEquals(WidgetStatus.STALE, coldStart.status)
        assertEquals(ProbeStatus.OFFLINE, coldStart.rows.single().status)
        assertEquals(2L, coldStart.readingMinute)
        assertEquals(58, coldStart.rows.single().temperature)
        val switched = widgetContent(WidgetCache("other", snapshot), reading(), 0, elapsedMs)
        assertEquals(WidgetStatus.NO_CONNECTION, switched.status)
        assertTrue(switched.rows.isEmpty())
    }

    @Test
    fun stoppedExpiredOrPreviousSessionReadingsAreStale() {
        val reading = reading()
        val cached = cache.copy(lastReading = reading.snapshot)

        assertEquals(WidgetStatus.LIVE, widgetContent(cached, reading, 0, 39_999).status)
        assertEquals(WidgetStatus.STALE, widgetContent(cached, reading, 0, 40_000).status)
        assertEquals(WidgetStatus.STALE, widgetContent(cached, reading, null, elapsedMs).status)
        assertEquals(WidgetStatus.STALE, widgetContent(cached, reading, elapsedMs + 1, elapsedMs + 1).status)
        assertEquals(WidgetStatus.STALE, widgetContent(cached, reading, 0, elapsedMs - 1).status)
        val disconnected = widgetReading(GrillyUiState.Disconnected(), emptySet())
        assertEquals(WidgetStatus.STALE, widgetContent(cached, disconnected, 0, elapsedMs).status)
    }

    @Test
    fun throttleCoalescesChangesAndSkipsIdenticalVisibleReadings() {
        val throttle = WidgetUpdateThrottle()
        val first = widgetContent(cache, reading(), 0, elapsedMs)
        val rounded = reading(listOf(probe.copy(temperatureC = 58.2f)), timeMs = wallMs + 1_000)
        val warmer = listOf(probe.copy(temperatureC = 60f))
        val roundedSame = widgetContent(cache, rounded, 0, elapsedMs)
        val changed = widgetContent(cache, reading(warmer), 0, elapsedMs)
        val nextMinute = widgetContent(cache, reading(warmer, timeMs = wallMs + 60_000), 0, elapsedMs)

        assertEquals(0L, throttle.waitMillis(first, 0))
        throttle.record(first, 0)
        assertNull(throttle.waitMillis(roundedSame, 16_000))
        assertEquals(1L, throttle.waitMillis(changed, 14_999))
        assertEquals(0L, throttle.waitMillis(changed, 15_000))
        throttle.record(changed, 15_000)
        assertNull(throttle.waitMillis(changed, 15_001))
        assertEquals(0L, throttle.waitMillis(nextMinute, 30_000))
    }

    @Test
    fun firstReadingReplacesAnEmptyWidgetWithoutDelay() {
        val throttle = WidgetUpdateThrottle()
        throttle.record(widgetContent(cache.copy(lastReading = null), null, 0, elapsedMs), 0)
        assertEquals(0L, throttle.waitMillis(widgetContent(cache, reading(), 0, elapsedMs), 100))
    }

    private fun reading(
        probes: List<Probe> = listOf(probe),
        unit: String = "celcius",
        alarms: Set<Int> = emptySet(),
        timeMs: Long = wallMs,
    ): WidgetReading {
        val state = GrillyUiState.Connected(
            status = GrillState(probes = probes, temperatureUnit = unit),
            history = emptyMap(),
            deviceUuid = "grill",
            readingAtMs = timeMs,
            readingElapsedMs = elapsedMs,
        )
        return checkNotNull(widgetReading(state, alarms))
    }
}
