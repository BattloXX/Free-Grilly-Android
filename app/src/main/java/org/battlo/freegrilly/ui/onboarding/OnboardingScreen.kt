package org.battlo.freegrilly.ui.onboarding

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.api.DeviceHost
import org.battlo.freegrilly.data.api.models.WifiNetwork
import org.battlo.freegrilly.data.device.model.DeviceIdentity
import org.battlo.freegrilly.ui.components.ButtonIcon
import org.battlo.freegrilly.ui.components.StepIndicator
import org.battlo.freegrilly.ui.theme.LocalGrillyColors

@Composable
fun OnboardingScreen(
    onSetupComplete: () -> Unit,
    viewModel: OnboardingViewModel = hiltViewModel(),
) {
    val step by viewModel.step.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val loading by viewModel.isLoading.collectAsStateWithLifecycle()
    val input by viewModel.input.collectAsStateWithLifecycle()
    val manualHost by viewModel.manualHost.collectAsStateWithLifecycle()
    val colors = LocalGrillyColors.current

    LaunchedEffect(step) {
        if (step is OnboardingStep.Complete) onSetupComplete()
    }

    error?.let { msg ->
        AlertDialog(
            onDismissRequest = { viewModel.clearError() },
            title = { Text(stringResource(R.string.onboarding_error_title)) },
            text = { Text(stringResource(msg)) },
            confirmButton = { TextButton(onClick = { viewModel.clearError() }) { Text(stringResource(R.string.ok)) } },
        )
    }

    val stepIndex = when (step) {
        is OnboardingStep.ApConnect -> 0
        is OnboardingStep.WifiScan -> 1
        is OnboardingStep.Credentials -> 2
        is OnboardingStep.Provisioning -> 3
        is OnboardingStep.Discovery, is OnboardingStep.DiscoveryFailed, is OnboardingStep.Complete -> 4
    }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        Spacer(Modifier.height(32.dp))
        Image(
            painter = painterResource(R.drawable.logo_grilly),
            contentDescription = null,
            modifier = Modifier
                .size(100.dp)
                .align(Alignment.CenterHorizontally),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.app_name),
            modifier = Modifier.align(Alignment.CenterHorizontally),
            style = MaterialTheme.typography.headlineLarge,
            color = colors.accentText,
        )
        Text(
            stringResource(R.string.onboarding_setup),
            modifier = Modifier.align(Alignment.CenterHorizontally),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        StepIndicator(totalSteps = 5, currentStep = stepIndex, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(32.dp))

        when (val s = step) {
            is OnboardingStep.ApConnect -> ApConnectStep(
                loading = loading,
                onNext = { viewModel.onApConnected() },
                onDemo = { viewModel.skipToDemo() },
            )
            is OnboardingStep.WifiScan -> {
                val firmwareName = s.firmware.firmwareName.takeIf { it.equals("grilly-plus", ignoreCase = true) }
                    ?: stringResource(R.string.firmware_name_free_grilly)
                LoadingStep(
                    stringResource(R.string.scanning_wifi),
                    stringResource(R.string.onboarding_detected_firmware, firmwareName, s.firmware.firmwareVersion),
                )
            }
            is OnboardingStep.Credentials -> CredentialsStep(
                networks = s.networks,
                firmware = s.firmware,
                input = input,
                onInput = viewModel::updateInput,
                onSelectNetwork = viewModel::selectNetwork,
                onRescan = viewModel::rescanWifi,
                onSubmit = viewModel::onCredentialsSubmitted,
            )
            is OnboardingStep.Provisioning -> LoadingStep(stringResource(R.string.provisioning))
            is OnboardingStep.Discovery -> LoadingStep(
                stringResource(R.string.discovering_device),
                stringResource(R.string.waiting_for_home_wifi),
            )
            is OnboardingStep.DiscoveryFailed -> DiscoveryFailedStep(
                loading, manualHost, viewModel::updateManualHost, viewModel::retryDiscovery, viewModel::connectManually,
            )
            is OnboardingStep.Complete -> LoadingStep(stringResource(R.string.connecting))
        }
    }
}

