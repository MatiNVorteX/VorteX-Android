package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.ExitNodeEntity
import com.example.data.local.VpnProfileEntity
import com.example.data.local.VortexSettings
import com.example.data.model.ProtocolType
import com.example.data.model.SplitTunnelMode
import com.example.data.model.ThroughputSample
import com.example.data.model.VpnConnectionStatus
import com.example.data.model.VpnRuntimeState
import com.example.ui.VortexTab
import com.example.ui.theme.LocalVortexColors
import com.example.ui.theme.VortexMonoFont
import kotlinx.coroutines.delay

@Composable
fun ConnectScreen(
    vpnState: VpnRuntimeState,
    profiles: List<VpnProfileEntity>,
    activeProfile: VpnProfileEntity?,
    selectedExitNode: ExitNodeEntity?,
    settings: VortexSettings,
    isRefreshingIp: Boolean,
    onToggleConnect: () -> Unit,
    onSelectProfile: (Long) -> Unit,
    onRefreshIp: () -> Unit,
    onToggleKillSwitch: (Boolean) -> Unit,
    onToggleAutoReconnect: (Boolean) -> Unit,
    onNavigateTab: (VortexTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val extraColors = LocalVortexColors.current

    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(vpnState.connectedSinceMs, vpnState.status) {
        if (vpnState.status == VpnConnectionStatus.CONNECTED && vpnState.connectedSinceMs != null) {
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - vpnState.connectedSinceMs) / 1000L).coerceAtLeast(0L)
                delay(1000L)
            }
        } else {
            elapsedSeconds = 0L
        }
    }

    val statusColor by animateColorAsState(
        targetValue = when (vpnState.status) {
            VpnConnectionStatus.CONNECTED -> extraColors.success
            VpnConnectionStatus.PREPARING,
            VpnConnectionStatus.HANDSHAKING,
            VpnConnectionStatus.CHAINING,
            VpnConnectionStatus.RECONNECTING -> extraColors.warning
            VpnConnectionStatus.ERROR -> MaterialTheme.colorScheme.error
            VpnConnectionStatus.DISCONNECTED -> MaterialTheme.colorScheme.primary
        },
        animationSpec = tween(300),
        label = "statusColor"
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Profile selector bar
        item {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(profiles, key = { it.id }) { profile ->
                    val selected = profile.id == activeProfile?.id
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectProfile(profile.id) },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = profile.protocol.shortTag,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = VortexMonoFont,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.primary
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = profile.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        },
                        modifier = Modifier.testTag("profile_chip_${profile.id}")
                    )
                }
            }
        }

        // Hero Orbital Power Card
        item {
            OrbitalPowerCard(
                vpnState = vpnState,
                activeProfile = activeProfile,
                statusColor = statusColor,
                elapsedSeconds = elapsedSeconds,
                onToggleConnect = onToggleConnect
            )
        }

        // Real Error Banner (Zero Fake Connect)
        item {
            AnimatedVisibility(visible = !vpnState.lastError.isNullOrBlank()) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vpn_error_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Real Handshake / Tunnel Error",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Text(
                            text = vpnState.lastError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = VortexMonoFont,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onNavigateTab(VortexTab.CONFIG) },
                                modifier = Modifier.testTag("error_open_config_button")
                            ) {
                                Text("Edit Config")
                            }
                            OutlinedButton(
                                onClick = { onNavigateTab(VortexTab.SCAN) },
                                modifier = Modifier.testTag("error_open_scan_button")
                            ) {
                                Text("Scan Endpoints")
                            }
                        }
                    }
                }
            }
        }

        // Ingress -> Egress IP & Route Card
        item {
            IpRouteCard(
                vpnState = vpnState,
                activeProfile = activeProfile,
                selectedExitNode = if (settings.exitNodeEnabled) selectedExitNode else null,
                isRefreshingIp = isRefreshingIp,
                onRefreshIp = onRefreshIp,
                onOpenExitNode = { onNavigateTab(VortexTab.EXIT_NODE) }
            )
        }

        // Live Upload/Download & Sparkline Telemetry Card
        item {
            ThroughputTelemetryCard(vpnState = vpnState)
        }

        // Split Tunnel + Kill Switch + Auto-Reconnect Quick Panel
        item {
            Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onNavigateTab(VortexTab.SPLIT_TUNNEL) }
                            .padding(vertical = 6.dp)
                            .testTag("split_tunnel_quick_row"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = settings.splitTunnelMode.title,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = when (settings.splitTunnelMode) {
                                    SplitTunnelMode.INCLUDE_ONLY ->
                                        "${settings.splitTunnelPackages.size} isolated app(s) • System traffic untouched"
                                    SplitTunnelMode.EXCLUDE_SELECTED ->
                                        "${settings.splitTunnelPackages.size} app(s) bypassed"
                                    SplitTunnelMode.GLOBAL ->
                                        "All apps routed via Vortex TUN"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    // Kill Switch Toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = null,
                            tint = if (settings.killSwitchEnabled) extraColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Kill Switch", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Blocking TUN + fail-closed protection",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                try {
                                    context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
                                } catch (_: Exception) {
                                }
                            },
                            modifier = Modifier.testTag("os_vpn_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = stringResource(R.string.cd_open_vpn_settings),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Switch(
                            checked = settings.killSwitchEnabled,
                            onCheckedChange = onToggleKillSwitch,
                            modifier = Modifier.testTag("kill_switch_toggle")
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 10.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    // Auto-Reconnect Toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Autorenew,
                            contentDescription = null,
                            tint = if (settings.autoReconnectEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-Reconnect", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Automatically recover tunnel on Wi-Fi / 5G switch",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.autoReconnectEnabled,
                            onCheckedChange = onToggleAutoReconnect,
                            modifier = Modifier.testTag("auto_reconnect_toggle")
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OrbitalPowerCard(
    vpnState: VpnRuntimeState,
    activeProfile: VpnProfileEntity?,
    statusColor: Color,
    elapsedSeconds: Long,
    onToggleConnect: () -> Unit
) {
    val isBusy = vpnState.status == VpnConnectionStatus.PREPARING ||
        vpnState.status == VpnConnectionStatus.HANDSHAKING ||
        vpnState.status == VpnConnectionStatus.CHAINING ||
        vpnState.status == VpnConnectionStatus.RECONNECTING
    val isConnected = vpnState.status == VpnConnectionStatus.CONNECTED

    val infinite = rememberInfiniteTransition(label = "vortexOrb")
    val pulseScale by infinite.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val sweepAngle by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweep"
    )

    val statusText = when (vpnState.status) {
        VpnConnectionStatus.DISCONNECTED -> stringResource(R.string.state_disconnected)
        VpnConnectionStatus.PREPARING -> stringResource(R.string.state_preparing)
        VpnConnectionStatus.HANDSHAKING -> stringResource(R.string.state_handshaking)
        VpnConnectionStatus.CHAINING -> stringResource(R.string.state_chaining)
        VpnConnectionStatus.CONNECTED -> stringResource(R.string.state_connected)
        VpnConnectionStatus.RECONNECTING -> stringResource(R.string.state_reconnecting)
        VpnConnectionStatus.ERROR -> stringResource(R.string.state_error)
    }

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, statusColor.copy(alpha = if (isConnected) 0.55f else 0.25f))
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            statusColor.copy(alpha = 0.14f),
                            Color.Transparent
                        ),
                        radius = 520f
                    )
                )
                .padding(vertical = 22.dp, horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Status Pill Row
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = statusColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, statusColor.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(statusColor)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = statusText.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = VortexMonoFont,
                                color = statusColor
                            )
                        }
                    }

                    if (activeProfile != null) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = activeProfile.protocol.shortTag,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = VortexMonoFont,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }

                    if (vpnState.handshakeRttMs != null && isConnected) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = "${vpnState.handshakeRttMs} ms",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = VortexMonoFont,
                                color = LocalVortexColors.current.success,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                // Orbital Power Button
                Box(
                    modifier = Modifier.size(168.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val outerRadius = (size.minDimension / 2f) * if (isConnected || isBusy) pulseScale else 0.96f
                        drawCircle(
                            color = statusColor.copy(alpha = if (isConnected) 0.18f else 0.08f),
                            radius = outerRadius,
                            center = center
                        )
                        drawCircle(
                            color = statusColor.copy(alpha = 0.25f),
                            radius = size.minDimension / 2f - 10.dp.toPx(),
                            center = center,
                            style = Stroke(width = 2.dp.toPx())
                        )
                        if (isBusy || isConnected) {
                            drawArc(
                                color = statusColor,
                                startAngle = sweepAngle,
                                sweepAngle = if (isBusy) 110f else 240f,
                                useCenter = false,
                                style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round)
                            )
                        }
                    }

                    Surface(
                        onClick = onToggleConnect,
                        shape = CircleShape,
                        color = if (isConnected) statusColor else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shadowElevation = if (isConnected) 12.dp else 4.dp,
                        border = BorderStroke(2.dp, statusColor),
                        modifier = Modifier
                            .size(116.dp)
                            .testTag("connect_power_button")
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PowerSettingsNew,
                                contentDescription = stringResource(R.string.cd_power_button),
                                tint = if (isConnected) MaterialTheme.colorScheme.onSecondary else statusColor,
                                modifier = Modifier.size(40.dp)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = when {
                                    isConnected -> "STOP"
                                    isBusy -> "WAIT"
                                    else -> "CONNECT"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = VortexMonoFont,
                                fontWeight = FontWeight.Bold,
                                color = if (isConnected) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                // Active Endpoint & Timer
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = activeProfile?.name ?: "No Profile Selected",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = buildString {
                            append(activeProfile?.endpointDisplay ?: "—")
                            if (isConnected) {
                                append("  •  ")
                                append(formatDuration(elapsedSeconds))
                            }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = VortexMonoFont,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun IpRouteCard(
    vpnState: VpnRuntimeState,
    activeProfile: VpnProfileEntity?,
    selectedExitNode: ExitNodeEntity?,
    isRefreshingIp: Boolean,
    onRefreshIp: () -> Unit,
    onOpenExitNode: () -> Unit
) {
    val extraColors = LocalVortexColors.current
    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "IP Route & Chaining",
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onRefreshIp,
                    enabled = !isRefreshingIp,
                    modifier = Modifier.testTag("refresh_ip_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_ip),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "INGRESS IP",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = vpnState.ingressIp ?: "Resolving…",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = VortexMonoFont,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )

                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = if (vpnState.status == VpnConnectionStatus.CONNECTED) {
                        BorderStroke(1.dp, extraColors.success.copy(alpha = 0.5f))
                    } else null,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "EGRESS IP",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = vpnState.egressIp ?: if (vpnState.status == VpnConnectionStatus.CONNECTED) "Active" else "Not Connected",
                            style = MaterialTheme.typography.labelMedium,
                            fontFamily = VortexMonoFont,
                            color = if (vpnState.status == VpnConnectionStatus.CONNECTED) extraColors.success else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Local Proxy / Exit Node strip
            if (activeProfile?.protocol == ProtocolType.LOCAL_PROXY || selectedExitNode != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (activeProfile?.protocol == ProtocolType.LOCAL_PROXY) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Hub,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "SOCKS5/HTTP ${activeProfile.localProxyHost}:${activeProfile.localProxyPort} (${vpnState.activeProxyConnections} active)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = VortexMonoFont,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (selectedExitNode != null) {
                        Surface(
                            onClick = onOpenExitNode,
                            shape = MaterialTheme.shapes.small,
                            color = extraColors.accentIndigo.copy(alpha = 0.16f),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VerifiedUser,
                                    contentDescription = null,
                                    tint = extraColors.accentIndigo,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Exit: ${selectedExitNode.label}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = VortexMonoFont,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThroughputTelemetryCard(vpnState: VpnRuntimeState) {
    val txColor = MaterialTheme.colorScheme.primary
    val rxColor = LocalVortexColors.current.success

    Card(
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.ArrowUpward,
                            contentDescription = null,
                            tint = txColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "UPLOAD",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = formatRate(vpnState.txBytesPerSec),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = VortexMonoFont,
                        color = txColor
                    )
                    Text(
                        text = "Total: ${formatBytes(vpnState.txBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.ArrowDownward,
                            contentDescription = null,
                            tint = rxColor,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "DOWNLOAD",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = formatRate(vpnState.rxBytesPerSec),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = VortexMonoFont,
                        color = rxColor
                    )
                    Text(
                        text = "Total: ${formatBytes(vpnState.rxBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            ThroughputSparkline(
                samples = vpnState.throughputHistory,
                txColor = txColor,
                rxColor = rxColor,
                gridColor = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
            )
        }
    }
}

@Composable
private fun ThroughputSparkline(
    samples: List<ThroughputSample>,
    txColor: Color,
    rxColor: Color,
    gridColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        // Subtle horizontal telemetry guide lines
        drawLine(gridColor.copy(alpha = 0.5f), Offset(0f, h * 0.25f), Offset(w, h * 0.25f), strokeWidth = 1f)
        drawLine(gridColor.copy(alpha = 0.5f), Offset(0f, h * 0.75f), Offset(w, h * 0.75f), strokeWidth = 1f)
        drawLine(gridColor.copy(alpha = 0.8f), Offset(0f, h - 1f), Offset(w, h - 1f), strokeWidth = 1f)

        if (samples.size < 2) return@Canvas
        val maxVal = samples.maxOf { maxOf(it.txBytesPerSec, it.rxBytesPerSec) }.coerceAtLeast(1024L).toFloat()
        val stepX = w / (samples.size - 1).coerceAtLeast(1)

        val txPath = Path()
        val rxPath = Path()
        samples.forEachIndexed { idx, s ->
            val x = idx * stepX
            val yTx = h - (s.txBytesPerSec / maxVal) * (h - 8f) - 4f
            val yRx = h - (s.rxBytesPerSec / maxVal) * (h - 8f) - 4f
            if (idx == 0) {
                txPath.moveTo(x, yTx)
                rxPath.moveTo(x, yRx)
            } else {
                txPath.lineTo(x, yTx)
                rxPath.lineTo(x, yRx)
            }
        }
        drawPath(txPath, color = txColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
        drawPath(rxPath, color = rxColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

private fun formatDuration(totalSec: Long): String {
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return String.format("%02d:%02d:%02d", h, m, s)
}

private fun formatRate(bytesPerSec: Long): String = when {
    bytesPerSec >= 1_048_576L -> String.format("%.2f MB/s", bytesPerSec / 1_048_576.0)
    bytesPerSec >= 1024L -> String.format("%.1f KB/s", bytesPerSec / 1024.0)
    else -> "$bytesPerSec B/s"
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> String.format("%.2f GB", bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> String.format("%.2f MB", bytes / 1_048_576.0)
    bytes >= 1024L -> String.format("%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
