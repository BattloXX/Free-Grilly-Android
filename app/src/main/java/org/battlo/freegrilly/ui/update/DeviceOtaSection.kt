package org.battlo.freegrilly.ui.update

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.update.FirmwareOffer
import org.battlo.freegrilly.data.update.FirmwareUpdateState
import org.battlo.freegrilly.data.update.FirmwareUpdateState.Step
import org.battlo.freegrilly.data.update.firmwareReleaseText
import org.battlo.freegrilly.ui.components.ButtonIcon
import org.battlo.freegrilly.ui.components.IconLabel
import org.battlo.freegrilly.ui.components.SectionHeader

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DeviceOtaSection(
    modifier: Modifier = Modifier,
    viewModel: DeviceOtaViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val available by viewModel.available.collectAsStateWithLifecycle()
    val supportsOta by viewModel.supportsOta.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val updates = viewModel.updates
    val current = state

    if (!supportsOta && current == null) return

    // Settings above come and go while the grill restarts and would push the result out of view.
    val section = remember { BringIntoViewRequester() }
    var wasRunning by remember { mutableStateOf(false) }
    val running = current is FirmwareUpdateState.Running
    LaunchedEffect(running, supportsOta) {
        if (running) wasRunning = true
        else if (wasRunning) {
            delay(500)
            section.bringIntoView()
            wasRunning = false
        }
    }

    Column(
        modifier = modifier.bringIntoViewRequester(section),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        SectionHeader(stringResource(R.string.settings_device_ota), R.drawable.ic_cpu)

        when (current) {
            FirmwareUpdateState.Checking -> Text(stringResource(R.string.checking_firmware))
            FirmwareUpdateState.UpToDate -> IconLabel(stringResource(R.string.firmware_up_to_date), R.drawable.ic_circle_check)
            is FirmwareUpdateState.Running -> FirmwareProgress(current)
            is FirmwareUpdateState.Done -> IconLabel(stringResource(R.string.firmware_confirmed, current.version), R.drawable.ic_circle_check)
            is FirmwareUpdateState.Pending -> {
                IconLabel(stringResource(R.string.firmware_pending), R.drawable.ic_clock)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { updates.retryConfirmation(current) }) {
                        Text(stringResource(R.string.firmware_check_again))
                    }
                    TextButton(onClick = { updates.dismiss(current) }) {
                        Text(stringResource(R.string.firmware_close))
                    }
                }
            }
            is FirmwareUpdateState.Error -> {
                IconLabel(
                    text = if (current.detail == null) stringResource(current.message)
                    else stringResource(R.string.firmware_rejected_detail, current.detail),
                    icon = R.drawable.ic_alert_triangle,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            is FirmwareUpdateState.Confirm -> AlertDialog(
                onDismissRequest = { updates.dismiss(current) },
                title = { Text(stringResource(R.string.firmware_update_now)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(stringResource(
                            R.string.firmware_version_change,
                            current.offer.info.currentDeviceVersion,
                            current.offer.info.version,
                        ))
                        Text(stringResource(R.string.firmware_keep_powered))
                        if (current.warn) {
                            Text(stringResource(R.string.firmware_monitoring_warning), color = MaterialTheme.colorScheme.error)
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { updates.install(current) }) {
                        Text(stringResource(R.string.firmware_update_now))
                    }
                },
                dismissButton = { TextButton(onClick = { updates.dismiss(current) }) { Text(stringResource(R.string.cancel)) } },
            )
            is FirmwareUpdateState.Password -> PasswordDialog(
                current,
                onSubmit = { password, remember -> updates.submitPassword(current, password, remember) },
                onForget = { updates.forgetPassword(current) },
                onCancel = { updates.dismiss(current) },
            )
            null -> Unit
        }

        if (supportsOta && current !is FirmwareUpdateState.Running && current !is FirmwareUpdateState.Pending) {
            val offer = available
            if (offer != null) {
                FirmwareOfferCard(offer, enabled = !busy, onUpdate = { updates.prepare(offer) })
            }
            TextButton(onClick = { updates.checkNow() }, enabled = !busy) {
                ButtonIcon(R.drawable.ic_refresh)
                Text(stringResource(R.string.check_firmware_update))
            }
        }
    }
}

@Composable
private fun FirmwareProgress(state: FirmwareUpdateState.Running) {
    // Android may freeze the app once the screen is off, which would break off the transfer.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
    Text(stringResource(when (state.step) {
        Step.PREPARING -> R.string.firmware_preparing
        Step.DOWNLOADING -> R.string.firmware_downloading
        Step.VALIDATING -> R.string.firmware_validating
        Step.UPLOADING -> R.string.firmware_uploading
        Step.RESTARTING -> R.string.firmware_restarting
        Step.CONFIRMING -> R.string.firmware_confirming
    }))
    val percent = state.percent
    if (percent == null) LinearProgressIndicator(Modifier.fillMaxWidth())
    else {
        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
        Text(stringResource(R.string.firmware_progress_percent, percent))
    }
}

@Composable
private fun FirmwareOfferCard(offer: FirmwareOffer, enabled: Boolean, onUpdate: () -> Unit) {
    val info = offer.info
    val uriHandler = LocalUriHandler.current
    var showNotes by remember(offer) { mutableStateOf(false) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.firmware_available, info.version),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (info.releasePageUrl.isNotEmpty()) {
                    IconButton(
                        onClick = { uriHandler.openUri(info.releasePageUrl) },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_external_link), contentDescription = stringResource(R.string.firmware_release_page))
                    }
                }
            }
            Text(stringResource(R.string.current_firmware_version, info.currentDeviceVersion))
            if (info.releaseNotes.isNotBlank()) {
                TextButton(onClick = { showNotes = !showNotes }) {
                    ButtonIcon(if (showNotes) R.drawable.ic_chevron_up else R.drawable.ic_chevron_down)
                    Text(stringResource(if (showNotes) R.string.firmware_hide_notes else R.string.firmware_show_notes))
                }
                if (showNotes) {
                    val notes = remember(info.releaseNotes) { firmwareReleaseText(info.releaseNotes) }
                    SelectionContainer { Text(notes, style = MaterialTheme.typography.bodySmall) }
                }
            }
            Button(onClick = onUpdate, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                ButtonIcon(R.drawable.ic_download)
                Text(stringResource(R.string.firmware_update_now))
            }
        }
    }
}

@Composable
private fun PasswordDialog(
    prompt: FirmwareUpdateState.Password,
    onSubmit: (String, Boolean) -> Unit,
    onForget: () -> Unit,
    onCancel: () -> Unit,
) {
    var password by remember(prompt) { mutableStateOf("") }
    var rememberPassword by remember(prompt) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.ota_admin_password_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (prompt.wrong) Text(stringResource(R.string.ota_admin_password_wrong), color = MaterialTheme.colorScheme.error)
                OutlinedTextField(
                    value = password, onValueChange = { password = it },
                    label = { Text(stringResource(R.string.ota_admin_password_hint)) },
                    singleLine = true, visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = rememberPassword, onCheckedChange = { rememberPassword = it },
                    )
                    Text(stringResource(R.string.ota_remember_password))
                }
                TextButton(onClick = onForget) { Text(stringResource(R.string.ota_forget_password)) }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSubmit(password, rememberPassword)
                password = ""
            }, enabled = password.isNotBlank()) { Text(stringResource(R.string.firmware_update_now)) }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}
