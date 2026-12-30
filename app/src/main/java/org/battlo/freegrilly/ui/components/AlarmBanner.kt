package org.battlo.freegrilly.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import android.text.format.DateFormat
import java.util.Date
import androidx.compose.ui.unit.dp
import org.battlo.freegrilly.R
import org.battlo.freegrilly.domain.UnacknowledgedAlarm
import org.battlo.freegrilly.domain.probeAlarmText
import org.battlo.freegrilly.domain.probeAlarmTitle

@Composable
fun AlarmBanner(
    alarm: UnacknowledgedAlarm,
    unit: String,
    onMute: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.error, MaterialTheme.shapes.medium)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val context = LocalContext.current
        IconLabel(
            text = stringResource(probeAlarmTitle(alarm.reason), alarm.probeName),
            icon = R.drawable.ic_bell_ringing,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onError,
        )
        context.probeAlarmText(alarm.probe, alarm.reason, unit)?.let { text ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onError,
            )
        }
        Text(
            text = DateFormat.getTimeFormat(context).format(Date(alarm.timestampMs)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onError,
        )
        val label = stringResource(R.string.alarm_action_acknowledge)
        TextButton(
            onClick = onMute,
            modifier = Modifier.align(Alignment.End),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onError),
        ) {
            ButtonIcon(R.drawable.ic_check)
            Text(label)
        }
    }
}
