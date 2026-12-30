package org.battlo.freegrilly.data.history

import androidx.room.Entity
import androidx.room.ForeignKey

@Entity(
    tableName = "session_probes",
    primaryKeys = ["sessionId", "probeId"],
    foreignKeys = [
        ForeignKey(
            entity = CookSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class SessionProbeEntity(
    val sessionId: Long,
    val probeId: Int,
    val name: String,
    val targetC: Float?,
    val minimumC: Float?,
)

internal fun changedSessionProbes(
    previous: List<SessionProbeEntity>,
    incoming: List<SessionProbeEntity>,
): List<SessionProbeEntity> {
    val byId = previous.associateBy { it.probeId }
    return incoming.mapNotNull { probe ->
        val old = byId[probe.probeId]
        val updated = probe.copy(
            targetC = probe.targetC ?: old?.targetC,
            minimumC = probe.minimumC ?: old?.minimumC,
        )
        updated.takeUnless { it == old }
    }
}
