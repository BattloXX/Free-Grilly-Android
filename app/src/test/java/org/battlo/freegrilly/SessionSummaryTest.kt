package org.battlo.freegrilly

import org.battlo.freegrilly.data.history.CookSessionEntity
import org.battlo.freegrilly.data.history.SessionProbeEntity
import org.battlo.freegrilly.data.history.SessionSummary
import org.battlo.freegrilly.data.history.TempSampleEntity
import org.battlo.freegrilly.data.history.canDeleteSession
import org.battlo.freegrilly.data.history.changedSessionProbes
import org.battlo.freegrilly.data.history.summarizeSamples
import org.junit.Assert.*
import org.junit.Test

class SessionSummaryTest {
    @Test
    fun `duration and peak come from all readings regardless of input order`() {
        val samples = listOf(sample(7_000, -40), sample(2_000, -61), sample(5_000, -20))
        val summary = summarizeSamples(samples)
        assertEquals(5_000L, summary.durationMs)
        assertEquals(-2f, requireNotNull(summary.maximumC), 0f)
        assertEquals(0L, summarizeSamples(samples.take(1)).durationMs)
        assertNull(summarizeSamples(emptyList()).durationMs)
        assertNull(summarizeSamples(emptyList()).maximumC)
    }

    @Test
    fun `title suggestion follows probe order and omits blanks and duplicate names`() {
        val row = SessionSummary(
            CookSessionEntity(id = 1, deviceId = "grill", startedAt = 0),
            null, null, null,
            listOf(probe(3, "Steak"), probe(2, "   "), probe(4, "Lachs"), probe(1, " Steak ")),
        )
        assertEquals("Steak, Lachs", row.suggestedTitle)
        assertNull(row.copy(probes = emptyList()).suggestedTitle)
    }

    @Test
    fun `metadata writes only changed probes and retains missing optional values`() {
        val previous = probe(1, "Steak").copy(targetC = 63f, minimumC = 58f)
        assertTrue(changedSessionProbes(listOf(previous), listOf(probe(1, "Steak"))).isEmpty())
        val changed = previous.copy(name = "Lachs", minimumC = 0f)
        assertEquals(
            listOf(changed),
            changedSessionProbes(listOf(previous), listOf(changed.copy(targetC = null))),
        )
        assertEquals(listOf(previous), changedSessionProbes(emptyList(), listOf(previous)))
    }

    @Test
    fun `deletion is disabled for the active cook and in demo mode`() {
        assertFalse(canDeleteSession(1, 1, demo = false))
        assertFalse(canDeleteSession(1, null, demo = true))
        assertTrue(canDeleteSession(1, 2, demo = false))
    }

    private fun sample(time: Long, tempCx10: Int) =
        TempSampleEntity(sessionId = 1, probeId = 1, tsMs = time, tempCx10 = tempCx10)

    private fun probe(id: Int, name: String) =
        SessionProbeEntity(sessionId = 1, probeId = id, name = name, targetC = null, minimumC = null)
}
