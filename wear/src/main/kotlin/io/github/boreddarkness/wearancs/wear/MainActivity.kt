package io.github.boreddarkness.wearancs.wear

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Chip
import androidx.wear.compose.material.ChipDefaults
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text

class MainActivity : ComponentActivity() {

    private val permissions = arrayOf(
        Manifest.permission.BLUETOOTH_ADVERTISE,
        Manifest.permission.BLUETOOTH_CONNECT,
        Manifest.permission.POST_NOTIFICATIONS,
    )

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        // Notifications are optional for the link itself; Bluetooth permissions are not.
        val bluetoothGranted = results.filterKeys { it != Manifest.permission.POST_NOTIFICATIONS }.values.all { it }
        if (bluetoothGranted) {
            AncsService.start(this)
        } else {
            BridgeState.log("Bluetooth permissions denied")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val status by BridgeState.status.collectAsState()
            val log by BridgeState.log.collectAsState()
            MaterialTheme {
                BridgeScreen(
                    status = status,
                    log = log,
                    onStart = ::startBridge,
                    onStop = { AncsService.stop(this) },
                )
            }
        }
    }

    private fun startBridge() {
        val missing = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) AncsService.start(this) else permissionLauncher.launch(missing.toTypedArray())
    }
}

@Composable
private fun BridgeScreen(
    status: BridgeState.Status,
    log: List<String>,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val running = status != BridgeState.Status.STOPPED && status != BridgeState.Status.ERROR
    ScalingLazyColumn {
        item {
            Text(
                text = status.name,
                color = statusColor(status),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Chip(
                onClick = if (running) onStop else onStart,
                label = { Text(if (running) "Stop" else "Start") },
                colors = if (running) ChipDefaults.secondaryChipColors() else ChipDefaults.primaryChipColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        items(log) { line ->
            Text(text = line, fontSize = 10.sp, modifier = Modifier.fillMaxWidth())
        }
    }
}

private fun statusColor(status: BridgeState.Status): Color = when (status) {
    BridgeState.Status.READY -> Color(0xFF7CD992)
    BridgeState.Status.ERROR -> Color(0xFFFF8A80)
    BridgeState.Status.STOPPED -> Color.LightGray
    else -> Color(0xFFFFD580)
}
