package org.battlo.freegrilly.ui.history

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.device.model.Probe
import org.battlo.freegrilly.data.history.MeasurementSummary
import org.battlo.freegrilly.data.history.SessionProbeEntity
import org.battlo.freegrilly.data.history.SessionSummary
import org.battlo.freegrilly.data.history.canDeleteSession
import org.battlo.freegrilly.domain.TempUtils
import org.battlo.freegrilly.ui.components.ButtonIcon
import org.battlo.freegrilly.ui.components.CompactHeader
import org.battlo.freegrilly.ui.components.IconLabel
import org.battlo.freegrilly.ui.probedetail.ProbeHistoryChart
import org.battlo.freegrilly.ui.theme.GrillyDimens
import org.battlo.freegrilly.ui.theme.LocalGrillyColors
import java.text.DateFormat
import java.util.Date

@Composable
fun SessionHistoryScreen(
    viewModel: SessionHistoryViewModel = hiltViewModel(),
) {
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val unit by viewModel.unit.collectAsStateWithLifecycle()
    val activeId by viewModel.activeSessionId.collectAsStateWithLifecycle()
    val demo by viewModel.isDemo.collectAsStateWithLifecycle()
    val deviceNames by viewModel.deviceNames.collectAsStateWithLifecycle()
    var expandedId by rememberSaveable { mutableStateOf<Long?>(null) }

    Column(Modifier.fillMaxSize()) {
        CompactHeader(stringResource(R.string.nav_history))
        val rows = sessions
        val displayUnit = unit
        if (rows.isNullOrEmpty() || displayUnit == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (rows == null || displayUnit == null) {
                    CircularProgressIndicator()
                } else {
                    Text(
                        stringResource(R.string.history_empty),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(rows, key = { it.session.id }) { row ->
                    val id = row.session.id
                    SessionCard(
                        row, deviceNames[row.session.deviceId], displayUnit, expandedId == id,
                        activeId = activeId, demo = demo, viewModel = viewModel,
                        onToggle = { expandedId = if (expandedId == id) null else id },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionCard(
    row: SessionSummary,
    knownDeviceName: String?,
    unit: String,
    expanded: Boolean,
    activeId: Long?,
    demo: Boolean,
    viewModel: SessionHistoryViewModel,
    onToggle: () -> Unit,
) {
    val session = row.session
    val mayDelete = canDeleteSession(session.id, activeId, demo)
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(row.measurements.firstMs, session.startedAt, locale) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale)
            .format(Date(row.measurements.firstMs ?: session.startedAt))
    }
    val title = session.title ?: row.suggestedTitle ?: stringResource(R.string.history_session_title)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    Card(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Icon(
                    painterResource(if (expanded) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down),
                    contentDescription = null,
                    modifier = Modifier.size(GrillyDimens.iconMd),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconLabel(date, R.drawable.ic_clock)
            IconLabel(
                session.deviceName.ifBlank { knownDeviceName.orEmpty() }
                    .ifBlank { stringResource(R.string.history_unknown_device) },
                R.drawable.ic_grill,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MeasurementLabels(row.measurements, unit)
            if (session.id == activeId) {
                IconLabel(
                    stringResource(R.string.history_recording),
                    R.drawable.ic_access_point,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

            if (expanded) {
                SessionCharts(session.id, row.probes, unit, viewModel)
                val note = session.note
                if (!note.isNullOrBlank()) {
                    IconLabel(stringResource(R.string.history_note), R.drawable.ic_notes, style = MaterialTheme.typography.labelLarge)
                    Text(note, style = MaterialTheme.typography.bodyMedium)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!demo) {
                        TextButton(onClick = { editing = true }, enabled = !busy) {
                            ButtonIcon(R.drawable.ic_pencil)
                            Text(stringResource(R.string.history_edit))
                        }
                        if (mayDelete) {
                            TextButton(onClick = { deleting = true }, enabled = !busy) {
                                ButtonIcon(R.drawable.ic_trash)
                                Text(stringResource(R.string.delete_item))
                            }
                        }
                    }
                    TextButton(onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val file = viewModel.createCsv(context, session.id, unit, locale)
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/csv"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    clipData = ClipData.newUri(context.contentResolver, file.name, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(send, context.getString(R.string.history_share)))
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                viewModel.showShareError()
                            } finally {
                                busy = false
                            }
                        }
                    }, enabled = !busy && row.measurements.firstMs != null) {
                        ButtonIcon(R.drawable.ic_share)
                        Text(stringResource(R.string.history_share))
                    }
                }
            }
        }
    }

    if (editing && !demo) {
        EditSessionDialog(
            initialTitle = session.title ?: row.suggestedTitle.orEmpty(),
            initialNote = session.note.orEmpty(),
            busy = busy,
            onDismiss = { editing = false },
        ) { newTitle, newNote ->
            if (!busy) {
                busy = true
                scope.launch {
                    try {
                        if (viewModel.editSession(
                                session.id,
                                // An untouched suggestion keeps following the probe names.
                                if (session.title == null && newTitle == row.suggestedTitle) "" else newTitle,
                                newNote,
                            )) editing = false
                    } finally {
                        busy = false
                    }
                }
            }
        }
    }
    if (deleting && mayDelete) {
        AlertDialog(
            onDismissRequest = { if (!busy) deleting = false },
            title = { Text(stringResource(R.string.history_delete)) },
            text = { Text(stringResource(R.string.history_delete_confirm, title)) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            if (viewModel.deleteSession(session.id)) deleting = false
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(stringResource(R.string.delete_item)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MeasurementLabels(measurements: MeasurementSummary, unit: String) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val duration = measurements.durationMs
        val maximum = measurements.maximumC
        if (duration != null) {
            val seconds = duration / 1_000L
            val label = when {
                seconds >= 3_600 -> stringResource(R.string.history_hours_minutes, seconds / 3_600L, seconds / 60L % 60)
                seconds >= 60 -> stringResource(R.string.history_minutes_seconds, seconds / 60L, seconds % 60)
                else -> stringResource(R.string.history_seconds, seconds)
            }
            Text(stringResource(R.string.history_duration, label), style = MaterialTheme.typography.bodySmall)
        }
        if (maximum != null) {
            Text(
                stringResource(R.string.history_maximum, TempUtils.format(maximum, unit)),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun SessionCharts(
    sessionId: Long,
    probes: List<SessionProbeEntity>,
    unit: String,
    viewModel: SessionHistoryViewModel,
) {
    val charts = remember(sessionId, viewModel) { viewModel.observeCharts(sessionId) }
    val current by charts.collectAsStateWithLifecycle(initialValue = null)
    val series = current
    if (series == null) {
        CircularProgressIndicator(Modifier.size(24.dp))
        return
    }

    val metadata = probes.associateBy { it.probeId }
    val byId = series.associateBy { it.probeId }
    val probeIds = (metadata.keys + byId.keys).sorted()
    if (series.isEmpty()) Text(stringResource(R.string.history_no_samples), style = MaterialTheme.typography.bodySmall)
    for (probeId in probeIds) {
        val probe = metadata[probeId]
        val chart = byId[probeId]
        val name = probe?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.probe_slot, probeId)
        val target = probe?.targetC?.takeIf { it > 0f }
        val minimum = probe?.minimumC?.takeIf { it > 0f }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Text(name, style = MaterialTheme.typography.labelLarge)
        if (chart != null) MeasurementLabels(chart.measurements, unit)
        if (chart != null) {
            ProbeHistoryChart(
                samples = chart.samples,
                probe = Probe(id = probeId, targetTemperatureC = target, minimumTemperatureC = minimum),
                unit = unit,
                color = LocalGrillyColors.current.emberOrange,
            )
        }
    }
}

@Composable
private fun EditSessionDialog(
    initialTitle: String,
    initialNote: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var note by rememberSaveable { mutableStateOf(initialNote) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.history_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    title, { title = it }, singleLine = true, enabled = !busy,
                    label = { Text(stringResource(R.string.history_title)) },
                )
                OutlinedTextField(
                    note, { note = it }, minLines = 2, maxLines = 5, enabled = !busy,
                    label = { Text(stringResource(R.string.history_note)) },
                )
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = { onSave(title, note) }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
