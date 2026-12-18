package com.example.data.local

import android.content.Context
import com.example.crypto.VortexCrypto
import com.example.data.model.ExitNodeType
import com.example.data.model.ProtocolType
import com.example.data.model.SplitTunnelMode
import com.example.data.model.ThemePreference
import kotlinx.coroutines.flow.Flow

class VortexRepository(context: Context) {

    private val db = VortexDatabase.getInstance(context)
    private val profileDao = db.vpnProfileDao()
    private val exitNodeDao = db.exitNodeDao()
    val preferences = VortexPreferences(context)

    val profilesFlow: Flow<List<VpnProfileEntity>> = profileDao.observeAll()
    val exitNodesFlow: Flow<List<ExitNodeEntity>> = exitNodeDao.observeAll()
    val settingsFlow: Flow<VortexSettings> = preferences.settingsFlow

    suspend fun ensureDefaultsInitialized() {
        if (profileDao.count() == 0) {
            val awgKeys = VortexCrypto.generateKeyPair()
            val awgProfileId = profileDao.insert(
                VpnProfileEntity(
                    name = "AmneziaWG 3.1 (Obfuscated)",
                    protocolName = ProtocolType.AMNEZIA_WG_3_1.name,
                    privateKey = awgKeys.privateKeyBase64,
                    addressCidr = "10.8.1.2/32",
                    dnsServers = "1.1.1.1, 1.0.0.1",
                    mtu = 1280,
                    peerPublicKey = "",
                    endpointHost = "",
                    endpointPort = 51820,
                    allowedIps = "0.0.0.0/0, ::/0",
                    persistentKeepalive = 25,
                    jc = 5,
                    jmin = 48,
                    jmax = 96,
                    s1 = 44,
                    s2 = 88,
                    h1 = 1482910421L,
                    h2 = 2391048217L,
                    h3 = 3194827103L,
                    h4 = 4019283741L,
                    cps = "<b 0xc70000000108><r 16><t><r 24>",
                    jitterMs = 40,
                    decoyEnabled = true,
                    decoyPayload = "<b 0x16030100a8010000a40303><r 32>"
                )
            )
            profileDao.insert(
                VpnProfileEntity(
                    name = "Local Proxy 127.0.0.1:10808",
                    protocolName = ProtocolType.LOCAL_PROXY.name,
                    addressCidr = "10.8.8.2/32",
                    dnsServers = "1.1.1.1, 8.8.8.8",
                    mtu = 1500,
                    localProxyHost = "127.0.0.1",
                    localProxyPort = 10808
                )
            )
            preferences.setActiveProfileId(awgProfileId)
        } else {
            val current = preferences.currentSettings()
            if (current.activeProfileId == null) {
                profileDao.getAllOnce().firstOrNull()?.let {
                    preferences.setActiveProfileId(it.id)
                }
            }
        }
    }

    suspend fun getActiveProfile(): VpnProfileEntity? {
        val settings = preferences.currentSettings()
        val id = settings.activeProfileId
        return (if (id != null) profileDao.getById(id) else null)
            ?: profileDao.getAllOnce().firstOrNull()
    }

    suspend fun saveProfile(profile: VpnProfileEntity): Long {
        val stamped = profile.copy(updatedAtMs = System.currentTimeMillis())
        return if (stamped.id == 0L) {
            profileDao.insert(stamped)
        } else {
            profileDao.update(stamped)
            stamped.id
        }
    }

    suspend fun deleteProfile(id: Long) {
        profileDao.deleteById(id)
        val remaining = profileDao.getAllOnce()
        val current = preferences.currentSettings().activeProfileId
        if (current == id) {
            remaining.firstOrNull()?.let { preferences.setActiveProfileId(it.id) }
        }
    }

    suspend fun applyScannedEndpointToActiveProfile(host: String, port: Int): VpnProfileEntity? {
        val active = getActiveProfile() ?: return null
        val updated = active.copy(
            endpointHost = host,
            endpointPort = port,
            updatedAtMs = System.currentTimeMillis()
        )
        profileDao.update(updated)
        return updated
    }

    suspend fun getSelectedExitNode(): ExitNodeEntity? {
        val settings = preferences.currentSettings()
        if (!settings.exitNodeEnabled) return null
        val id = settings.selectedExitNodeId ?: return null
        return exitNodeDao.getById(id)
    }

    suspend fun saveExitNode(node: ExitNodeEntity): Long {
        val stamped = node.copy(updatedAtMs = System.currentTimeMillis())
        return if (stamped.id == 0L) {
            exitNodeDao.insert(stamped)
        } else {
            exitNodeDao.update(stamped)
            stamped.id
        }
    }

    suspend fun deleteExitNode(id: Long) {
        exitNodeDao.deleteById(id)
        if (preferences.currentSettings().selectedExitNodeId == id) {
            preferences.setSelectedExitNodeId(null)
            preferences.setExitNodeEnabled(false)
        }
    }

    suspend fun setActiveProfileId(id: Long) = preferences.setActiveProfileId(id)
    suspend fun setSplitTunnelMode(mode: SplitTunnelMode) = preferences.setSplitTunnelMode(mode)
    suspend fun setSplitTunnelPackages(pkgs: Set<String>) = preferences.setSplitTunnelPackages(pkgs)
    suspend fun toggleSplitTunnelPackage(pkg: String) = preferences.toggleSplitTunnelPackage(pkg)
    suspend fun setExitNodeEnabled(enabled: Boolean) = preferences.setExitNodeEnabled(enabled)
    suspend fun setSelectedExitNodeId(id: Long?) = preferences.setSelectedExitNodeId(id)
    suspend fun setKillSwitchEnabled(enabled: Boolean) = preferences.setKillSwitchEnabled(enabled)
    suspend fun setAutoReconnectEnabled(enabled: Boolean) = preferences.setAutoReconnectEnabled(enabled)
    suspend fun setThemePreference(theme: ThemePreference) = preferences.setThemePreference(theme)
}
