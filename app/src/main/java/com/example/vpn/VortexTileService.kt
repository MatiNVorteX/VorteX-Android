package com.example.vpn

import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.example.MainActivity
import com.example.data.model.VpnConnectionStatus

/**
 * Android Quick Settings Tile in the top notification shade for instant Connect/Disconnect.
 */
class VortexTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTileUi()
    }

    override fun onClick() {
        super.onClick()
        val current = VortexStateBus.state.value.status
        val isActive = current == VpnConnectionStatus.CONNECTED ||
            current == VpnConnectionStatus.PREPARING ||
            current == VpnConnectionStatus.HANDSHAKING ||
            current == VpnConnectionStatus.CHAINING ||
            current == VpnConnectionStatus.RECONNECTING

        if (isActive) {
            VortexVpnService.startDisconnect(applicationContext)
        } else {
            val prepareIntent = VpnService.prepare(applicationContext)
            if (prepareIntent != null) {
                // VPN consent dialog must be approved via Activity first
                val launchIntent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    putExtra(MainActivity.EXTRA_AUTO_CONNECT, true)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val pi = PendingIntent.getActivity(
                        this,
                        100,
                        launchIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    startActivityAndCollapse(pi)
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(launchIntent)
                }
            } else {
                VortexVpnService.startConnect(applicationContext)
            }
        }
        syncTileUi()
    }

    private fun syncTileUi() {
        val tile = qsTile ?: return
        val runtime = VortexStateBus.state.value
        tile.label = "Vortex VPN"
        when (runtime.status) {
            VpnConnectionStatus.CONNECTED -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = runtime.activeProtocol.shortTag
                }
            }
            VpnConnectionStatus.PREPARING,
            VpnConnectionStatus.HANDSHAKING,
            VpnConnectionStatus.CHAINING,
            VpnConnectionStatus.RECONNECTING -> {
                tile.state = Tile.STATE_ACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Connecting…"
                }
            }
            VpnConnectionStatus.ERROR -> {
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Error"
                }
            }
            VpnConnectionStatus.DISCONNECTED -> {
                tile.state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    tile.subtitle = "Off"
                }
            }
        }
        tile.updateTile()
    }
}
