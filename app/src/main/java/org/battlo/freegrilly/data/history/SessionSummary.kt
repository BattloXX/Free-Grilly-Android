package org.battlo.freegrilly.data.history

import androidx.room.Embedded
import androidx.room.Relation

data class SessionSummary(
    @Embedded val session: CookSessionEntity,
    val firstMs: Long?,
    val lastMs: Long?,
    val maxCx10: Int?,
    @Relation(parentColumn = "id", entityColumn = "sessionId")
    val probes: List<SessionProbeEntity>,
) {
    val measurements: MeasurementSummary get() = MeasurementSummary(firstMs, lastMs, maxCx10)

    val suggestedTitle: String?
        get() = probes.sortedBy { it.probeId }.map { it.name.trim() }
            .filter { it.isNotEmpty() }.distinct().joinToString(", ").ifBlank { null }
}

data class MeasurementSummary(val firstMs: Long?, val lastMs: Long?, val maxCx10: Int?) {
    val durationMs: Long? get() = if (firstMs != null && lastMs != null) lastMs - firstMs else null
    val maximumC: Float? get() = maxCx10?.div(10f)
}

internal fun summarizeSamples(samples: List<TempSampleEntity>): MeasurementSummary =
    MeasurementSummary(
        samples.minOfOrNull { it.tsMs },
        samples.maxOfOrNull { it.tsMs },
        samples.maxOfOrNull { it.tempCx10 },
    )

internal fun canDeleteSession(id: Long, activeId: Long?, demo: Boolean): Boolean = !demo && id != activeId
