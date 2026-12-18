package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.ThemePreference
import com.example.ui.screens.ConfigScreen
import com.example.ui.screens.ConnectScreen
import com.example.ui.screens.ExitNodeScreen
import com.example.ui.screens.ScanScreen
import com.example.ui.screens.SplitTunnelScreen

private data class NavItemSpec(
    val tab: VortexTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val VortexNavItems = listOf(
    NavItemSpec(VortexTab.CONNECT, R.string.tab_connect, Icons.Filled.PowerSettingsNew, Icons.Outlined.PowerSettingsNew),
    NavItemSpec(VortexTab.SCAN, R.string.tab_scan, Icons.Filled.Radar, Icons.Outlined.Radar),
    NavItemSpec(VortexTab.SPLIT_TUNNEL, R.string.tab_split, Icons.Filled.Tune, Icons.Outlined.Tune),
    NavItemSpec(VortexTab.EXIT_NODE, R.string.tab_exit, Icons.Filled.Hub, Icons.Outlined.Hub),
    NavItemSpec(VortexTab.CONFIG, R.string.tab_config, Icons.Filled.Settings, Icons.Outlined.Settings)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VortexRootScreen(
    viewModel: VortexViewModel,
    onRequestVpnToggle: () -> Unit
) {
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val vpnState by viewModel.vpnState.collectAsStateWithLifecycle()
    val scannerState by viewModel.scannerState.collectAsStateWithLifecycle()
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    val exitNodes by viewModel.exitNodes.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val isLoadingApps by viewModel.isLoadingApps.collectAsStateWithLifecycle()
    val isRefreshingIp by viewModel.isRefreshingIp.collectAsStateWithLifecycle()
    val isVerifyingChain by viewModel.isVerifyingChain.collectAsStateWithLifecycle()
    val chainVerification by viewModel.chainVerification.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    // Back press on secondary tabs returns cleanly to Connect tab
    BackHandler(enabled = selectedTab != VortexTab.CONNECT) {
        viewModel.selectTab(VortexTab.CONNECT)
    }

    val selectedExitNode = exitNodes.firstOrNull { it.id == settings.selectedExitNodeId }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    actions = {
                        IconButton(
                            onClick = { viewModel.cycleTheme() },
                            modifier = Modifier.testTag("theme_cycle_button")
                        ) {
                            val icon = when (settings.themePreference) {
                                ThemePreference.DARK -> Icons.Filled.DarkMode
                                ThemePreference.LIGHT -> Icons.Filled.LightMode
                                ThemePreference.SYSTEM -> Icons.Filled.SettingsBrightness
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = stringResource(R.string.cd_theme_toggle),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                )
            },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar {
                        VortexNavItems.forEach { item ->
                            val isSelected = selectedTab == item.tab
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag("nav_tab_${item.tab.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        VortexNavItems.forEach { item ->
                            val isSelected = selectedTab == item.tab
                            NavigationRailItem(
                                selected = isSelected,
                                onClick = { viewModel.selectTab(item.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag("nav_rail_${item.tab.route}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val contentModifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 760.dp)

                    when (selectedTab) {
                        VortexTab.CONNECT -> ConnectScreen(
                            vpnState = vpnState,
                            profiles = profiles,
                            activeProfile = activeProfile,
                            selectedExitNode = selectedExitNode,
                            settings = settings,
                            isRefreshingIp = isRefreshingIp,
                            onToggleConnect = onRequestVpnToggle,
                            onSelectProfile = viewModel::selectActiveProfile,
                            onRefreshIp = viewModel::refreshPublicIp,
                            onToggleKillSwitch = viewModel::setKillSwitchEnabled,
                            onToggleAutoReconnect = viewModel::setAutoReconnectEnabled,
                            onNavigateTab = viewModel::selectTab,
                            modifier = contentModifier
                        )

                        VortexTab.SCAN -> ScanScreen(
                            scannerState = scannerState,
                            activeProfile = activeProfile,
                            onUpdateTargets = viewModel::updateScannerTargets,
                            onUpdateSni = viewModel::updateScannerSni,
                            onUpdateMode = viewModel::updateScannerMode,
                            onUpdateConcurrency = viewModel::updateScannerConcurrency,
                            onUpdateTimeout = viewModel::updateScannerTimeout,
                            onStartScan = viewModel::startScanner,
                            onStopScan = viewModel::stopScanner,
                            onClearResults = viewModel::clearScannerResults,
                            onApplyBest = viewModel::applyBestScannedResult,
                            onApplyResult = viewModel::applyScannedResult,
                            modifier = contentModifier
                        )

                        VortexTab.SPLIT_TUNNEL -> SplitTunnelScreen(
                            settings = settings,
                            installedApps = installedApps,
                            isLoadingApps = isLoadingApps,
                            getAppIcon = viewModel::getAppIcon,
                            onSelectMode = viewModel::setSplitTunnelMode,
                            onTogglePackage = viewModel::toggleSplitPackage,
                            onApplyPreset = viewModel::applySplitPreset,
                            onAddManualPackage = viewModel::addManualSplitPackage,
                            onClearAll = viewModel::clearSplitPackages,
                            modifier = contentModifier
                        )

                        VortexTab.EXIT_NODE -> ExitNodeScreen(
                            settings = settings,
                            exitNodes = exitNodes,
                            isVerifying = isVerifyingChain,
                            verificationResult = chainVerification,
                            onToggleExitNodeEnabled = viewModel::setExitNodeEnabled,
                            onSelectExitNode = viewModel::selectExitNode,
                            onSaveExitNode = viewModel::saveExitNode,
                            onDeleteExitNode = viewModel::deleteExitNode,
                            onVerifyChain = viewModel::verifyExitNodeChain,
                            modifier = contentModifier
                        )

                        VortexTab.CONFIG -> ConfigScreen(
                            profiles = profiles,
                            activeProfile = activeProfile,
                            settings = settings,
                            logs = vpnState.logs,
                            onSelectProfile = viewModel::selectActiveProfile,
                            onCreateProfile = viewModel::createNewProfile,
                            onSaveProfile = { viewModel.saveProfile(it) },
                            onDeleteProfile = viewModel::deleteProfile,
                            onImportRawConfig = viewModel::importRawConfig,
                            onGenerateKeys = viewModel::generateFreshKeys,
                            onSetTheme = viewModel::setThemePreference,
                            onClearLogs = viewModel::clearLogs,
                            onShowMessage = viewModel::showMessage,
                            modifier = contentModifier
                        )
                    }
                }
            }
        }
    }
}
