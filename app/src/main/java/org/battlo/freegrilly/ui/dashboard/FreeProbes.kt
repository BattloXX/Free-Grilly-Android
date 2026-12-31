package org.battlo.freegrilly.ui.dashboard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.domain.AlarmMode
import org.battlo.freegrilly.domain.ProbeAlarm
import org.battlo.freegrilly.domain.customProbeName
import org.battlo.freegrilly.ui.components.SectionHeader
import org.battlo.freegrilly.ui.theme.GrillyDimens

/** Narrowest tile that still fits the number and a short name at the normal font size. */
private val MIN_TILE_WIDTH = 150.dp

/** Sockets without a probe. Shows what is already set up for each and opens it, so it can be prepared. */
@Composable
internal fun FreeProbes(probes: List<Probe>, unit: String, enabled: Boolean, onProbeClick: (Int) -> Unit) {
    Column(
        Modifier.padding(top = GrillyDimens.spaceSm),
        verticalArrangement = Arrangement.spacedBy(GrillyDimens.spaceSm),
    ) {
        SectionHeader(stringResource(R.string.dashboard_free_probes), R.drawable.ic_plug_connected)
        if (enabled) {
            Text(
                stringResource(R.string.dashboard_free_probes_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        BoxWithConstraints {
            val tileWidth = MIN_TILE_WIDTH * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val columns = (maxWidth / tileWidth).toInt().coerceIn(1, 4)
            Column(verticalArrangement = Arrangement.spacedBy(GrillyDimens.spaceSm)) {
                probes.chunked(columns).forEach { row ->
                    Row(
                        Modifier.height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(GrillyDimens.spaceSm),
                    ) {
                        row.forEach { probe ->
                            FreeProbeTile(probe, unit, enabled, Modifier.weight(1f).fillMaxHeight()) { onProbeClick(probe.id) }
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun FreeProbeTile(probe: Probe, unit: String, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val slot = stringResource(R.string.probe_slot, probe.id)
    val name = customProbeName(probe)
    val target = ProbeAlarm.temperatureLabel(probe, unit)?.let {
        val label = if (ProbeAlarm.mode(probe) == AlarmMode.TARGET) R.string.probe_target_value else R.string.probe_range_value
        stringResource(label, it)
    }
    val prepared = name != null || target != null
    val detail = target ?: stringResource(if (prepared) R.string.probe_idle else R.string.probe_not_set_up)
    val announcement = listOfNotNull(slot, name, detail).joinToString(". ")
    val scheme = MaterialTheme.colorScheme
    OutlinedCard(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.alpha(if (enabled) 1f else 0.6f),
        border = BorderStroke(1.dp, scheme.outlineVariant),
        colors = CardDefaults.outlinedCardColors(
            containerColor = if (prepared) scheme.surfaceContainer else scheme.surface,
            disabledContainerColor = if (prepared) scheme.surfaceContainer else scheme.surface,
            disabledContentColor = scheme.onSurface,
        ),
    ) {
        Row(
            Modifier.fillMaxSize().heightIn(min = 60.dp)
                .clearAndSetSemantics { contentDescription = announcement }
                .padding(horizontal = 12.dp, vertical = GrillyDimens.spaceSm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.sizeIn(minWidth = 32.dp, minHeight = 32.dp).background(
                    if (prepared) scheme.primaryContainer else scheme.surfaceContainerHighest,
                    MaterialTheme.shapes.small,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    probe.id.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (prepared) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(name ?: slot, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }
}
