package org.battlo.freegrilly.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.battlo.freegrilly.R
import org.battlo.freegrilly.domain.TempUtils
import org.battlo.freegrilly.ui.theme.GrillyDimens

/** Signal and battery of the grill. Without a reported signal only the battery is shown. */
@Composable
fun BatteryBadge(
    batteryPercent: Int,
    isCharging: Boolean,
    wifiDbm: Int?,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        if (wifiDbm != null) {
            val wifiPercent = TempUtils.dBmToPercent(wifiDbm)
            Icon(
                painterResource(wifiIcon(wifiPercent)),
                contentDescription = stringResource(R.string.wifi_signal_percent, wifiPercent),
                modifier = Modifier.size(GrillyDimens.iconSm),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
        }
        Icon(
            painterResource(batteryIcon(batteryPercent, isCharging)),
            contentDescription = stringResource(if (isCharging) R.string.status_charging else R.string.status_battery),
            modifier = Modifier.size(GrillyDimens.iconSm),
            tint = if (batteryPercent <= 20 && !isCharging) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            "$batteryPercent%",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@DrawableRes
internal fun wifiIcon(percent: Int): Int = when {
    percent >= 66 -> R.drawable.ic_wifi
    percent >= 33 -> R.drawable.ic_wifi_2
    else -> R.drawable.ic_wifi_1
}

@DrawableRes
internal fun batteryIcon(percent: Int, charging: Boolean): Int = when {
    charging -> R.drawable.ic_battery_charging
    percent > 80 -> R.drawable.ic_battery_4
    percent > 55 -> R.drawable.ic_battery_3
    percent > 30 -> R.drawable.ic_battery_2
    percent > 10 -> R.drawable.ic_battery_1
    else -> R.drawable.ic_battery
}
