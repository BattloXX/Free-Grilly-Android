package org.battlo.freegrilly.ui.devices

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.battlo.freegrilly.R
import org.battlo.freegrilly.data.KnownDevice
import org.battlo.freegrilly.ui.components.ButtonIcon
import org.battlo.freegrilly.ui.components.CompactHeader
import org.battlo.freegrilly.ui.components.IconBadge
import org.battlo.freegrilly.ui.theme.LocalGrillyColors
import org.battlo.freegrilly.util.Permissions
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceSelectorScreen(
    onDeviceConnected: () -> Unit,
    onAddNewDevice: () -> Unit,
    /** Non-null when the selector was opened from within the app (Settings / dashboard) and
     *  there is somewhere to return to. Null on first run, where it is the start destination. */
    onBack: (() -> Unit)? = null,
    viewModel: DeviceSelectorViewModel = hiltViewModel(),
) {
    val devices by viewModel.knownDevices.collectAsStateWithLifecycle()
    val connectingUuid by viewModel.connectingUuid.collectAsStateWithLifecycle()
    val connectError by viewModel.connectError.collectAsStateWithLifecycle()
    val scanning by viewModel.scanning.collectAsStateWithLifecycle()
    val selectedUuid by viewModel.selectedUuid.collectAsStateWithLifecycle()
    val discoveredDevices by viewModel.discoveredDevices.collectAsStateWithLifecycle()
    val colors = LocalGrillyColors.current

    var showManualDialog by remember { mutableStateOf(false) }
    var showScanFab by remember { mutableStateOf(false) }

    // Auto-start mDNS scan when the screen opens; stops when it leaves composition.
    // This allows a provisioned-but-not-registered Grilly to be found immediately —
    // e.g. after a fresh install or cleared app data — without requiring a FAB tap.
    // On Android 13+ NSD needs the Nearby-Wi-Fi permission, so request it first and
    // (re)start the scan once it is granted.
    val context = LocalContext.current
    val nearbyPermission = Permissions.nearbyWifi
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) viewModel.startNetworkScan() }

    val startScan = {
        if (nearbyPermission != null && !Permissions.hasNearbyWifi(context)) {
            permissionLauncher.launch(nearbyPermission)
        } else {
            viewModel.startNetworkScan()
        }
    }
    LaunchedEffect(Unit) { startScan() }
    DisposableEffect(Unit) { onDispose { viewModel.stopNetworkScan() } }

    if (showManualDialog) {
        ManualIpDialog(
            isConnecting = connectingUuid == "manual",
            onConnect = { ip ->
                showManualDialog = false
                viewModel.connectManualIp(ip, onDeviceConnected)
            },
            onDismiss = { showManualDialog = false },
        )
    }

    connectError?.let { error ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissError() },
            title = { Text(stringResource(R.string.connection_failed)) },
            text = {
                val res = error.errorRes ?: R.string.connection_failed
                Text(error.errorArgument?.let { stringResource(res, it) } ?: stringResource(res))
            },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissError() }) { Text(stringResource(R.string.ok)) }
            },
        )
    }

    Scaffold(
        topBar = {
            CompactHeader(
                title = stringResource(R.string.select_device_title),
                modifier = Modifier.statusBarsPadding(),
                onBack = onBack,
            )
        },
        floatingActionButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (showScanFab) {
                    SmallFloatingActionButton(
                        onClick = {
                            showScanFab = false
                            startScan()
                        },
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_wifi), contentDescription = stringResource(R.string.scan_devices))
                    }
                    SmallFloatingActionButton(
                        onClick = {
                            showScanFab = false
                            showManualDialog = true
                        },
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(painterResource(R.drawable.ic_pencil), contentDescription = stringResource(R.string.manual_ip_title))
                    }
                }
                FloatingActionButton(
                    onClick = { showScanFab = !showScanFab },
                    containerColor = colors.emberOrange,
                    contentColor = colors.onEmberOrange,
                ) {
                    Icon(
                        painterResource(if (showScanFab) R.drawable.ic_x else R.drawable.ic_plus),
                        contentDescription = stringResource(if (showScanFab) R.string.close_device_options else R.string.add_device),
                    )
                }
            }
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
        ) {
            if (scanning) {
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.padding(bottom = 4.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text(
                            stringResource(R.string.scanning_network),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { viewModel.stopNetworkScan() }) {
                            Text(stringResource(R.string.cancel))
                        }
                    }
                }
            }

            if (!scanning) {
                item {
                    if (discoveredDevices.isEmpty()) {
                        Text(stringResource(R.string.device_scan_empty))
                    }
                    TextButton(onClick = startScan, enabled = connectingUuid == null) {
                        ButtonIcon(R.drawable.ic_refresh)
                        Text(stringResource(R.string.device_scan_again))
                    }
                }
            }

            // §8 — Live-discovered devices not yet in the saved list
            val newlyFound = discoveredDevices.filter { found -> devices.none { it.uuid == found.uuid && it.uuid.isNotEmpty() } }
            if (newlyFound.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.device_found_on_network),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                items(newlyFound, key = { "disc_${it.uuid.ifBlank { it.ip }}" }) { found ->
                    DiscoveredDeviceCard(
                        device = found,
                        isConnecting = connectingUuid == found.ip,
                        onAdd = { viewModel.connectManualIp(found.ip, onDeviceConnected, rowKey = found.ip) },
                    )
                }
                item { HorizontalDivider(Modifier.padding(vertical = 4.dp)) }
            }

            items(devices, key = { it.uuid }) { device ->
                DeviceCard(
                    device = device,
                    isConnecting = connectingUuid == device.uuid,
                    isSelected = selectedUuid == device.uuid,
                    onConnect = { viewModel.switchToDevice(device, onDeviceConnected) },
                    onDelete = { viewModel.removeDevice(device.uuid) },
                )
            }

            item {
                OutlinedButton(
                    onClick = onAddNewDevice,
                    enabled = connectingUuid == null,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ButtonIcon(R.drawable.ic_plus)
                    Text(stringResource(R.string.add_new_device))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DeviceCard(
    device: KnownDevice,
    isConnecting: Boolean,
    isSelected: Boolean,
    onConnect: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = LocalGrillyColors.current
    var showDeleteConfirm by remember { mutableStateOf(false) }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.remove_device_confirm_title)) },
            text = { Text(stringResource(R.string.remove_device_confirm_body, device.name)) },
            confirmButton = {
                TextButton(onClick = { showDeleteConfirm = false; onDelete() }) {
                    Text(stringResource(R.string.remove), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(R.drawable.ic_grill)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(device.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        device.ip,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!isConnecting) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_trash),
                            contentDescription = stringResource(R.string.remove_device_named, device.name),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FirmwareBadge(device = device)
                if (device.firmwareVersion.isNotBlank()) {
                    Text(
                        "FW ${device.firmwareVersion}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (device.lastSeen > 0L) {
                    Text(
                        stringResource(
                            R.string.last_seen,
                            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                .format(Date(device.lastSeen)),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (isConnecting) {
                CircularProgressIndicator(Modifier.align(Alignment.End).size(24.dp), strokeWidth = 2.dp)
            } else {
                Button(
                    onClick = onConnect,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.emberOrange,
                        contentColor = colors.onEmberOrange,
                    ),
                ) {
                    ButtonIcon(if (isSelected) R.drawable.ic_check else R.drawable.ic_plug_connected)
                    Text(stringResource(if (isSelected) R.string.device_selected else R.string.connect))
                }
            }
        }
    }
}

@Composable
private fun DiscoveredDeviceCard(
    device: org.battlo.freegrilly.data.DiscoveredDevice,
    isConnecting: Boolean,
    onAdd: () -> Unit,
) {
    val colors = LocalGrillyColors.current
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconBadge(R.drawable.ic_grill)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(device.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    device.ip,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isConnecting) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            } else {
                Button(
                    onClick = onAdd,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.emberOrange,
                        contentColor = colors.onEmberOrange,
                    ),
                ) {
                    Text(stringResource(R.string.connect))
                }
            }
        }
    }
}

@Composable
private fun FirmwareBadge(device: KnownDevice) {
    val (label, containerColor) = when {
        device.capabilities.isNotEmpty() ->
            "Free-Grilly" to LocalGrillyColors.current.emberOrange.copy(alpha = 0.2f)
        device.firmwareVersion.isNotEmpty() ->
            "Grilleye" to MaterialTheme.colorScheme.surfaceVariant
        else -> return
    }
    Surface(
        shape = MaterialTheme.shapes.extraSmall,
        color = containerColor,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun ManualIpDialog(
    isConnecting: Boolean,
    onConnect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var ip by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.manual_ip_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.manual_ip_hint))
                OutlinedTextField(
                    value = ip,
                    onValueChange = { ip = it.trim() },
                    label = { Text(stringResource(R.string.device_ip_address)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done,
                    ),
                    placeholder = { Text("192.168.1.100") },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { if (ip.isNotBlank()) onConnect(ip) },
                enabled = ip.isNotBlank() && !isConnecting,
            ) {
                if (isConnecting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.connect))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}
