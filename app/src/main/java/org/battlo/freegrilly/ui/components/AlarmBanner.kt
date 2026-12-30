package org.battlo.freegrilly.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.text.format.DateFormat
import java.util.Date
import androidx.compose.ui.unit.dp
import org.battlo.freegrilly.R
import org.battlo.freegrilly.domain.UnacknowledgedAlarm
import org.battlo.freegrilly.domain.probeAlarmText
import org.battlo.freegrilly.domain.probeAlarmTitle
import org.battlo.freegrilly.ui.theme.LocalGrillyColors

@Composable
fun AlarmBanner(
    alarm: UnacknowledgedAlarm,
    unit: String,
    onMute: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalGrillyColors.current
    val infinite = rememberInfiniteTransition(label = "alarm_pulse")
    val alpha by infinite.animateFloat(
        initialValue = 0.75f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600, easing = LinearEasing), RepeatMode.Reverse),
        label = "alpha",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.criticalRed)
            .alpha(alpha)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val context = LocalContext.current
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(probeAlarmTitle(alarm.reason), alarm.probeName),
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
        }
        val label = stringResource(R.string.alarm_action_acknowledge)
        TextButton(
            onClick = onMute,
            modifier = Modifier.semantics { contentDescription = label },
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onError),
        ) {
            Text(label)
        }
    }
}
