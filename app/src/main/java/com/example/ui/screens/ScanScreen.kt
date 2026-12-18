package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.VpnProfileEntity
import com.example.data.model.ScanMode
import com.example.data.model.ScanResultItem
import com.example.scanner.ScannerUiState
import com.example.ui.theme.LocalVortexColors
import com.example.ui.theme.VortexMonoFont

@Composable
fun ScanScreen(
    scannerState: ScannerUiState,
    activeProfile: VpnProfileEntity?,
    onUpdateTargets: (String) -> Unit,
    onUpdateSni: (String) -> Unit,
    onUpdateMode: (ScanMode) -> Unit,
    onUpdateConcurrency: (Int) -> Unit,
    onUpdateTimeout: (Int) -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onClearResults: () -> Unit,
    onApplyBest: () -> Unit,
    onApplyResult: (ScanResultItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val extraColors = LocalVortexColors.current
    val progress = if (scannerState.totalTargets > 0) {
        scannerState.completedTargets.toFloat() / scannerState.totalTargets.toFloat()
    } else 0f

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Active Obfuscation Parameters Inheritance Card
        item {
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Radar,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "AmneziaWG Async Scanner",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        if (activeProfile != null) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = activeProfile.protocol.shortTag,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = VortexMonoFont,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }

                    if (activeProfile != null) {
                        Text(
                            text = "Obfuscation: Jc=${activeProfile.jc}  Jmin=${activeProfile.jmin}..${activeProfile.jmax}  S1=${activeProfile.s1}  S2=${activeProfile.s2}  Jitter=${activeProfile.jitterMs}ms  Decoy=${if (activeProfile.decoyEnabled) "ON" else "OFF"}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = VortexMonoFont,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Scan Mode Chips
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ScanMode.entries) { mode ->
                            FilterChip(
                                selected = scannerState.mode == mode,
                                onClick = { onUpdateMode(mode) },
                                label = { Text(mode.displayName) },
                                modifier = Modifier.testTag("scan_mode_${mode.name}")
                            )
                        }
                    }

                    OutlinedTextField(
                        value = scannerState.targetInput,
                        onValueChange = onUpdateTargets,
                        label = { Text("Targets (IP:Port, CIDR/24:Port, Host:Port|SNI)") },
                        minLines = 3,
                        maxLines = 5,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = VortexMonoFont),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scanner_targets_input")
                    )

                    OutlinedTextField(
                        value = scannerState.sniHost,
                        onValueChange = onUpdateSni,
                        label = { Text("Default SNI / Host") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = VortexMonoFont),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("scanner_sni_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Parallel Coroutines: ${scannerState.concurrency}",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = VortexMonoFont
                            )
                            Slider(
                                value = scannerState.concurrency.toFloat(),
                                onValueChange = { onUpdateConcurrency(it.toInt()) },
                                valueRange = 1f..24f
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Timeout: ${scannerState.timeoutMs} ms",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = VortexMonoFont
                            )
                            Slider(
                                value = scannerState.timeoutMs.toFloat(),
                                onValueChange = { onUpdateTimeout(it.toInt()) },
                                valueRange = 500f..4500f
                            )
                        }
                    }

                    // Primary Scanner Action Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (scannerState.isScanning) {
                            Button(
                                onClick = onStopScan,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("scanner_stop_button")
                            ) {
                                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Stop Scan")
                            }
                        } else {
                            Button(
                                onClick = onStartScan,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("scanner_start_button")
                            ) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (scannerState.results.isEmpty()) "Start Scan" else "Restart Scan")
                            }
                        }

                        OutlinedButton(
                            onClick = onApplyBest,
                            enabled = scannerState.aliveCount > 0,
                            modifier = Modifier.testTag("scanner_apply_best_button")
                        ) {
                            Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Apply Best")
                        }

                        IconButton(
                            onClick = onClearResults,
                            enabled = !scannerState.isScanning && scannerState.results.isNotEmpty(),
                            modifier = Modifier.testTag("scanner_clear_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteSweep,
                                contentDescription = "Clear scan results",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Live Progress & Status
                    if (scannerState.isScanning || scannerState.totalTargets > 0) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = scannerState.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        if (scannerState.totalTargets > 0) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${scannerState.completedTargets}/${scannerState.totalTargets} • ${scannerState.aliveCount} OK",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = VortexMonoFont,
                                color = extraColors.success
                            )
                        }
                    }
                }
            }
        }

        // Empty state
        if (scannerState.results.isEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Radar,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No scan results yet",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Tap Start Scan to asynchronously test endpoints using Kotlin Coroutines and your active AmneziaWG obfuscation settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(scannerState.results, key = { it.id }) { item ->
                ScanResultCard(
                    item = item,
                    onApply = { onApplyResult(item) }
                )
            }
        }
    }
}

@Composable
private fun ScanResultCard(
    item: ScanResultItem,
    onApply: () -> Unit
) {
    val extraColors = LocalVortexColors.current
    val rttColor = when {
        !item.reachable -> MaterialTheme.colorScheme.error
        item.rttMs < 120 -> extraColors.success
        item.rttMs < 260 -> extraColors.warning
        else -> MaterialTheme.colorScheme.error
    }

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (item.reachable) rttColor.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${item.host}:${item.port}",
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = VortexMonoFont,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = rttColor.copy(alpha = 0.16f)
                    ) {
                        Text(
                            text = if (item.reachable) "${item.rttMs} ms" else "FAIL",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = VortexMonoFont,
                            fontWeight = FontWeight.Bold,
                            color = rttColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "${item.protocolTag} • Jitter ${item.jitterMs}ms • Loss ${item.packetLossPercent}%",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = VortexMonoFont,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = item.signalDetail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = onApply,
                modifier = Modifier.testTag("apply_scan_${item.host}_${item.port}")
            ) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Apply")
            }
        }
    }
}
