package com.example.obdlab

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.content.pm.PackageManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.Alignment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.obdlab.obd.BluetoothObdTransport
import com.example.obdlab.obd.ObdTransport
import com.example.obdlab.obd.EngineRpm
import com.example.obdlab.obd.UsbObdTransport
import com.example.obdlab.ui.theme.OBDLabTheme
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.example.obdlab.navigation.ObdDestination
import androidx.compose.foundation.verticalScroll
import com.example.obdlab.obd.DiagnosticSessionManager
import com.example.obdlab.obd.SimulationTransport
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.example.obdlab.obd.DiagnosticCommands
import com.example.obdlab.obd.CommunicationTest
import com.example.obdlab.storage.CommunicationRecordings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val USB_PERMISSION_ACTION = "com.example.obdlab.USB_PERMISSION"

class MainActivity : ComponentActivity() {
    private val connection = DiagnosticSessionManager()
    private val accelerator = AcceleratorRecordingState()
    private val usbManager by lazy { getSystemService(Context.USB_SERVICE) as UsbManager }
    private var permissionResult by mutableStateOf<UsbDevice?>(null)
    private var permissionMessage by mutableStateOf<String?>(null)

    private val usbPermissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != USB_PERMISSION_ACTION) return
            @Suppress("DEPRECATION")
            val device = if (Build.VERSION.SDK_INT >= 33)
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            else intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                permissionResult = device
                permissionMessage = null
            } else {
                permissionMessage = "USB permission denied"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val filter = IntentFilter(USB_PERMISSION_ACTION)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(permissionReceiver(), filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(permissionReceiver(), filter)
        }
        setContent {
            OBDLabTheme {
                ObdTerminal(
                    connection = connection,
                    accelerator = accelerator,
                    devices = usbManager.deviceList.values.toList(),
                    permissionDevice = permissionResult,
                    permissionMessage = permissionMessage,
                    refresh = { usbManager.deviceList.values.toList() },
                    requestPermission = { device ->
                        permissionResult = null
                        permissionMessage = null
                        val intent = Intent(USB_PERMISSION_ACTION).setPackage(packageName)
                        val pending = PendingIntent.getBroadcast(
                            this, 0, intent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                        )
                        usbManager.requestPermission(device, pending)
                    },
                    createTransport = { UsbObdTransport(applicationContext, it) }
                )
            }
        }
    }

    private fun permissionReceiver(): BroadcastReceiver = usbPermissionReceiver

    override fun onDestroy() {
        unregisterReceiver(usbPermissionReceiver)
        connection.close()
        super.onDestroy()
    }
}


private data class TerminalEntry(
    val id: Int, val kind: String, val value: String, val timestamp: String,
    val elapsedMs: Long? = null,
) {
    val timing: String get() = elapsedMs?.let { " (${it} ms)" } ?: ""
}

