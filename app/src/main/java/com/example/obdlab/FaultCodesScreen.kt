package com.example.obdlab

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.obdlab.obd.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class FaultLogState {
    var source by mutableStateOf("")
    var status by mutableStateOf("Connect an adapter and scan fault codes.")
    var results by mutableStateOf(emptyList<FaultResponse.Result>())
    val raw = mutableStateListOf<String>()
}

@Composable
fun FaultCodesScreen(connection: DiagnosticSessionManager, log: FaultLogState) {
    val state by connection.state.collectAsState()
    val busy by connection.busy.collectAsState()
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Fault codes", style = MaterialTheme.typography.headlineSmall)
        Text(log.status)
        if (log.source.isNotEmpty()) Text("Scan source: ${log.source}")
        Button(enabled = state is DiagnosticSessionManager.State.Connected && !busy && !running,
            onClick = {
                running = true
                log.source = state.description
                log.results = emptyList()
                log.raw.clear()
                log.status = "Scanning…"
                scope.launch {
                    try {
                        connection.exclusive {
                            suspend fun request(cmd: String): String {
                                log.raw.add("TX: $cmd")
                                val response = command(cmd)
                                log.raw.add("RX: $response")
                                return response
                            }
                            try {
                                for (cmd in listOf("ATE0", "ATS1", "ATH1")) {
                                    check(request(cmd).lineSequence().any { it.trim() == "OK" }) { "Adapter rejected $cmd" }
                                }
                                // Trigger automatic protocol selection before querying ATDPN.
                                request("0100")
                                val protocol = request("ATDPN").trim().uppercase()
                                if (protocol !in setOf("6","7","8","9","A6","A7","A8","A9")) {
                                    log.status = "Unsupported or unknown protocol; CAN decoding only."
                                    return@exclusive
                                }
                                for (service in FaultService.entries) {
                                    log.results = log.results + FaultResponse.parse(service, request(service.request))
                                }
                                log.status = if (log.results.any { it.issues.isNotEmpty() })
                                    "Scan complete with incomplete or unsupported responses."
                                else "Scan complete."
                            } finally {
                                check(request("ATH0").lineSequence().any { it.trim() == "OK" }) { "Could not restore headers" }
                            }
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { log.status = "Scan stopped: ${e.message}" }
                    finally { running = false }
                }
            }, modifier = Modifier.fillMaxWidth()) { Text("Scan fault codes") }
        for (result in log.results) {
            HorizontalDivider()
            Text("${result.service.label} (service ${result.service.request})", style = MaterialTheme.typography.titleMedium)
            for (reply in result.replies) {
                Text("ECU ${reply.responder}")
                if (reply.codes.isEmpty()) Text("ECU reported zero codes")
                for (code in reply.codes) Text(if (code == "P0172") "$code — System Too Rich (Bank 1)" else code)
            }
            for (issue in result.issues) Text(issue, color = MaterialTheme.colorScheme.error)
        }
        if (log.raw.isNotEmpty()) {
            HorizontalDivider()
            Text("Raw communication", style = MaterialTheme.typography.titleMedium)
            log.raw.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
