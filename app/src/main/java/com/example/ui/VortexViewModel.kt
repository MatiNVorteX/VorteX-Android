package com.example.ui

import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.VortexApp
import com.example.config.WgConfigParser
import com.example.crypto.VortexCrypto
import com.example.data.local.ExitNodeEntity
import com.example.data.local.VpnProfileEntity
import com.example.data.local.VortexSettings
import com.example.data.model.ChainVerificationResult
import com.example.data.model.InstalledAppInfo
import com.example.data.model.LogLevel
import com.example.data.model.ProtocolType
import com.example.data.model.ScanMode
import com.example.data.model.ScanResultItem
import com.example.data.model.SplitPreset
import com.example.data.model.SplitTunnelMode
import com.example.data.model.ThemePreference
import com.example.data.model.VpnConnectionStatus
import com.example.data.model.VpnRuntimeState
import com.example.scanner.AmneziaScannerEngine
import com.example.scanner.ScannerUiState
import com.example.vpn.NetworkInspector
import com.example.vpn.VortexStateBus
import com.example.vpn.VortexVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Proxy

enum class VortexTab(val route: String) {
    CONNECT("connect"),
    SCAN("scan"),
    SPLIT_TUNNEL("split_tunnel"),
    EXIT_NODE("exit_node"),
    CONFIG("config")
}

class VortexViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as VortexApp).repository
    private val scannerEngine = AmneziaScannerEngine()

    val vpnState: StateFlow<VpnRuntimeState> = VortexStateBus.state
    val scannerState: StateFlow<ScannerUiState> = scannerEngine.state

    val profiles: StateFlow<List<VpnProfileEntity>> = repository.profilesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val exitNodes: StateFlow<List<ExitNodeEntity>> = repository.exitNodesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val settings: StateFlow<VortexSettings> = repository.settingsFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = VortexSettings()
    )

    val activeProfile: StateFlow<VpnProfileEntity?> = combine(profiles, settings) { list, prefs ->
        list.firstOrNull { it.id == prefs.activeProfileId } ?: list.firstOrNull()
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = null
    )

    private val _selectedTab = MutableStateFlow(VortexTab.CONNECT)
    val selectedTab: StateFlow<VortexTab> = _selectedTab.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _isLoadingApps = MutableStateFlow(false)
    val isLoadingApps: StateFlow<Boolean> = _isLoadingApps.asStateFlow()

    private val _appIconCache = mutableMapOf<String, Drawable>()

    private val _isRefreshingIp = MutableStateFlow(false)
    val isRefreshingIp: StateFlow<Boolean> = _isRefreshingIp.asStateFlow()

    private val _isVerifyingChain = MutableStateFlow(false)
    val isVerifyingChain: StateFlow<Boolean> = _isVerifyingChain.asStateFlow()

    private val _chainVerification = MutableStateFlow<ChainVerificationResult?>(null)
    val chainVerification: StateFlow<ChainVerificationResult?> = _chainVerification.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    init {
        viewModelScope.launch {
            repository.ensureDefaultsInitialized()
            loadInstalledApps()
            refreshPublicIp()
        }
    }

    fun selectTab(tab: VortexTab) {
        _selectedTab.value = tab
    }

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(msg: String) {
        _snackbarMessage.value = msg
    }

    fun getAppIcon(packageName: String): Drawable? = _appIconCache[packageName]

    // --- VPN Actions ---

    fun startVpnService() {
        VortexVpnService.startConnect(getApplication())
    }

    fun disconnectVpnService() {
        VortexVpnService.startDisconnect(getApplication())
    }

    fun refreshPublicIp() {
        if (_isRefreshingIp.value) return
        viewModelScope.launch {
            _isRefreshingIp.value = true
            val current = vpnState.value
            val directIp = NetworkInspector.fetchPublicIp().getOrNull()
            if (current.status == VpnConnectionStatus.CONNECTED &&
                current.activeProtocol == ProtocolType.LOCAL_PROXY &&
                !current.localProxyEndpoint.isNullOrBlank()
            ) {
                val (host, port) = WgConfigParser.parseHostPort(current.localProxyEndpoint)
                val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port))
                val egress = NetworkInspector.fetchPublicIp(proxy).getOrNull()
                VortexStateBus.updateState {
                    it.copy(
                        ingressIp = directIp ?: it.ingressIp,
                        egressIp = egress ?: it.egressIp
                    )
                }
            } else {
                VortexStateBus.updateState {
                    it.copy(ingressIp = directIp ?: it.ingressIp)
                }
            }
            _isRefreshingIp.value = false
        }
    }

    fun clearLogs() = VortexStateBus.clearLogs()

    // --- Profile & Config Actions ---

    fun selectActiveProfile(id: Long) {
        viewModelScope.launch {
            repository.setActiveProfileId(id)
        }
    }

    fun saveProfile(profile: VpnProfileEntity, selectAfterSave: Boolean = true) {
        viewModelScope.launch {
            val savedId = repository.saveProfile(profile)
            if (selectAfterSave) {
                repository.setActiveProfileId(savedId)
            }
            _snackbarMessage.value = "Saved profile \"${profile.name}\""
        }
    }

    fun createNewProfile(protocol: ProtocolType) {
        viewModelScope.launch {
            val keys = VortexCrypto.generateKeyPair()
            val newProfile = VpnProfileEntity(
                name = "${protocol.shortTag} Profile ${profiles.value.size + 1}",
                protocolName = protocol.name,
                privateKey = keys.privateKeyBase64,
                localProxyHost = "127.0.0.1",
                localProxyPort = 10808
            )
            val id = repository.saveProfile(newProfile)
            repository.setActiveProfileId(id)
            _snackbarMessage.value = "Created ${newProfile.name}"
        }
    }

    fun deleteProfile(id: Long) {
        viewModelScope.launch {
            if (profiles.value.size <= 1) {
                _snackbarMessage.value = "At least one profile must remain."
                return@launch
            }
            repository.deleteProfile(id)
            _snackbarMessage.value = "Profile deleted"
        }
    }

    fun importRawConfig(rawText: String, profileName: String): Result<VpnProfileEntity> {
        val parsed = WgConfigParser.parseConfig(rawText, profileName)
        parsed.onSuccess { entity ->
            viewModelScope.launch {
                val id = repository.saveProfile(entity)
                repository.setActiveProfileId(id)
                _snackbarMessage.value = "Imported ${entity.protocol.displayName} profile \"${entity.name}\""
            }
        }
        return parsed
    }

    fun generateFreshKeys(): VortexCrypto.KeyPair = VortexCrypto.generateKeyPair()

    // --- Split Tunnel Actions ---

    fun loadInstalledApps() {
        viewModelScope.launch {
            _isLoadingApps.value = true
            val list = withContext(Dispatchers.IO) {
                val pm = getApplication<Application>().packageManager
                val selfPkg = getApplication<Application>().packageName
                val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_LAUNCHER)
                }
                val resolved = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
                val seen = HashSet<String>()
                resolved.mapNotNull { info ->
                    val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == selfPkg || !seen.add(pkg)) return@mapNotNull null
                    val label = info.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrBlank() } ?: pkg
                    try {
                        _appIconCache[pkg] = info.loadIcon(pm)
                    } catch (_: Exception) {
                    }
                    InstalledAppInfo(packageName = pkg, appName = label)
                }.sortedBy { it.appName.lowercase() }
            }
            _installedApps.value = list
            _isLoadingApps.value = false
        }
    }

    fun setSplitTunnelMode(mode: SplitTunnelMode) {
        viewModelScope.launch {
            repository.setSplitTunnelMode(mode)
        }
    }

    fun toggleSplitPackage(packageName: String) {
        viewModelScope.launch {
            repository.toggleSplitTunnelPackage(packageName)
        }
    }

    fun addManualSplitPackage(packageName: String) {
        val clean = packageName.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val current = settings.value.splitTunnelPackages.toMutableSet()
            current.add(clean)
            repository.setSplitTunnelPackages(current)
            _snackbarMessage.value = "Added $clean to Split Tunnel"
        }
    }

    fun applySplitPreset(preset: SplitPreset) {
        viewModelScope.launch {
            val installedSet = _installedApps.value.map { it.packageName }.toSet()
            val matchedInstalled = preset.packages.filter { it in installedSet }
            val toApply = if (matchedInstalled.isNotEmpty()) matchedInstalled else preset.packages.take(2)
            val current = settings.value.splitTunnelPackages.toMutableSet()
            val alreadyAllPresent = toApply.all { it in current }
            if (alreadyAllPresent) {
                current.removeAll(toApply.toSet())
                _snackbarMessage.value = "Removed ${preset.label} preset"
            } else {
                current.addAll(toApply)
                _snackbarMessage.value = if (matchedInstalled.isNotEmpty()) {
                    "Selected ${matchedInstalled.size} installed ${preset.label} app(s)"
                } else {
                    "Added ${preset.label} package rules (${toApply.size})"
                }
            }
            repository.setSplitTunnelPackages(current)
        }
    }

    fun clearSplitPackages() {
        viewModelScope.launch {
            repository.setSplitTunnelPackages(emptySet())
            _snackbarMessage.value = "Cleared Split Tunnel selection"
        }
    }

    // --- Exit Node Chaining Actions ---

    fun setExitNodeEnabled(enabled: Boolean) {
        viewModelScope.launch {
            repository.setExitNodeEnabled(enabled)
            if (!enabled) {
                _chainVerification.value = null
            }
        }
    }

    fun selectExitNode(id: Long) {
        viewModelScope.launch {
            repository.setSelectedExitNodeId(id)
            _chainVerification.value = null
        }
    }

    fun saveExitNode(node: ExitNodeEntity) {
        viewModelScope.launch {
            val id = repository.saveExitNode(node)
            if (settings.value.selectedExitNodeId == null) {
                repository.setSelectedExitNodeId(id)
            }
            _snackbarMessage.value = "Saved Exit Node \"${node.label}\""
        }
    }

    fun deleteExitNode(id: Long) {
        viewModelScope.launch {
            repository.deleteExitNode(id)
            _snackbarMessage.value = "Exit Node removed"
        }
    }

    fun verifyExitNodeChain(node: ExitNodeEntity) {
        if (_isVerifyingChain.value) return
        viewModelScope.launch {
            _isVerifyingChain.value = true
            _chainVerification.value = null
            val entryIp = vpnState.value.ingressIp ?: NetworkInspector.fetchPublicIp().getOrNull()
            val result = NetworkInspector.verifyExitNodeChain(
                exitNode = node,
                entryIp = entryIp,
                activeProfile = activeProfile.value
            )
            _chainVerification.value = result
            if (result.success) {
                repository.saveExitNode(
                    node.copy(
                        lastVerifiedIp = result.egressIp,
                        lastLatencyMs = result.latencyMs
                    )
                )
                VortexStateBus.log(
                    LogLevel.SUCCESS,
                    "CHAIN",
                    "Verified Exit Node ${node.label}: Egress=${result.egressIp} (${result.latencyMs}ms)"
                )
            } else {
                VortexStateBus.log(
                    LogLevel.ERROR,
                    "CHAIN",
                    result.errorMessage ?: "Exit Node chain verification failed."
                )
            }
            _isVerifyingChain.value = false
        }
    }

    // --- Amnezia Scanner Actions ---

    fun updateScannerTargets(text: String) = scannerEngine.updateTargetInput(text)
    fun updateScannerSni(sni: String) = scannerEngine.updateSniHost(sni)
    fun updateScannerMode(mode: ScanMode) = scannerEngine.updateScanMode(mode)
    fun updateScannerConcurrency(n: Int) = scannerEngine.updateConcurrency(n)
    fun updateScannerTimeout(ms: Int) = scannerEngine.updateTimeoutMs(ms)
    fun stopScanner() = scannerEngine.stopScan()
    fun clearScannerResults() = scannerEngine.clearResults()

    fun startScanner() {
        val profile = activeProfile.value ?: VpnProfileEntity(name = "Scanner Default")
        scannerEngine.startScan(viewModelScope, profile)
    }

    fun applyScannedResult(item: ScanResultItem) {
        viewModelScope.launch {
            val updated = repository.applyScannedEndpointToActiveProfile(item.host, item.port)
            if (updated != null) {
                _snackbarMessage.value = "Applied ${item.host}:${item.port} (${item.rttMs}ms) to ${updated.name}"
                VortexStateBus.log(
                    LogLevel.SUCCESS,
                    "SCAN",
                    "Applied endpoint ${item.host}:${item.port} to profile '${updated.name}'"
                )
            }
        }
    }

    fun applyBestScannedResult() {
        val best = scannerState.value.results.firstOrNull { it.reachable }
        if (best == null) {
            _snackbarMessage.value = "No reachable endpoint found yet."
            return
        }
        applyScannedResult(best)
    }

    // --- Global Settings ---

    fun setKillSwitchEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setKillSwitchEnabled(enabled) }
    }

    fun setAutoReconnectEnabled(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoReconnectEnabled(enabled) }
    }

    fun setThemePreference(theme: ThemePreference) {
        viewModelScope.launch { repository.setThemePreference(theme) }
    }

    fun cycleTheme() {
        val next = when (settings.value.themePreference) {
            ThemePreference.DARK -> ThemePreference.LIGHT
            ThemePreference.LIGHT -> ThemePreference.SYSTEM
            ThemePreference.SYSTEM -> ThemePreference.DARK
        }
        setThemePreference(next)
    }

    override fun onCleared() {
        scannerEngine.stopScan()
        super.onCleared()
    }
}