@Composable
private fun ApConnectStep(loading: Boolean, onNext: () -> Unit, onDemo: () -> Unit) {
    val context = LocalContext.current
    var settingsUnavailable by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.step_ap_connect_title), style = MaterialTheme.typography.headlineSmall)
        Text(
            stringResource(R.string.step_ap_connect_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(
            onClick = {
                try {
                    context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                } catch (_: ActivityNotFoundException) {
                    settingsUnavailable = true
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            ButtonIcon(R.drawable.ic_wifi)
            Text(stringResource(R.string.open_wifi_settings))
        }
        if (settingsUnavailable) Text(stringResource(R.string.system_settings_unavailable))
        Button(onClick = onNext, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
            ButtonIcon(R.drawable.ic_check)
            Text(stringResource(R.string.connected_continue))
        }
        TextButton(onClick = onDemo, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
            ButtonIcon(R.drawable.ic_player_play)
            Text(stringResource(R.string.use_demo_mode))
        }
    }
}

@Composable
private fun LoadingStep(message: String, supportingMessage: String? = null) {
    Column(
        Modifier.fillMaxWidth().padding(top = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        CircularProgressIndicator()
        Text(message, style = MaterialTheme.typography.bodyLarge)
        supportingMessage?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CredentialsStep(
    networks: List<WifiNetwork>,
    firmware: DeviceIdentity,
    input: WifiSetupInput,
    onInput: (WifiSetupInput) -> Unit,
    onSelectNetwork: (WifiNetwork) -> Unit,
    onRescan: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var showPassword by remember { mutableStateOf(false) }
    var expandSsid by remember { mutableStateOf(false) }
    val ssidInvalid = input.ssid.isNotEmpty() && !isValidWifiSsid(input.ssid)
    val passwordInvalid = input.password.isNotEmpty() && !isValidWifiPassword(input.password, false)

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.step_credentials_title), style = MaterialTheme.typography.headlineSmall)
        val firmwareName = firmware.firmwareName.takeIf { it.equals("grilly-plus", ignoreCase = true) }
            ?: stringResource(R.string.firmware_name_free_grilly)
        Text(
            stringResource(R.string.onboarding_detected_firmware, firmwareName, firmware.firmwareVersion),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (networks.isNotEmpty()) {
            Box {
                OutlinedButton(onClick = { expandSsid = true }) {
                    ButtonIcon(R.drawable.ic_wifi)
                    Text(stringResource(R.string.onboarding_select_wifi))
                }
                DropdownMenu(expanded = expandSsid, onDismissRequest = { expandSsid = false }) {
                    networks.forEach { net ->
                        DropdownMenuItem(
                            text = { Text("${net.ssid}  (${net.resolvedRssi} dBm, ${net.resolvedEncryption})") },
                            onClick = {
                                onSelectNetwork(net)
                                expandSsid = false
                            },
                        )
                    }
                }
            }
        } else {
            OutlinedButton(onClick = onRescan) {
                ButtonIcon(R.drawable.ic_refresh)
                Text(stringResource(R.string.onboarding_search_wifi_again))
            }
        }
        OutlinedTextField(
            value = input.ssid,
            onValueChange = { onInput(input.copy(ssid = it)) },
            label = { Text(stringResource(R.string.wifi_network_name)) },
            supportingText = {
                Text(stringResource(if (ssidInvalid) R.string.onboarding_ssid_length else R.string.onboarding_manual_wifi_hint))
            },
            isError = ssidInvalid,
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        FilterChip(
            selected = input.openNetwork,
            onClick = { onInput(input.copy(openNetwork = !input.openNetwork)) },
            label = { Text(stringResource(R.string.onboarding_open_wifi)) },
        )
        if (!input.openNetwork) {
            OutlinedTextField(
                value = input.password,
                onValueChange = { onInput(input.copy(password = it)) },
                label = { Text(stringResource(R.string.password)) },
                supportingText = { Text(stringResource(R.string.onboarding_password_length)) },
                isError = passwordInvalid,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            painterResource(if (showPassword) R.drawable.ic_eye_off else R.drawable.ic_eye),
                            contentDescription = stringResource(if (showPassword) R.string.hide_password else R.string.show_password),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        OutlinedTextField(
            value = input.grillName,
            onValueChange = { onInput(input.copy(grillName = it)) },
            label = { Text(stringResource(R.string.grill_name)) },
            placeholder = { Text(stringResource(R.string.onboarding_default_grill_name)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = input.unit == "celcius", onClick = { onInput(input.copy(unit = "celcius")) }, label = { Text(stringResource(R.string.onboarding_unit_celsius)) }, modifier = Modifier.weight(1f))
            FilterChip(selected = input.unit == "fahrenheit", onClick = { onInput(input.copy(unit = "fahrenheit")) }, label = { Text(stringResource(R.string.onboarding_unit_fahrenheit)) }, modifier = Modifier.weight(1f))
        }

        val defaultGrillName = stringResource(R.string.onboarding_default_grill_name)
        Button(
            onClick = { onSubmit(defaultGrillName) },
            enabled = input.isValid,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.configure_device)) }
    }
}

@Composable
private fun DiscoveryFailedStep(
    loading: Boolean,
    host: String,
    onHostChange: (String) -> Unit,
    onRetry: () -> Unit,
    onConnect: () -> Unit,
) {
    var manualEntry by remember { mutableStateOf(host.isNotEmpty()) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.onboarding_error_device_not_found))
        Button(onClick = onRetry, enabled = !loading, modifier = Modifier.fillMaxWidth()) {
            ButtonIcon(R.drawable.ic_refresh)
            Text(stringResource(R.string.onboarding_search_again))
        }
        if (manualEntry) {
            OutlinedTextField(
                value = host,
                onValueChange = onHostChange,
                label = { Text(stringResource(R.string.device_ip_address)) },
                singleLine = true,
                enabled = !loading,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(
                onClick = onConnect,
                enabled = !loading && DeviceHost.normalize(host) != null,
                modifier = Modifier.fillMaxWidth(),
            ) {
                ButtonIcon(R.drawable.ic_plug_connected)
                Text(stringResource(R.string.connect))
            }
        } else {
            OutlinedButton(onClick = { manualEntry = true }, modifier = Modifier.fillMaxWidth()) {
                ButtonIcon(R.drawable.ic_pencil)
                Text(stringResource(R.string.manual_ip_title))
            }
        }
    }
}
