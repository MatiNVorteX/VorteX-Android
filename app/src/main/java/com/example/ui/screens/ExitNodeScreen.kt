package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ExitNodeEntity
import com.example.data.local.VortexSettings
import com.example.data.model.ChainVerificationResult
import com.example.data.model.ExitNodeType
import com.example.ui.theme.LocalVortexColors
import com.example.ui.theme.VortexMonoFont

@Composable
fun ExitNodeScreen(
    settings: VortexSettings,
    exitNodes: List<ExitNodeEntity>,
    isVerifying: Boolean,
    verificationResult: ChainVerificationResult?,
    onToggleExitNodeEnabled: (Boolean) -> Unit,
    onSelectExitNode: (Long) -> Unit,
    onSaveExitNode: (ExitNodeEntity) -> Unit,
    onDeleteExitNode: (Long) -> Unit,
    onVerifyChain: (ExitNodeEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val extraColors = LocalVortexColors.current
    var editingNode by remember { mutableStateOf<ExitNodeEntity?>(null) }
    var showEditorDialog by remember { mutableStateOf(false) }

    val selectedNode = exitNodes.firstOrNull { it.id == settings.selectedExitNodeId }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Strict Fail-Closed Header Card
        item {
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    1.dp,
                    if (settings.exitNodeEnabled) extraColors.accentIndigo.copy(alpha = 0.6f)
                    else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Hub,
                            contentDescription = null,
                            tint = extraColors.accentIndigo,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Exit Node Chaining", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Strict fail-closed mode • Zero silent fallback",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.exitNodeEnabled,
                            onCheckedChange = onToggleExitNodeEnabled,
                            modifier = Modifier.testTag("exit_node_master_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                editingNode = null
                                showEditorDialog = true
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_exit_node_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add Exit Node")
                        }

                        OutlinedButton(
                            onClick = { selectedNode?.let(onVerifyChain) },
                            enabled = selectedNode != null && !isVerifying,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("verify_chain_button")
                        ) {
                            if (isVerifying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Filled.NetworkCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Verify Egress IP")
                        }
                    }
                }
            }
        }

        // Verification Result Banner (Success or Explicit Chain Error)
        item {
            AnimatedVisibility(visible = verificationResult != null) {
                verificationResult?.let { res ->
                    val bgColor = if (res.success) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.errorContainer
                    }
                    val borderColor = if (res.success) extraColors.success else MaterialTheme.colorScheme.error
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = bgColor,
                        border = BorderStroke(1.dp, borderColor),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chain_verification_banner")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = if (res.success) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                                    contentDescription = null,
                                    tint = borderColor,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (res.success) {
                                        "Chain Verified (${res.latencyMs ?: 0} ms)"
                                    } else {
                                        "Chain Failed — Strict No-Fallback Enforced"
                                    },
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                            if (res.success) {
                                Text(
                                    text = "Entry IP: ${res.entryIp ?: "—"}  →  Exit Egress IP: ${res.egressIp ?: "—"}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontFamily = VortexMonoFont
                                )
                            } else {
                                Text(
                                    text = res.errorMessage ?: "Unknown exit node error.",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = VortexMonoFont,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }
        }

        // Exit Nodes List
        if (exitNodes.isEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(32.dp)
                        )
                        Text("No Exit Nodes Configured", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Add a SOCKS5 relay, HTTP CONNECT relay, or 2nd-Hop AmneziaWG/WireGuard Exit Node to chain egress traffic on top of your active tunnel.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(exitNodes, key = { it.id }) { node ->
                val isSelected = node.id == settings.selectedExitNodeId
                ExitNodeCard(
                    node = node,
                    selected = isSelected,
                    onSelect = { onSelectExitNode(node.id) },
                    onVerify = { onVerifyChain(node) },
                    onEdit = {
                        editingNode = node
                        showEditorDialog = true
                    },
                    onDelete = { onDeleteExitNode(node.id) }
                )
            }
        }
    }

    if (showEditorDialog) {
        ExitNodeEditorDialog(
            initial = editingNode,
            onDismiss = { showEditorDialog = false },
            onSave = { node ->
                onSaveExitNode(node)
                showEditorDialog = false
            }
        )
    }
}

@Composable
private fun ExitNodeCard(
    node: ExitNodeEntity,
    selected: Boolean,
    onSelect: () -> Unit,
    onVerify: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .testTag("exit_node_card_${node.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = selected, onClick = onSelect)
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = node.label,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = node.regionCode.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = VortexMonoFont,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "${node.type.displayName} • ${node.addressDisplay}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = VortexMonoFont,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!node.lastVerifiedIp.isNullOrBlank()) {
                    Text(
                        text = "Last Egress IP: ${node.lastVerifiedIp} (${node.lastLatencyMs ?: 0} ms)",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = VortexMonoFont,
                        color = LocalVortexColors.current.success
                    )
                }
            }
            IconButton(onClick = onVerify) {
                Icon(
                    imageVector = Icons.Filled.NetworkCheck,
                    contentDescription = stringResource(R.string.action_verify_chain),
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onEdit) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = "Edit Exit Node",
                    modifier = Modifier.size(20.dp)
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = "Delete Exit Node",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ExitNodeEditorDialog(
    initial: ExitNodeEntity?,
    onDismiss: () -> Unit,
    onSave: (ExitNodeEntity) -> Unit
) {
    var label by remember { mutableStateOf(initial?.label ?: "") }
    var region by remember { mutableStateOf(initial?.regionCode ?: "DE") }
    var type by remember { mutableStateOf(initial?.type ?: ExitNodeType.SOCKS5_RELAY) }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var portText by remember { mutableStateOf((initial?.port ?: 1080).toString()) }
    var username by remember { mutableStateOf(initial?.username ?: "") }
    var password by remember { mutableStateOf(initial?.password ?: "") }
    var peerKey by remember { mutableStateOf(initial?.peerPublicKey ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "New Exit Node" else "Edit Exit Node") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ExitNodeType.entries) { candidate ->
                        FilterChip(
                            selected = type == candidate,
                            onClick = { type = candidate },
                            label = { Text(candidate.displayName) }
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text("Label") },
                        placeholder = { Text("Frankfurt Exit") },
                        singleLine = true,
                        modifier = Modifier.weight(2f)
                    )
                    OutlinedTextField(
                        value = region,
                        onValueChange = { region = it.take(4) },
                        label = { Text("Region") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("Host / IP") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = VortexMonoFont),
                        modifier = Modifier.weight(2f)
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit) },
                        label = { Text("Port") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = VortexMonoFont),
                        modifier = Modifier.weight(1f)
                    )
                }
                if (type == ExitNodeType.SOCKS5_RELAY || type == ExitNodeType.HTTP_CONNECT_RELAY) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Username (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = peerKey,
                        onValueChange = { peerKey = it },
                        label = { Text("2nd-Hop Peer PublicKey (Base64)") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = VortexMonoFont),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = label.isNotBlank() && host.isNotBlank(),
                onClick = {
                    val port = portText.toIntOrNull()?.coerceIn(1, 65535) ?: 1080
                    onSave(
                        ExitNodeEntity(
                            id = initial?.id ?: 0L,
                            label = label.trim(),
                            regionCode = region.trim().ifBlank { "EU" },
                            typeName = type.name,
                            host = host.trim(),
                            port = port,
                            username = username.trim(),
                            password = password.trim(),
                            peerPublicKey = peerKey.trim(),
                            lastVerifiedIp = initial?.lastVerifiedIp,
                            lastLatencyMs = initial?.lastLatencyMs
                        )
                    )
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
