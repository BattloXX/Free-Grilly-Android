package org.battlo.freegrilly.ui.components

import android.app.NotificationManager
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import org.battlo.freegrilly.R
import org.battlo.freegrilly.domain.AlarmController

@Composable
fun AlarmNotificationWarning() {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    fun blockedSettings(): String? = when {
        !manager.areNotificationsEnabled() -> Settings.ACTION_APP_NOTIFICATION_SETTINGS
        manager.getNotificationChannel(AlarmController.CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE ->
            Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS
        else -> null
    }
    var settingsAction by remember(context) { mutableStateOf(blockedSettings()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { settingsAction = blockedSettings() }

    settingsAction?.let { action ->
        Card(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        ) {
            Column(Modifier.padding(12.dp)) {
                IconLabel(
                    stringResource(R.string.alarm_notifications_blocked),
                    R.drawable.ic_bell_off,
                    style = MaterialTheme.typography.titleSmall,
                )
                Button(onClick = {
                    context.startActivity(Intent(action).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        if (action == Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS) {
                            putExtra(Settings.EXTRA_CHANNEL_ID, AlarmController.CHANNEL_ID)
                        }
                    })
                }) {
                    ButtonIcon(R.drawable.ic_settings)
                    Text(stringResource(R.string.alarm_notification_settings))
                }
            }
        }
    }
}
