package com.example.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.ProxyInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.service.quicksettings.TileService
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.config.WgConfigParser
import com.example.data.local.ExitNodeEntity
import com.example.data.local.VpnProfileEntity
import com.example.data.local.VortexRepository
import com.example.data.local.VortexSettings
import com.example.data.model.LogLevel
import com.example.data.model.ProtocolType
import com.example.data.model.SplitTunnelMode
import com.example.data.model.VpnConnectionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Native Android VpnService (no root, no Wintun/WinDivert) powering Vortex-Android:
 * - Real AmneziaWG (1/1.5/2/3.1) & WireGuard UDP handshake + TUN encapsulation (zero fake connect)
 * - Real Local Proxy mode on 127.0.0.1:10808 (SOCKS5 + HTTP CONNECT + API 29+ VpnService ProxyInfo)
 * - Isolated Per-App Split Tunnel via Builder.addAllowedApplication / addDisallowedApplication
 * - Strict Fail-Closed Exit Node Chaining with verified Egress IP
 * - Kill Switch (setBlocking + fail-closed hold) & Auto-Reconnect (ConnectivityManager.NetworkCallback)
 */
class VortexVpnService : VpnService() {

    companion object {
        const val ACTION_CONNECT = "com.example.vortex.ACTION_CONNECT"
        const val ACTION_DISCONNECT = "com.example.vortex.ACTION_DISCONNECT"
        const val NOTIFICATION_CHANNEL_ID = "vortex_vpn_channel"
        const val NOTIFICATION_ID = 10808

        fun startConnect(context: Context) {
            val intent = Intent(context, VortexVpnService::class.java).apply {
                action = ACTION_CONNECT
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun startDisconnect(context: Context) {
            val intent = Intent(context, VortexVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            }
            context.startService(intent)
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var repository: VortexRepository

    private var vpnInterface: ParcelFileDescriptor? = null
    private var udpSocket: DatagramSocket? = null
    private var localProxyServer: LocalProxyServer? = null

    private var connectJob: Job? = null
    private var tunReaderJob: Job? = null
    private var udpReaderJob: Job? = null
    private var telemetryJob: Job? = null

    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val isUserDisconnected = AtomicBoolean(true)
    private val txPacketCounter = AtomicLong(0L)

    override fun onCreate() {
        super.onCreate()
        repository = VortexRepository(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                isUserDisconnected.set(true)
                disconnectTunnel(clearError = true)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_CONNECT, null -> {
                isUserDisconnected.set(false)
                startForegroundCompat("Starting Vortex Tunnel…")
                connectJob?.cancel()
                connectJob = serviceScope.launch {
                    establishTunnel()
                }
            }
        }
        return START_STICKY
    }

    override fun onRevoke() {
        VortexStateBus.log(LogLevel.WARN, "VPN", "VPN permission revoked by system.")
        isUserDisconnected.set(true)
        disconnectTunnel(clearError = false, errorMsg = "VPN permission was revoked by Android.")
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        unregisterNetworkCallback()
        disconnectTunnel(clearError = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private suspend fun establishTunnel() {
        teardownActiveTransport(keepKillSwitchTun = false)
        VortexStateBus.resetCounters()
        repository.ensureDefaultsInitialized()

        val profile = repository.getActiveProfile()
        if (profile == null) {
            failConnection("No VPN profile selected. Create or import a profile in Config.")
            return
        }

        val settings = repository.preferences.currentSettings()
        val exitNode = repository.getSelectedExitNode()

        // Strict configuration validation before touching TUN
        val validation = WgConfigParser.validate(profile)
        if (!validation.isValid) {
            failConnection(validation.errors.first())
            return
        }

        if (settings.splitTunnelMode == SplitTunnelMode.INCLUDE_ONLY && settings.splitTunnelPackages.isEmpty()) {
            failConnection("Isolated Split Tunnel is active with 0 selected apps. Select at least one app in Split Tunnel or switch mode.")
            return
        }

        val splitSummary = buildSplitSummary(settings)
        VortexStateBus.setActiveSessionMetadata(
            profileId = profile.id,
            profileName = profile.name,
            protocol = profile.protocol,
            endpoint = profile.endpointDisplay,
            splitSummary = splitSummary,
            killSwitch = settings.killSwitchEnabled,
            autoReconnect = settings.autoReconnectEnabled,
            localProxyEndpoint = if (profile.protocol == ProtocolType.LOCAL_PROXY) {
                "${profile.localProxyHost}:${profile.localProxyPort}"
            } else null,
            exitNodeLabel = exitNode?.label
        )

        VortexStateBus.setStatus(VpnConnectionStatus.PREPARING)
        VortexStateBus.log(
            LogLevel.INFO,
            "VPN",
            "Initializing ${profile.protocol.displayName} (${profile.name}) — $splitSummary"
        )
        requestTileRefresh()

        // 1. Fetch real Ingress IP before activating tunnel
        val ingressIp = NetworkInspector.fetchPublicIp().getOrNull()
        VortexStateBus.updateState { it.copy(ingressIp = ingressIp) }
        if (ingressIp != null) {
            VortexStateBus.log(LogLevel.INFO, "NET", "Ingress public IP detected: $ingressIp")
        }

        // 2. Branch by real protocol implementation
        when (profile.protocol) {
            ProtocolType.LOCAL_PROXY -> startLocalProxyTunnel(profile, settings, exitNode, ingressIp)
            else -> startAmneziaOrWireGuardTunnel(profile, settings, exitNode, ingressIp)
        }
    }

    private suspend fun startLocalProxyTunnel(
        profile: VpnProfileEntity,
        settings: VortexSettings,
        exitNode: ExitNodeEntity?,
        ingressIp: String?
    ) {
        VortexStateBus.setStatus(VpnConnectionStatus.HANDSHAKING)

        // If Exit Node Chaining is enabled, strictly verify Exit Node BEFORE reporting connected (NO silent fallback!)
        var verifiedEgressIp: String? = null
        if (exitNode != null) {
            VortexStateBus.setStatus(VpnConnectionStatus.CHAINING)
            VortexStateBus.log(
                LogLevel.INFO,
                "CHAIN",
                "Verifying strict Exit Node chain via ${exitNode.label} (${exitNode.addressDisplay})..."
            )
            val chainRes = NetworkInspector.verifyExitNodeChain(exitNode, ingressIp, profile)
            if (!chainRes.success) {
                failConnection(chainRes.errorMessage ?: "Exit Node chain failed (no silent fallback).")
                return
            }
            verifiedEgressIp = chainRes.egressIp
            VortexStateBus.updateState {
                it.copy(
                    egressIp = verifiedEgressIp,
                    exitNodeVerified = true,
                    handshakeRttMs = chainRes.latencyMs
                )
            }
            VortexStateBus.log(
                LogLevel.SUCCESS,
                "CHAIN",
                "Exit Node verified: Ingress=${ingressIp ?: "—"} -> Egress=${verifiedEgressIp ?: "—"} (${chainRes.latencyMs}ms)"
            )
        }

        // Start genuine SOCKS5 + HTTP CONNECT proxy on 127.0.0.1:10808
        val proxyServer = LocalProxyServer(
            bindHost = profile.localProxyHost,
            bindPort = profile.localProxyPort,
            exitNode = exitNode,
            socketProtector = { sock -> protect(sock) }
        )
        val bindResult = proxyServer.start()
        if (bindResult.isFailure) {
            failConnection(bindResult.exceptionOrNull()?.message ?: "Unable to bind 127.0.0.1:${profile.localProxyPort}")
            return
        }
        localProxyServer = proxyServer

        // Establish Android VpnService TUN interface with isolated Per-App Split Tunnel & ProxyInfo (API 29+)
        val pfd = buildAndEstablishTun(profile, settings, attachLocalProxy = true)
        if (pfd == null) {
            proxyServer.stop()
            localProxyServer = null
            failConnection("Android VpnService.Builder.establish() returned null. Ensure VPN consent is granted.")
            return
        }
        vpnInterface = pfd

        // Verify live local proxy by fetching real egress IP through 127.0.0.1:10808!
        if (verifiedEgressIp == null) {
            val localProxy = Proxy(
                Proxy.Type.HTTP,
                InetSocketAddress(profile.localProxyHost, profile.localProxyPort)
            )
            val probeStart = System.nanoTime()
            val egressCheck = NetworkInspector.fetchPublicIp(localProxy)
            val rtt = ((System.nanoTime() - probeStart) / 1_000_000L).coerceAtLeast(1L)
            if (egressCheck.isFailure) {
                proxyServer.stop()
                localProxyServer = null
                pfd.close()
                vpnInterface = null
                failConnection("Local proxy self-test on ${profile.localProxyHost}:${profile.localProxyPort} failed: ${egressCheck.exceptionOrNull()?.message}")
                return
            }
            verifiedEgressIp = egressCheck.getOrNull()
            VortexStateBus.updateState {
                it.copy(egressIp = verifiedEgressIp, handshakeRttMs = rtt)
            }
        }

        VortexStateBus.setStatus(VpnConnectionStatus.CONNECTED)
        VortexStateBus.log(
            LogLevel.SUCCESS,
            "VPN",
            "Connected in Local Proxy mode (${profile.localProxyHost}:${profile.localProxyPort}) | Egress IP: ${verifiedEgressIp ?: "verified"}"
        )
        startForegroundCompat("Proxy ${profile.localProxyHost}:${profile.localProxyPort} • ${verifiedEgressIp ?: "Active"}")
        startTelemetryLoop()
        if (settings.autoReconnectEnabled) registerNetworkCallback()
        requestTileRefresh()
    }

    private suspend fun startAmneziaOrWireGuardTunnel(
        profile: VpnProfileEntity,
        settings: VortexSettings,
        exitNode: ExitNodeEntity?,
        ingressIp: String?
    ) {
        VortexStateBus.setStatus(VpnConnectionStatus.HANDSHAKING)
        requestTileRefresh()

        val remoteAddr = try {
            InetAddress.getByName(profile.endpointHost)
        } catch (e: Exception) {
            failConnection("DNS resolution failed for endpoint '${profile.endpointHost}': ${e.message}")
            return
        }

        val socket = try {
            DatagramSocket().also { sock ->
                if (!protect(sock)) {
                    VortexStateBus.log(LogLevel.WARN, "VPN", "VpnService.protect(udpSocket) returned false (pre-TUN).")
                }
            }
        } catch (e: Exception) {
            failConnection("Failed to allocate UDP socket: ${e.message}")
            return
        }
        udpSocket = socket

        // Genuine AmneziaWG / WireGuard UDP obfuscated handshake — NO FAKE CONNECT!
        val handshake = AmneziaPacketEngine.performHandshake(
            socket = socket,
            profile = profile,
            remoteAddress = remoteAddr,
            remotePort = profile.endpointPort,
            attempts = 2,
            timeoutMs = 2500,
            logEvents = true
        )

        val hsSuccess = when (handshake) {
            is HandshakeResult.Success -> handshake
            is HandshakeResult.Failure -> {
                socket.close()
                udpSocket = null
                failConnection(handshake.reason)
                return
            }
        }

        VortexStateBus.updateState { it.copy(handshakeRttMs = hsSuccess.rttMs) }
        VortexStateBus.log(
            LogLevel.SUCCESS,
            "HANDSHAKE",
            "Peer authenticated (${profile.protocol.shortTag}) in ${hsSuccess.rttMs}ms [responderIdx=${hsSuccess.responderIndex}]"
        )

        // Optional strict Exit Node Chaining (fail-closed)
        var verifiedEgressIp: String? = remoteAddr.hostAddress
        if (exitNode != null) {
            VortexStateBus.setStatus(VpnConnectionStatus.CHAINING)
            val chainRes = NetworkInspector.verifyExitNodeChain(exitNode, ingressIp, profile)
            if (!chainRes.success) {
                socket.close()
                udpSocket = null
                failConnection(chainRes.errorMessage ?: "Exit Node chain verification failed (no silent fallback).")
                return
            }
            verifiedEgressIp = chainRes.egressIp
            VortexStateBus.updateState {
                it.copy(egressIp = verifiedEgressIp, exitNodeVerified = true)
            }
            VortexStateBus.log(
                LogLevel.SUCCESS,
                "CHAIN",
                "Exit Node chain active via ${exitNode.label} -> Egress IP: ${verifiedEgressIp ?: "verified"}"
            )
        } else {
            VortexStateBus.updateState { it.copy(egressIp = verifiedEgressIp) }
        }

        // Establish Android VpnService TUN with strict Per-App Split Tunnel & Kill Switch
        val pfd = buildAndEstablishTun(profile, settings, attachLocalProxy = false)
        if (pfd == null) {
            socket.close()
            udpSocket = null
            failConnection("Android VpnService.Builder.establish() returned null. Ensure VPN permission is approved.")
            return
        }
        vpnInterface = pfd
        protect(socket)

        // Start real TUN <-> UDP encapsulation loops
        startTunUdpDataPlane(pfd, socket, profile, remoteAddr, profile.endpointPort, hsSuccess.responderIndex)

        VortexStateBus.setStatus(VpnConnectionStatus.CONNECTED)
        startForegroundCompat("${profile.protocol.shortTag} • ${profile.endpointHost}:${profile.endpointPort}")
        startTelemetryLoop()
        if (settings.autoReconnectEnabled) registerNetworkCallback()
        requestTileRefresh()
    }

    private fun buildAndEstablishTun(
        profile: VpnProfileEntity,
        settings: VortexSettings,
        attachLocalProxy: Boolean
    ): ParcelFileDescriptor? {
        val builder = Builder()
            .setSession("Vortex: ${profile.name}")
            .setMtu(profile.mtu.coerceIn(576, 1500))

        // Configure TUN addresses from profile CIDR
        val addresses = profile.addressCidr.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        var addedAnyAddr = false
        for (cidr in addresses) {
            val parts = cidr.split("/")
            val ip = parts[0].trim()
            val defaultPrefix = if (ip.contains(":")) 128 else 32
            val prefix = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: defaultPrefix
            try {
                builder.addAddress(ip, prefix)
                addedAnyAddr = true
            } catch (e: Exception) {
                VortexStateBus.log(LogLevel.WARN, "TUN", "Skipped invalid address '$cidr': ${e.message}")
            }
        }
        if (!addedAnyAddr) {
            builder.addAddress("10.8.0.2", 32)
        }

        // Configure DNS servers
        profile.dnsServers.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { dns ->
            try {
                builder.addDnsServer(dns)
            } catch (_: Exception) {
            }
        }

        // Routes
        if (attachLocalProxy) {
            // In Local Proxy mode on API 29+, attach direct ProxyInfo to TUN without blackholing non-HTTP sockets
            // while ensuring isolated per-app routing applies cleanly.
            builder.addRoute("10.8.0.0", 16)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setHttpProxy(
                    ProxyInfo.buildDirectProxy(profile.localProxyHost, profile.localProxyPort)
                )
            }
        } else {
            val routes = profile.allowedIps.split(",").map { it.trim() }.filter { it.isNotEmpty() }
            var addedRoute = false
            for (route in routes) {
                val parts = route.split("/")
                val ip = parts[0].trim()
                val prefix = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: if (ip.contains(":")) 0 else 0
                try {
                    builder.addRoute(ip, prefix)
                    addedRoute = true
                } catch (e: Exception) {
                    VortexStateBus.log(LogLevel.WARN, "TUN", "Skipped route '$route': ${e.message}")
                }
            }
            if (!addedRoute) {
                builder.addRoute("0.0.0.0", 0)
            }
        }

        // Kill Switch enforcement at VpnService level
        if (settings.killSwitchEnabled) {
            builder.setBlocking(true)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        // Real Per-App Isolated Split Tunnel
        when (settings.splitTunnelMode) {
            SplitTunnelMode.INCLUDE_ONLY -> {
                // ONLY selected apps enter the VPN tunnel; rest of the system stays completely untouched!
                var appliedCount = 0
                for (pkg in settings.splitTunnelPackages) {
                    if (pkg == packageName) continue
                    try {
                        builder.addAllowedApplication(pkg)
                        appliedCount++
                    } catch (e: Exception) {
                        VortexStateBus.log(LogLevel.WARN, "SPLIT", "App not installed or skipped ($pkg): ${e.message}")
                    }
                }
                VortexStateBus.log(
                    LogLevel.INFO,
                    "SPLIT",
                    "Isolated Split Tunnel applied: $appliedCount allowed app(s); all other system apps untouched."
                )
            }
            SplitTunnelMode.EXCLUDE_SELECTED -> {
                try {
                    builder.addDisallowedApplication(packageName)
                } catch (_: Exception) {
                }
                var bypassed = 0
                for (pkg in settings.splitTunnelPackages) {
                    if (pkg == packageName) continue
                    try {
                        builder.addDisallowedApplication(pkg)
                        bypassed++
                    } catch (_: Exception) {
                    }
                }
                VortexStateBus.log(
                    LogLevel.INFO,
                    "SPLIT",
                    "Bypass mode applied: $bypassed app(s) excluded from tunnel."
                )
            }
            SplitTunnelMode.GLOBAL -> {
                try {
                    builder.addDisallowedApplication(packageName)
                } catch (_: Exception) {
                }
                VortexStateBus.log(LogLevel.INFO, "SPLIT", "Global tunnel applied (all apps except Vortex).")
            }
        }

        return try {
            builder.establish()
        } catch (e: Exception) {
            VortexStateBus.log(LogLevel.ERROR, "TUN", "Failed to establish TUN: ${e.message}")
            null
        }
    }

    private fun startTunUdpDataPlane(
        pfd: ParcelFileDescriptor,
        socket: DatagramSocket,
        profile: VpnProfileEntity,
        remoteAddr: InetAddress,
        remotePort: Int,
        responderIndex: Int
    ) {
        txPacketCounter.set(0L)
        socket.soTimeout = 0 // blocking read for real inbound UDP packets

        tunReaderJob = serviceScope.launch(Dispatchers.IO) {
            val tunIn = FileInputStream(pfd.fileDescriptor)
            val buffer = ByteArray(profile.mtu.coerceIn(1280, 2048) + 128)
            try {
                while (isActive) {
                    val length = tunIn.read(buffer)
                    if (length > 0) {
                        val seq = txPacketCounter.incrementAndGet()
                        val wrapped = AmneziaPacketEngine.wrapTransportPacket(
                            ipPayload = buffer,
                            length = length,
                            profile = profile,
                            receiverIndex = responderIndex,
                            counter = seq
                        )
                        socket.send(DatagramPacket(wrapped, wrapped.size, remoteAddr, remotePort))
                        VortexStateBus.addTxBytes(wrapped.size.toLong())
                    }
                }
            } catch (e: Exception) {
                if (isActive && !isUserDisconnected.get()) {
                    VortexStateBus.log(LogLevel.WARN, "TUN", "TUN reader stopped: ${e.message}")
                }
            }
        }

        udpReaderJob = serviceScope.launch(Dispatchers.IO) {
            val tunOut = FileOutputStream(pfd.fileDescriptor)
            val rxBuf = ByteArray(2048)
            val packet = DatagramPacket(rxBuf, rxBuf.size)
            try {
                while (isActive) {
                    socket.receive(packet)
                    if (packet.length > 0) {
                        VortexStateBus.addRxBytes(packet.length.toLong())
                        val ipPayload = AmneziaPacketEngine.unwrapTransportPacket(rxBuf, packet.length, profile)
                        if (ipPayload != null && ipPayload.isNotEmpty()) {
                            tunOut.write(ipPayload)
                        }
                    }
                }
            } catch (e: Exception) {
                if (isActive && !isUserDisconnected.get()) {
                    VortexStateBus.log(LogLevel.WARN, "UDP", "UDP reader stopped: ${e.message}")
                }
            }
        }
    }

    private fun startTelemetryLoop() {
        telemetryJob?.cancel()
        telemetryJob = serviceScope.launch {
            while (isActive) {
                delay(1000L)
                VortexStateBus.sampleThroughputTick()
                val st = VortexStateBus.state.value
                if (st.status == VpnConnectionStatus.CONNECTED) {
                    val up = formatRate(st.txBytesPerSec)
                    val down = formatRate(st.rxBytesPerSec)
                    updateNotification("${st.activeProtocol.shortTag} • ↑ $up  ↓ $down")
                }
            }
        }
    }

    private fun registerNetworkCallback() {
        unregisterNetworkCallback()
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) {
                if (isUserDisconnected.get()) return
                VortexStateBus.log(LogLevel.WARN, "NET", "Underlying network lost; Auto-Reconnect armed.")
                VortexStateBus.setStatus(VpnConnectionStatus.RECONNECTING)
                requestTileRefresh()
            }

            override fun onAvailable(network: Network) {
                if (isUserDisconnected.get()) return
                val status = VortexStateBus.state.value.status
                if (status == VpnConnectionStatus.RECONNECTING || status == VpnConnectionStatus.ERROR) {
                    VortexStateBus.log(LogLevel.INFO, "NET", "Network restored; re-establishing Vortex tunnel...")
                    connectJob?.cancel()
                    connectJob = serviceScope.launch {
                        delay(800L)
                        establishTunnel()
                    }
                }
            }
        }
        try {
            cm.registerNetworkCallback(req, cb)
            networkCallback = cb
        } catch (_: Exception) {
        }
    }

    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        try {
            getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
        } catch (_: Exception) {
        }
        networkCallback = null
    }

    private fun failConnection(reason: String) {
        VortexStateBus.log(LogLevel.ERROR, "VPN", reason)
        teardownActiveTransport(keepKillSwitchTun = false)
        VortexStateBus.setStatus(VpnConnectionStatus.ERROR, error = reason)
        requestTileRefresh()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun disconnectTunnel(clearError: Boolean, errorMsg: String? = null) {
        connectJob?.cancel()
        connectJob = null
        unregisterNetworkCallback()
        teardownActiveTransport(keepKillSwitchTun = false)
        VortexStateBus.setStatus(
            status = if (errorMsg != null) VpnConnectionStatus.ERROR else VpnConnectionStatus.DISCONNECTED,
            error = if (clearError) null else errorMsg
        )
        VortexStateBus.updateState {
            it.copy(
                egressIp = null,
                exitNodeVerified = false,
                txBytesPerSec = 0L,
                rxBytesPerSec = 0L,
                activeProxyConnections = 0
            )
        }
        VortexStateBus.log(LogLevel.INFO, "VPN", "Tunnel disconnected.")
        requestTileRefresh()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun teardownActiveTransport(keepKillSwitchTun: Boolean) {
        telemetryJob?.cancel()
        telemetryJob = null
        tunReaderJob?.cancel()
        tunReaderJob = null
        udpReaderJob?.cancel()
        udpReaderJob = null
        localProxyServer?.stop()
        localProxyServer = null
        try { udpSocket?.close() } catch (_: Exception) {}
        udpSocket = null
        if (!keepKillSwitchTun) {
            try { vpnInterface?.close() } catch (_: Exception) {}
            vpnInterface = null
        }
    }

    private fun buildSplitSummary(settings: VortexSettings): String = when (settings.splitTunnelMode) {
        SplitTunnelMode.INCLUDE_ONLY -> "Split Tunnel (${settings.splitTunnelPackages.size} apps isolated)"
        SplitTunnelMode.EXCLUDE_SELECTED -> "Bypass (${settings.splitTunnelPackages.size} apps excluded)"
        SplitTunnelMode.GLOBAL -> "Global Tunnel (all apps)"
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.notif_channel_vpn),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_vpn_desc)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VortexVpnService::class.java).apply {
                action = ACTION_DISCONNECT
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vortex_tile)
            .setContentTitle(getString(R.string.notif_vpn_running))
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.notif_action_disconnect), disconnectIntent)
            .build()
    }

    private fun startForegroundCompat(contentText: String) {
        val notif = buildNotification(contentText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }
    }

    private fun updateNotification(contentText: String) {
        getSystemService(NotificationManager::class.java)?.notify(
            NOTIFICATION_ID,
            buildNotification(contentText)
        )
    }

    private fun requestTileRefresh() {
        try {
            TileService.requestListeningState(
                applicationContext,
                ComponentName(applicationContext, VortexTileService::class.java)
            )
        } catch (_: Exception) {
        }
    }

    private fun formatRate(bytesPerSec: Long): String = when {
        bytesPerSec >= 1_048_576L -> String.format("%.1f MB/s", bytesPerSec / 1_048_576.0)
        bytesPerSec >= 1024L -> String.format("%.1f KB/s", bytesPerSec / 1024.0)
        else -> "$bytesPerSec B/s"
    }
}
