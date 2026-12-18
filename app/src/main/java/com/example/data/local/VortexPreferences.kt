package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.SplitTunnelMode
import com.example.data.model.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.vortexDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vortex_settings"
)

data class VortexSettings(
    val activeProfileId: Long? = null,
    val splitTunnelMode: SplitTunnelMode = SplitTunnelMode.INCLUDE_ONLY,
    val splitTunnelPackages: Set<String> = emptySet(),
    val exitNodeEnabled: Boolean = false,
    val selectedExitNodeId: Long? = null,
    val killSwitchEnabled: Boolean = true,
    val autoReconnectEnabled: Boolean = true,
    val themePreference: ThemePreference = ThemePreference.DARK
)

class VortexPreferences(private val context: Context) {

    private object Keys {
        val ACTIVE_PROFILE_ID = longPreferencesKey("active_profile_id")
        val SPLIT_MODE = stringPreferencesKey("split_tunnel_mode")
        val SPLIT_PACKAGES = stringSetPreferencesKey("split_tunnel_packages")
        val EXIT_NODE_ENABLED = booleanPreferencesKey("exit_node_enabled")
        val SELECTED_EXIT_NODE_ID = longPreferencesKey("selected_exit_node_id")
        val KILL_SWITCH = booleanPreferencesKey("kill_switch_enabled")
        val AUTO_RECONNECT = booleanPreferencesKey("auto_reconnect_enabled")
        val THEME = stringPreferencesKey("theme_preference")
    }

    val settingsFlow: Flow<VortexSettings> = context.vortexDataStore.data.map { prefs ->
        VortexSettings(
            activeProfileId = prefs[Keys.ACTIVE_PROFILE_ID],
            splitTunnelMode = SplitTunnelMode.fromName(
                prefs[Keys.SPLIT_MODE] ?: SplitTunnelMode.INCLUDE_ONLY.name
            ),
            splitTunnelPackages = prefs[Keys.SPLIT_PACKAGES] ?: emptySet(),
            exitNodeEnabled = prefs[Keys.EXIT_NODE_ENABLED] ?: false,
            selectedExitNodeId = prefs[Keys.SELECTED_EXIT_NODE_ID],
            killSwitchEnabled = prefs[Keys.KILL_SWITCH] ?: true,
            autoReconnectEnabled = prefs[Keys.AUTO_RECONNECT] ?: true,
            themePreference = ThemePreference.fromName(
                prefs[Keys.THEME] ?: ThemePreference.DARK.name
            )
        )
    }

    suspend fun currentSettings(): VortexSettings = settingsFlow.first()

    suspend fun setActiveProfileId(id: Long) {
        context.vortexDataStore.edit { it[Keys.ACTIVE_PROFILE_ID] = id }
    }

    suspend fun setSplitTunnelMode(mode: SplitTunnelMode) {
        context.vortexDataStore.edit { it[Keys.SPLIT_MODE] = mode.name }
    }

    suspend fun setSplitTunnelPackages(packages: Set<String>) {
        context.vortexDataStore.edit { it[Keys.SPLIT_PACKAGES] = packages }
    }

    suspend fun toggleSplitTunnelPackage(packageName: String) {
        context.vortexDataStore.edit { prefs ->
            val current = prefs[Keys.SPLIT_PACKAGES]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(packageName)) {
                current.remove(packageName)
            }
            prefs[Keys.SPLIT_PACKAGES] = current
        }
    }

    suspend fun setExitNodeEnabled(enabled: Boolean) {
        context.vortexDataStore.edit { it[Keys.EXIT_NODE_ENABLED] = enabled }
    }

    suspend fun setSelectedExitNodeId(id: Long?) {
        context.vortexDataStore.edit { prefs ->
            if (id == null) prefs.remove(Keys.SELECTED_EXIT_NODE_ID)
            else prefs[Keys.SELECTED_EXIT_NODE_ID] = id
        }
    }

    suspend fun setKillSwitchEnabled(enabled: Boolean) {
        context.vortexDataStore.edit { it[Keys.KILL_SWITCH] = enabled }
    }

    suspend fun setAutoReconnectEnabled(enabled: Boolean) {
        context.vortexDataStore.edit { it[Keys.AUTO_RECONNECT] = enabled }
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        context.vortexDataStore.edit { it[Keys.THEME] = theme.name }
    }
}