@Composable
private fun ObdTerminal(
    connection: DiagnosticSessionManager,
    accelerator: AcceleratorRecordingState,
    devices: List<UsbDevice>,
    permissionDevice: UsbDevice?,
    permissionMessage: String?,
    refresh: () -> List<UsbDevice>,
    requestPermission: (UsbDevice) -> Unit,
    createTransport: (UsbDevice) -> UsbObdTransport,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val btManager = remember { context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager }
    var usbDevices by remember { mutableStateOf(devices) }
    var selectedUsb by remember { mutableStateOf<UsbDevice?>(null) }
    var paired by remember { mutableStateOf(emptyList<android.bluetooth.BluetoothDevice>()) }
    var btMessage by remember { mutableStateOf("") }
    val sessionBusy by connection.busy.collectAsState()
    var communicationTestRunning by remember { mutableStateOf(false) }
    val busy = sessionBusy || communicationTestRunning
    val state by connection.state.collectAsState()
    val connected = state is DiagnosticSessionManager.State.Connected
    val discovery = remember { DiscoveryState() }
    val faultLog = remember { FaultLogState() }
    val backStack = rememberNavBackStack(ObdDestination.Home)
    val screen = backStack.last()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var engineRpm by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(screen, state, lifecycle) {
        engineRpm = null
        if (screen != ObdDestination.Home || state !is DiagnosticSessionManager.State.Connected) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            try {
                while (isActive) {
                    if (!connection.busy.value && connection.state.value == state) {
                        // Finish an in-flight ELM transaction before releasing the session.
                        // Cancelling mid-response would leave unread bytes in the transport.
                        val sample = withContext(NonCancellable) {
                            try {
                                connection.exclusive { EngineRpm.decode(command("010C")) }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                        }
                        engineRpm = sample
                    }
                    delay(1000)
                }
            } finally {
                engineRpm = null
            }
        }
    }
    fun goBack() {
        if (screen == ObdDestination.Accelerator) {
            if (accelerator.running.value) {
                accelerator.stopRequested.value = true
                return
            }
            if (accelerator.saving.value) return
        }
        if (!busy && !communicationTestRunning && !connection.busy.value && backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }
    var commandText by remember { mutableStateOf("ATI") }
    var nextId by remember { mutableIntStateOf(0) }
    val entries = remember { mutableStateListOf<TerminalEntry>() }
    fun record(kind: String, value: String, elapsedMs: Long? = null) {
        entries.add(TerminalEntry(nextId++, kind, value,
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date()), elapsedMs))
    }

    @SuppressLint("MissingPermission")
    fun refreshBluetooth() {
        if (Build.VERSION.SDK_INT >= 31 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            btMessage = "Bluetooth permission required"
            return
        }
        val adapter = btManager.adapter
        paired = if (adapter?.isEnabled == true) adapter.bondedDevices.orEmpty().sortedBy { it.name ?: it.address } else emptyList()
        btMessage = when {
            adapter == null -> "Bluetooth unavailable"
            !adapter.isEnabled -> "Enable Bluetooth in Android settings"
            paired.isEmpty() -> "No paired Bluetooth devices"
            else -> ""
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) refreshBluetooth() else btMessage = "Bluetooth permission denied"
    }

    suspend fun connect(candidate: ObdTransport, label: String, commands: List<String>) {
        entries.clear()
        record("status", "Connecting to " + label)
        try {
            connection.connect(candidate, label, commands) { cmd, response ->
                record("command", cmd)
                record("response", response)
            }
            record("status", "Adapter connected")
        } catch (error: Exception) {
            record("error", "Connection failed: " + error.message)
        }
    }

    fun send(cmd: String) {
        if (!connected || busy || communicationTestRunning || connection.busy.value || cmd.isBlank()) return
        if (!DiagnosticCommands.isAllowed(cmd)) {
            record("error", "Command not in read-only console allowlist")
            return
        }
        keyboard?.hide()
        scope.launch {
            record("command", cmd)
            try {
                val response = connection.exclusive { command(cmd) }
                record("response", response.ifEmpty { "(empty response)" })
                if (cmd.equals("010C", ignoreCase = true)) {
                    val rpm = EngineRpm.decode(response)
                    if (rpm != null) record("status", "Engine speed: " + rpm + " RPM")
                    else record("status", "No valid engine RPM data")
                }
            } catch (error: Exception) {
                record("error", cmd + ": " + (error.message ?: "Unknown error"))
            }
        }
    }

    fun runCommunicationTest() {
        if (!connected || busy || connection.busy.value || communicationTestRunning) return
        keyboard?.hide()
        communicationTestRunning = true
        scope.launch {
            try {
                connection.exclusive {
                    val file = CommunicationRecordings(context.filesDir).start()
                    fun persist(kind: String, value: String, elapsedMs: Long?) {
                        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", Locale.ROOT).format(Date())
                        CommunicationRecordings.append(file, timestamp, kind, value, elapsedMs)
                        record(kind, value, elapsedMs)
                    }
                    persist("status", connection.state.value.description, null)
                    record("status", "Recording: ${file.name}")
                    CommunicationTest.run(
                        request = { cmd, partial ->
                            commandWithDeadline(cmd, CommunicationTest.COMMAND_TIMEOUT_MS, partial)
                        },
                        log = { kind, value, elapsedMs -> persist(kind, value, elapsedMs) },
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                record("error", "Communication test stopped: ${error.message ?: "Unknown error"}")
            } finally {
                communicationTestRunning = false
            }
        }
    }

    LaunchedEffect(permissionDevice) {
        val device = permissionDevice ?: return@LaunchedEffect
        if (device.deviceId == selectedUsb?.deviceId && !connected && !busy) {
            connect(createTransport(device), "USB: " + device.deviceName, listOf("ATE0", "ATI", "STI", "ATDPN"))
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (screen != ObdDestination.Console) {
            Text(
                "OBD LAB",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
            )
            if (screen != ObdDestination.Home) {
                Text(
                    state.description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (screen != ObdDestination.Home &&
                screen != ObdDestination.Accelerator
            ) {
                OutlinedButton(
                    enabled = !busy,
                    onClick = { goBack() }
                ) {
                    Text("Home")
                }
            }
            HorizontalDivider()
        }
        NavDisplay(
            backStack = backStack,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onBack = { goBack() },
            entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator()),
            entryProvider = entryProvider {
        entry<ObdDestination.Home> {
            AutomotiveHome(state, busy, engineRpm) { destination -> backStack.add(destination) }
        }
        entry<ObdDestination.Discovery> { VehicleDiscoveryScreen(connection, discovery) }
        entry<ObdDestination.FaultCodes> { FaultCodesScreen(connection, faultLog) }
        entry<ObdDestination.Recordings> { RecordedFilesScreen() }
        entry<ObdDestination.Accelerator> {
            AcceleratorDiagnosticsScreen(
                connection = connection,
                recording = accelerator,
                onBack = { goBack() }
            )
        }
        entry<ObdDestination.Connection> { Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (connected) {
                Button(enabled = !busy, onClick = { scope.launch { connection.disconnect() } }) { Text("Disconnect") }
            }
            OutlinedButton(enabled = !busy && !connected, onClick = {
                scope.launch { connect(SimulationTransport(), "Simulation (synthetic data)", listOf("ATE0", "ATI")) }
            }) { Text("Connect simulator") }
            OutlinedButton(enabled = !busy && !connected, onClick = {
                scope.launch { connect(SimulationTransport(focus2007 = true), "Simulation (Focus 2007 replay)", listOf("ATE0", "ATI")) }
            }) { Text("Connect Focus 2007 replay") }
            Text("Devices", style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground)
            Text("USB adapters", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = { usbDevices = refresh() }, enabled = !busy) {
                Text("Refresh USB devices")
            }
            if (usbDevices.isEmpty()) Text("No USB devices detected")
            usbDevices.forEach { device ->
                OutlinedButton(enabled = !busy && !connected, onClick = {
                    selectedUsb = device
                    requestPermission(device)
                }) {
                    Text("Connect USB " + device.vendorId.toString(16) + ":" + device.productId.toString(16))
                }
            }
            permissionMessage?.let { Text(it) }
            HorizontalDivider()
            Text("Bluetooth Classic", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(enabled = !busy, onClick = {
                if (Build.VERSION.SDK_INT >= 31 &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                    permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                else refreshBluetooth()
            }) { Text("Show paired devices") }
            if (btMessage.isNotEmpty()) Text(btMessage)
            paired.forEach { device ->
                @SuppressLint("MissingPermission")
                val label = (device.name ?: "Unnamed") + " (" + device.address + ")"
                OutlinedButton(enabled = !busy && !connected, onClick = {
                    scope.launch { connect(BluetoothObdTransport(device), "Bluetooth: " + label, listOf("ATE0", "ATI", "ATDPN")) }
                }) { Text("Connect " + label) }
            }
        }
        }
        entry<ObdDestination.Console> {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = !busy, onClick = { goBack() }) { Text("Home") }
                Text("Diagnostic Console", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("OBD diagnostic log", entries.joinToString("\n") {
                        // Escape line endings so each log entry is identifiable on paste.
                        val raw = it.value.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n")
                        "${it.timestamp} ${it.kind}${it.timing}: $raw"
                    }))
                }, enabled = entries.isNotEmpty()) { Text("Copy") }
            }
            Text(if (connected) "Adapter connected" else state.description, color = MaterialTheme.colorScheme.secondary, maxLines = 1)
            if (!connected) Text("Connect an adapter or simulator to send commands.")
            OutlinedButton(
                enabled = connected && !busy,
                onClick = { runCommunicationTest() },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (communicationTestRunning) "Communication test running…" else "Communication test") }
            HorizontalDivider()
            val listState = rememberLazyListState()
            LaunchedEffect(entries.size) {
                if (entries.isNotEmpty()) listState.animateScrollToItem(entries.lastIndex)
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(entries, key = { it.id }) { entry ->
                    val color = when (entry.kind) {
                        "command" -> MaterialTheme.colorScheme.primary
                        "error", "partial response" -> MaterialTheme.colorScheme.error
                        "status" -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.onBackground
                    }
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text("${entry.timestamp} ${entry.kind.uppercase()}${entry.timing}", style = MaterialTheme.typography.labelSmall, color = color)
                        Text(entry.value.replace("\r\n", "\n").replace('\r', '\n'), color = color, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace)
                    }
                }
            }
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DiagnosticCommands.presets.forEach { cmd ->
                    OutlinedButton(enabled = connected && !busy, onClick = { send(cmd) }) {
                        Text(cmd)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = commandText,
                onValueChange = { commandText = it },
                label = { Text("Adapter command") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send(commandText.trim()) }),
                modifier = Modifier.weight(1f)
            )
            Button(
                enabled = connected && !busy && commandText.isNotBlank(),
                onClick = { send(commandText.trim()) },
                modifier = Modifier.wrapContentWidth()
            ) { Text(if (busy) "Working…" else "Send") }
            }
            }
        }
            }
        )
    }
}


