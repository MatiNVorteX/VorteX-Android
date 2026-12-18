package com.example

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.VpnConnectionStatus
import com.example.ui.VortexRootScreen
import com.example.ui.VortexViewModel
import com.example.ui.theme.VortexTheme

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_AUTO_CONNECT = "com.example.vortex.EXTRA_AUTO_CONNECT"
    }

    private val viewModel: VortexViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val shouldAutoConnect = intent?.getBooleanExtra(EXTRA_AUTO_CONNECT, false) == true

        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val vpnState by viewModel.vpnState.collectAsStateWithLifecycle()

            val vpnPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    viewModel.startVpnService()
                } else {
                    viewModel.showMessage("Android VPN permission was denied.")
                }
            }

            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { _ ->
                // Proceed to VPN consent regardless of optional notification grant
                val prepareIntent = VpnService.prepare(this@MainActivity)
                if (prepareIntent != null) {
                    vpnPermissionLauncher.launch(prepareIntent)
                } else {
                    viewModel.startVpnService()
                }
            }

            fun initiateConnectOrDisconnect() {
                val active = vpnState.status == VpnConnectionStatus.CONNECTED ||
                    vpnState.status == VpnConnectionStatus.PREPARING ||
                    vpnState.status == VpnConnectionStatus.HANDSHAKING ||
                    vpnState.status == VpnConnectionStatus.CHAINING ||
                    vpnState.status == VpnConnectionStatus.RECONNECTING
                if (active) {
                    viewModel.disconnectVpnService()
                    return
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    return
                }

                val prepareIntent = VpnService.prepare(this@MainActivity)
                if (prepareIntent != null) {
                    vpnPermissionLauncher.launch(prepareIntent)
                } else {
                    viewModel.startVpnService()
                }
            }

            LaunchedEffect(shouldAutoConnect) {
                if (shouldAutoConnect) {
                    initiateConnectOrDisconnect()
                }
            }

            VortexTheme(themePreference = settings.themePreference) {
                VortexRootScreen(
                    viewModel = viewModel,
                    onRequestVpnToggle = { initiateConnectOrDisconnect() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}
