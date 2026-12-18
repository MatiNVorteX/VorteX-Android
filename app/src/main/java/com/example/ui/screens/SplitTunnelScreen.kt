package com.example.ui.screens

import android.graphics.drawable.Drawable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.example.R
import com.example.data.local.VortexSettings
import com.example.data.model.InstalledAppInfo
import com.example.data.model.SplitPreset
import com.example.data.model.SplitTunnelMode
import com.example.ui.theme.LocalVortexColors
import com.example.ui.theme.VortexMonoFont

@Composable
fun SplitTunnelScreen(
    settings: VortexSettings,
    installedApps: List<InstalledAppInfo>,
    isLoadingApps: Boolean,
    getAppIcon: (String) -> Drawable?,
    onSelectMode: (SplitTunnelMode) -> Unit,
    onTogglePackage: (String) -> Unit,
    onApplyPreset: (SplitPreset) -> Unit,
    onAddManualPackage: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var showSelectedOnly by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }

    val selectedPackages = settings.splitTunnelPackages
    val installedPkgSet = remember(installedApps) { installedApps.map { it.packageName }.toSet() }

    // Include manually added or preset packages that might not be in launcher list
    val mergedApps = remember(installedApps, selectedPackages) {
        val extras = selectedPackages
            .filter { it !in installedPkgSet }
            .map { pkg -> InstalledAppInfo(packageName = pkg, appName = pkg) }
        (extras + installedApps).sortedWith(
            compareByDescending<InstalledAppInfo> { it.packageName in selectedPackages }
                .thenBy { it.appName.lowercase() }
        )
    }

    val filteredApps = remember(mergedApps, searchQuery, showSelectedOnly, selectedPackages) {
        val q = searchQuery.trim().lowercase()
        mergedApps.filter { app ->
            val matchesFilter = !showSelectedOnly || app.packageName in selectedPackages
            val matchesQuery = q.isEmpty() ||
                app.appName.lowercase().contains(q) ||
                app.packageName.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    val extraColors = LocalVortexColors.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Isolation Mode Card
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
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = null,
                        tint = extraColors.success,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Per-App Split Tunnel (VpnService Builder)",
                        style = MaterialTheme.typography.titleSmall
                    )
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SplitTunnelMode.entries) { mode ->
                        FilterChip(
                            selected = settings.splitTunnelMode == mode,
                            onClick = { onSelectMode(mode) },
                            label = { Text(mode.title) },
                            modifier = Modifier.testTag("split_mode_${mode.name}")
                        )
                    }
                }

                Text(
                    text = settings.splitTunnelMode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Quick Preset Chips (Telegram, Browsers, Discord, Streaming)
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(SplitPreset.entries, key = { it.id }) { preset ->
                val isActive = preset.packages.any { it in selectedPackages }
                FilterChip(
                    selected = isActive,
                    onClick = { onApplyPreset(preset) },
                    label = { Text(preset.label) },
                    modifier = Modifier.testTag("split_preset_${preset.id}")
                )
            }
            item {
                FilterChip(
                    selected = showSelectedOnly,
                    onClick = { showSelectedOnly = !showSelectedOnly },
                    label = { Text("Selected (${selectedPackages.size})") },
                    modifier = Modifier.testTag("split_filter_selected")
                )
            }
        }

        // Search + Manual Package + Clear
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search installed apps or package ID…") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("split_search_input")
            )
            IconButton(
                onClick = { showManualDialog = true },
                modifier = Modifier.testTag("split_add_manual_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.cd_add_package)
                )
            }
            IconButton(
                onClick = onClearAll,
                enabled = selectedPackages.isNotEmpty(),
                modifier = Modifier.testTag("split_clear_all_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.DeleteSweep,
                    contentDescription = "Clear selected apps"
                )
            }
        }

        // App List
        if (isLoadingApps) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredApps, key = { it.packageName }) { app ->
                    val checked = app.packageName in selectedPackages
                    AppRowItem(
                        app = app,
                        iconDrawable = getAppIcon(app.packageName),
                        checked = checked,
                        enabled = settings.splitTunnelMode != SplitTunnelMode.GLOBAL,
                        onToggle = { onTogglePackage(app.packageName) }
                    )
                }
            }
        }
    }

    if (showManualDialog) {
        var pkgInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text("Add Package ID") },
            text = {
                OutlinedTextField(
                    value = pkgInput,
                    onValueChange = { pkgInput = it },
                    label = { Text("Android Package Name") },
                    placeholder = { Text("org.telegram.messenger") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = VortexMonoFont),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onAddManualPackage(pkgInput)
                        showManualDialog = false
                    }
                ) {
                    Text("Add")
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun AppRowItem(
    app: InstalledAppInfo,
    iconDrawable: Drawable?,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    val iconBitmap = remember(iconDrawable) {
        try {
            iconDrawable?.toBitmap(width = 72, height = 72)?.asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (checked && enabled) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            1.dp,
            if (checked && enabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onToggle)
            .testTag("split_app_${app.packageName}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = stringResource(R.string.cd_app_icon),
                    modifier = Modifier.size(36.dp)
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Apps,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.appName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = VortexMonoFont,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Checkbox(
                checked = checked,
                onCheckedChange = if (enabled) { _ -> onToggle() } else null,
                enabled = enabled
            )
        }
    }
}
