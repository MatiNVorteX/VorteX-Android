package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.config.WgConfigParser
import com.example.crypto.VortexCrypto
import com.example.data.local.VpnProfileEntity
import com.example.data.local.VortexSettings
import com.example.data.model.LogEntry
import com.example.data.model.LogLevel
import com.example.data.model.ProtocolType
import com.example.data.model.ThemePreference
import com.example.ui.theme.LocalVortexColors
import com.example.ui.theme.VortexMonoFont
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ConfigScreen(
    profiles: List<VpnProfileEntity>,
    activeProfile: VpnProfileEntity?,
    settings: VortexSettings,
    logs: List<LogEntry>,
    onSelectProfile: (Long) -> Unit,
    onCreateProfile: (ProtocolType) -> Unit,
    onSaveProfile: (VpnProfileEntity) -> Unit,
    onDeleteProfile: (Long) -> Unit,
    onImportRawConfig: (String, String) -> Result<VpnProfileEntity>,
    onGenerateKeys: () -> VortexCrypto.KeyPair,
    onSetTheme: (ThemePreference) -> Unit,
    onClearLogs: () -> Unit,
    onShowMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val extraColors = LocalVortexColors.current

    var draft by remember(activeProfile?.id) {
        mutableStateOf(activeProfile ?: VpnProfileEntity(name = "New Profile"))
    }
    LaunchedEffect(activeProfile) {
        if (activeProfile != null && activeProfile.id == draft.id) {
            // Sync externally updated endpoint (e.g. applied from Scanner)
            if (activeProfile.endpointHost != draft.endpointHost || activeProfile.endpointPort != draft.endpointPort) {
                draft = draft.copy(
                    endpointHost = activeProfile.endpointHost,
                    endpointPort = activeProfile.endpointPort
                )
            }
        } else if (activeProfile != null) {
            draft = activeProfile
        }
    }

    var showImportDialog by remember { mutableStateOf(false) }

    val validation = remember(draft) { WgConfigParser.validate(draft) }
    val derivedPublicKey = remember(draft.privateKey) {
        VortexCrypto.derivePublicKey(draft.privateKey)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Profile Switcher + Import/Export Bar
        item {
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "VPN Profiles",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { showImportDialog = true },
                            modifier = Modifier.testTag("config_import_button")
                        ) {
                            Icon(Icons.Filled.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Import .conf")
                        }
                        Spacer(Modifier.width(6.dp))
                        IconButton(
                            onClick = { onCreateProfile(ProtocolType.AMNEZIA_WG_3_1) },
                            modifier = Modifier.testTag("config_new_profile_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = stringResource(R.string.cd_add_profile)
                            )
                        }
                    }

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(profiles, key = { it.id }) { p ->
                            FilterChip(
                                selected = p.id == draft.id,
                                onClick = {
                                    onSelectProfile(p.id)
                                    draft = p
                                },
                                label = {
                                    Text(
                                        text = "${p.protocol.shortTag} • ${p.name}",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            )
                        }
                    }
                }
            }
        }

        // Protocol & Core Editor
        item {
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Protocol & Profile Identity", style = MaterialTheme.typography.titleSmall)

                    OutlinedTextField(
                        value = draft.name,
                        onValueChange = { draft = draft.copy(name = it) },
                        label = { Text("Profile Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("config_name_input")
                    )

                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ProtocolType.entries) { proto ->
                            FilterChip(
                                selected = draft.protocol == proto,
                                onClick = { draft = draft.copy(protocolName = proto.name) },
                                label = { Text(proto.displayName) },
                                modifier = Modifier.testTag("protocol_chip_${proto.name}")
                            )
                        }
                    }

                    if (draft.protocol == ProtocolType.LOCAL_PROXY) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = draft.localProxyHost,
                                onValueChange = { draft = draft.copy(localProxyHost = it) },
                                label = { Text("Bind Host") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = VortexMonoFont),
                                modifier = Modifier.weight(2f)
                            )
                            OutlinedTextField(
                                value = draft.localProxyPort.toString(),
                                onValueChange = {
                                    it.filter(Char::isDigit).toIntOrNull()?.let { port ->
                                        draft = draft.copy(localProxyPort = port)
                                    }
                                },
                                label = { Text("Port") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = VortexMonoFont),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else {
                        // Interface Keys & Endpoint
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = draft.privateKey,
                                onValueChange = { draft = draft.copy(privateKey = it.trim()) },
                                label = { Text("Interface PrivateKey (Base64)") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = VortexMonoFont),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    val pair = onGenerateKeys()
                                    draft = draft.copy(privateKey = pair.privateKeyBase64)
                                    onShowMessage("Generated fresh Curve25519 key pair")
                                },
                                modifier = Modifier.testTag("config_keygen_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Key,
                                    contentDescription = stringResource(R.string.cd_generate_keys)
                                )
                            }
                        }

                        if (!derivedPublicKey.isNullOrBlank()) {
                            Text(
                                text = "Derived PublicKey: $derivedPublicKey",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = VortexMonoFont,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedTextField(
                            value = draft.peerPublicKey,
                            onValueChange = { draft = draft.copy(peerPublicKey = it.trim()) },
                            label = { Text("Peer PublicKey (Base64)") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = VortexMonoFont),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("config_peer_pubkey_input")
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = draft.endpointHost,
                                onValueChange = { draft = draft.copy(endpointHost = it.trim()) },
                                label = { Text("Endpoint Host / IP") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = VortexMonoFont),
                                modifier = Modifier
                                    .weight(2f)
                                    .testTag("config_endpoint_host_input")
                            )
                            OutlinedTextField(
                                value = draft.endpointPort.toString(),
                                onValueChange = {
                                    it.filter(Char::isDigit).toIntOrNull()?.let { port ->
                                        draft = draft.copy(endpointPort = port)
                                    }
                                },
                                label = { Text("Port") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = VortexMonoFont),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = draft.addressCidr,
                                onValueChange = { draft = draft.copy(addressCidr = it) },
                                label = { Text("TUN Address") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = VortexMonoFont),
                                modifier = Modifier.weight(1.4f)
                            )
                            OutlinedTextField(
                                value = draft.mtu.toString(),
                                onValueChange = {
                                    it.filter(Char::isDigit).toIntOrNull()?.let { mtu ->
                                        draft = draft.copy(mtu = mtu)
                                    }
                                },
                                label = { Text("MTU") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = VortexMonoFont),
                                modifier = Modifier.weight(0.8f)
                            )
                        }

                        OutlinedTextField(
                            value = draft.dnsServers,
                            onValueChange = { draft = draft.copy(dnsServers = it) },
                            label = { Text("DNS Servers") },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = VortexMonoFont),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // AmneziaWG Obfuscation Parameters Card (1.0 / 1.5 / 2.0 / 3.1)
        if (draft.protocol.isAmnezia) {
            item {
                Card(
                    shape = MaterialTheme.shapes.medium,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "${draft.protocol.displayName} Obfuscation Parameters",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IntField("Jc", draft.jc, Modifier.weight(1f)) { draft = draft.copy(jc = it) }
                            IntField("Jmin", draft.jmin, Modifier.weight(1f)) { draft = draft.copy(jmin = it) }
                            IntField("Jmax", draft.jmax, Modifier.weight(1f)) { draft = draft.copy(jmax = it) }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IntField("S1", draft.s1, Modifier.weight(1f)) { draft = draft.copy(s1 = it) }
                            IntField("S2", draft.s2, Modifier.weight(1f)) { draft = draft.copy(s2 = it) }
                            IntField("Jitter (ms)", draft.jitterMs, Modifier.weight(1f)) { draft = draft.copy(jitterMs = it) }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LongField("H1", draft.h1, Modifier.weight(1f)) { draft = draft.copy(h1 = it) }
                            LongField("H2", draft.h2, Modifier.weight(1f)) { draft = draft.copy(h2 = it) }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LongField("H3", draft.h3, Modifier.weight(1f)) { draft = draft.copy(h3 = it) }
                            LongField("H4", draft.h4, Modifier.weight(1f)) { draft = draft.copy(h4 = it) }
                        }

                        if (draft.protocol != ProtocolType.AMNEZIA_WG_1_0) {
                            OutlinedTextField(
                                value = draft.cps,
                                onValueChange = { draft = draft.copy(cps = it) },
                                label = { Text("CPS / I1 Signature Template") },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = VortexMonoFont),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        if (draft.protocol == ProtocolType.AMNEZIA_WG_2_0 || draft.protocol == ProtocolType.AMNEZIA_WG_3_1) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Decoy Frames", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "Emit spoofed TLS/QUIC decoy frames prior to initiation",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = draft.decoyEnabled,
                                    onCheckedChange = { draft = draft.copy(decoyEnabled = it) }
                                )
                            }
                            if (draft.decoyEnabled) {
                                OutlinedTextField(
                                    value = draft.decoyPayload,
                                    onValueChange = { draft = draft.copy(decoyPayload = it) },
                                    label = { Text("Decoy Payload Pattern") },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = VortexMonoFont),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }

        // Validation Status + Save / Export / Delete Bar
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!validation.isValid) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = validation.errors.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = VortexMonoFont,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { onSaveProfile(draft) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("config_save_button")
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Profile")
                    }

                    OutlinedButton(
                        onClick = {
                            val exported = WgConfigParser.exportConfig(draft)
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("Vortex Config", exported))
                            onShowMessage("Copied .conf to clipboard")
                        },
                        modifier = Modifier.testTag("config_export_button")
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy .conf")
                    }

                    IconButton(
                        onClick = { onDeleteProfile(draft.id) },
                        enabled = profiles.size > 1,
                        modifier = Modifier.testTag("config_delete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Delete profile",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        // Theme Selector Card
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
                    Text("Appearance (Vortex-RS Theme)", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemePreference.entries.forEach { pref ->
                            FilterChip(
                                selected = settings.themePreference == pref,
                                onClick = { onSetTheme(pref) },
                                label = { Text(pref.displayName) },
                                modifier = Modifier.testTag("theme_chip_${pref.name}")
                            )
                        }
                    }
                }
            }
        }

        // Live Diagnostic Log Console
        item {
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = extraColors.terminalBg),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Terminal,
                            contentDescription = null,
                            tint = Color(0xFF00E5FF),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Live Engine Diagnostics (${logs.size})",
                            style = MaterialTheme.typography.titleSmall,
                            color = Color(0xFFEBF2FA),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = onClearLogs) {
                            Text("Clear", color = Color(0xFF94A3B8))
                        }
                    }

                    if (logs.isEmpty()) {
                        Text(
                            text = "[ready] No runtime events recorded yet.",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = VortexMonoFont,
                            color = Color(0xFF64748B)
                        )
                    } else {
                        val formatter = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            logs.takeLast(18).reversed().forEach { entry ->
                                val tint = when (entry.level) {
                                    LogLevel.INFO -> Color(0xFFCBD5E1)
                                    LogLevel.SUCCESS -> Color(0xFF10B981)
                                    LogLevel.WARN -> Color(0xFFF59E0B)
                                    LogLevel.ERROR -> Color(0xFFF43F5E)
                                }
                                Text(
                                    text = "${formatter.format(Date(entry.timestampMs))} [${entry.tag}] ${entry.message}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = VortexMonoFont,
                                    color = tint
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showImportDialog) {
        var rawText by remember { mutableStateOf("") }
        var nameInput by remember { mutableStateOf("Imported AWG") }
        var importErr by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import AmneziaWG / WireGuard .conf") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Profile Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = rawText,
                        onValueChange = {
                            rawText = it
                            importErr = null
                        },
                        label = { Text("Paste [Interface] & [Peer] config") },
                        minLines = 6,
                        maxLines = 10,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = VortexMonoFont),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (importErr != null) {
                        Text(
                            text = importErr!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val res = onImportRawConfig(rawText, nameInput)
                        res.fold(
                            onSuccess = { showImportDialog = false },
                            onFailure = { importErr = it.message ?: "Invalid configuration." }
                        )
                    }
                ) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun IntField(label: String, value: Int, modifier: Modifier, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val filtered = raw.filter(Char::isDigit)
            text = filtered
            filtered.toIntOrNull()?.let(onChange)
        },
        label = { Text(label) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = VortexMonoFont),
        modifier = modifier
    )
}

@Composable
private fun LongField(label: String, value: Long, modifier: Modifier, onChange: (Long) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { raw ->
            val filtered = raw.filter(Char::isDigit)
            text = filtered
            filtered.toLongOrNull()?.let(onChange)
        },
        label = { Text(label) },
        singleLine = true,
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = VortexMonoFont),
        modifier = modifier
    )
}