@Composable
private fun AutomotiveHome(
    state: DiagnosticSessionManager.State,
    busy: Boolean,
    engineRpm: Int?,
    navigate: (ObdDestination) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val connected = state is DiagnosticSessionManager.State.Connected
    val statusColor = if (state is DiagnosticSessionManager.State.Lost) colors.error
        else if (connected) colors.primary else colors.onSurfaceVariant
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Vehicle dashboard", style = MaterialTheme.typography.headlineMedium)
        Card(colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("DIAGNOSTIC LINK", style = MaterialTheme.typography.labelMedium, color = colors.primary)
                Text(state.description, style = MaterialTheme.typography.titleLarge, color = statusColor)
                Text(if (connected) "Adapter ready for diagnostic requests"
                    else "Connect a vehicle adapter or use the simulator.",
                    color = colors.onSurfaceVariant)
                Button(onClick = { navigate(ObdDestination.Connection) }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth()) {
                    Text(if (connected) "Manage connection" else "Connect adapter")
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("ENGINE SPEED", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(116.dp)) {
                    val diameter = minOf(size.width * 0.8f, size.height * 1.65f)
                    val origin = androidx.compose.ui.geometry.Offset((size.width - diameter) / 2f, 8.dp.toPx())
                    drawArc(colors.outline, 180f, 180f, false, origin,
                        androidx.compose.ui.geometry.Size(diameter, diameter),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                    if (connected && engineRpm != null) {
                        val sweep = 180f * (engineRpm / 6000f).coerceIn(0f, 1f)
                        if (sweep > 0f) drawArc(colors.primary, 180f, sweep, false, origin,
                            androidx.compose.ui.geometry.Size(diameter, diameter),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(5.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
                    }
                    for (i in 0..12) {
                        val angle = Math.PI + i * Math.PI / 12
                        val radius = diameter / 2
                        val center = origin + androidx.compose.ui.geometry.Offset(radius, radius)
                        val direction = androidx.compose.ui.geometry.Offset(kotlin.math.cos(angle).toFloat(), kotlin.math.sin(angle).toFloat())
                        drawLine(colors.onSurfaceVariant, center + direction * (radius - 10.dp.toPx()),
                            center + direction * (radius - (if (i % 3 == 0) 22.dp else 15.dp).toPx()), 2.dp.toPx())
                    }
                }
                Text(if (connected && engineRpm != null) "$engineRpm RPM" else "— RPM", style = MaterialTheme.typography.headlineLarge, color = colors.primary)
                Text(if (!connected) "Connect an adapter to read engine speed" else if (engineRpm == null) "Waiting for valid RPM data" else "Live PID 010C • gauge 0–6000 RPM", style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
        }
        Text("Diagnostic tools", style = MaterialTheme.typography.titleLarge)
        DashboardTile("Vehicle discovery", "Inspect supported PIDs and ECU capabilities", "01") { navigate(ObdDestination.Discovery) }
        DashboardTile("Fault codes", "Read diagnostic trouble codes", "02") { navigate(ObdDestination.FaultCodes) }
        DashboardTile("Accelerator diagnostics", "Record and inspect pedal signals", "03") { navigate(ObdDestination.Accelerator) }
        DashboardTile("Diagnostic console", "Raw AT and OBD-II commands", "04") { navigate(ObdDestination.Console) }
        DashboardTile("Recorded files", "Review saved diagnostic recordings", "05") { navigate(ObdDestination.Recordings) }
    }
}

@Composable
private fun DashboardTile(title: String, subtitle: String, index: String, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(index, color = MaterialTheme.colorScheme.primary, fontFamily = FontFamily.Monospace)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}
