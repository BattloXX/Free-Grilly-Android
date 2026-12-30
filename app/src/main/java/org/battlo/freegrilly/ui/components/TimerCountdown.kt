package org.battlo.freegrilly.ui.components

import android.os.SystemClock
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import org.battlo.freegrilly.R
import org.battlo.freegrilly.domain.TrackedTimer

@Composable
fun TimerCountdown(timer: TrackedTimer, label: String) {
    var seconds by remember(timer.deadlineMs) {
        mutableIntStateOf(timer.remainingSeconds(SystemClock.elapsedRealtime()))
    }
    LaunchedEffect(timer.deadlineMs) {
        while (true) {
            val now = SystemClock.elapsedRealtime()
            seconds = timer.remainingSeconds(now)
            if (seconds == 0) break
            val untilNextSecond = (timer.deadlineMs - now - 1) % 1000 + 1
            delay(untilNextSecond)
        }
    }
    val time = if (seconds >= 3600) {
        stringResource(R.string.timer_hms, seconds / 3600, seconds / 60 % 60, seconds % 60)
    } else stringResource(R.string.timer_ms, seconds / 60, seconds % 60)
    IconLabel(
        stringResource(R.string.timer_remaining, label, time),
        R.drawable.ic_hourglass,
        style = LocalTextStyle.current,
    )
}
