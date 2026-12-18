package com.example.scanner

import com.example.crypto.VortexCrypto
import com.example.data.local.VpnProfileEntity
import com.example.data.model.ScanMode
import com.example.data.model.ScanResultItem
import com.example.vpn.AmneziaPacketEngine
import com.example.vpn.HandshakeResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.math.abs

data class ScannerUiState(
    val isScanning: Boolean = false,
    val totalTargets: Int = 0,
    val completedTargets: Int = 0,
    val aliveCount: Int = 0,
    val mode: ScanMode = ScanMode.DUAL_HYBRID,
    val concurrency: Int = 8,
    val timeoutMs: Int = 1800,
    val sniHost: String = "cloudflare.com",
    val targetInput: String = "162.159.192.1:2408\n162.159.193.1:2408\n162.159.195.1:2408\n1.1.1.1:443\n1.0.0.1:443\n8.8.8.8:443",
    val results: List<ScanResultItem> = emptyList(),
    val statusMessage: String = "Ready to scan endpoints with active AmneziaWG obfuscation parameters."
)

data class ScanTarget(
    val host: String,
    val port: Int,
    val sni: String
)

/**
 * Asynchronous AmneziaWG / Endpoint / SNI scanner built with Kotlin Coroutines + Semaphore concurrency.
 * Never blocks UI; supports immediate stop/restart and applies active AWG obfuscation parameters.
 */
class AmneziaScannerEngine {

    private val _state = MutableStateFlow(ScannerUiState())
    val state: StateFlow<ScannerUiState> = _state.asStateFlow()

    private var scanJob: Job? = null

    fun updateTargetInput(input: String) {
        _state.update { it.copy(targetInput = input) }
    }

    fun updateSniHost(sni: String) {
        _state.update { it.copy(sniHost = sni) }
    }

    fun updateScanMode(mode: ScanMode) {
        _state.update { it.copy(mode = mode) }
    }

    fun updateConcurrency(value: Int) {
        _state.update { it.copy(concurrency = value.coerceIn(1, 32)) }
    }

    fun updateTimeoutMs(value: Int) {
        _state.update { it.copy(timeoutMs = value.coerceIn(400, 6000)) }
    }

    fun clearResults() {
        _state.update {
            it.copy(
                results = emptyList(),
                completedTargets = 0,
                totalTargets = 0,
                aliveCount = 0,
                statusMessage = "Results cleared."
            )
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        _state.update {
            it.copy(
                isScanning = false,
                statusMessage = "Scan stopped (${it.completedTargets}/${it.totalTargets} checked, ${it.aliveCount} reachable)."
            )
        }
    }

    fun startScan(scope: CoroutineScope, activeProfile: VpnProfileEntity) {
        stopScan()
        val snapshot = _state.value
        val targets = parseTargets(snapshot.targetInput, snapshot.sniHost, activeProfile.endpointPort)
        if (targets.isEmpty()) {
            _state.update { it.copy(statusMessage = "Enter at least one valid IP:Port, CIDR, or Endpoint.") }
            return
        }

        // Ensure valid ephemeral keys exist for AWG UDP probe packets even if profile peer key is blank
        val probeProfile = if (VortexCrypto.isValidKey(activeProfile.privateKey) && VortexCrypto.isValidKey(activeProfile.peerPublicKey)) {
            activeProfile
        } else {
            val pair = VortexCrypto.generateKeyPair()
            activeProfile.copy(
                privateKey = if (VortexCrypto.isValidKey(activeProfile.privateKey)) activeProfile.privateKey else pair.privateKeyBase64,
                peerPublicKey = if (VortexCrypto.isValidKey(activeProfile.peerPublicKey)) activeProfile.peerPublicKey else pair.publicKeyBase64
            )
        }

        _state.update {
            it.copy(
                isScanning = true,
                totalTargets = targets.size,
                completedTargets = 0,
                aliveCount = 0,
                results = emptyList(),
                statusMessage = "Scanning ${targets.size} targets (${snapshot.mode.displayName}) using ${activeProfile.protocol.shortTag} [Jc=${activeProfile.jc}, S1=${activeProfile.s1}, Jitter=${activeProfile.jitterMs}ms]..."
            )
        }

        scanJob = scope.launch(Dispatchers.IO) {
            val semaphore = Semaphore(snapshot.concurrency)
            try {
                coroutineScope {
                    targets.map { target ->
                        async {
                            semaphore.withPermit {
                                if (!isActive) return@withPermit
                                val item = probeTarget(
                                    target = target,
                                    profile = probeProfile,
                                    mode = snapshot.mode,
                                    timeoutMs = snapshot.timeoutMs
                                )
                                _state.update { cur ->
                                    val updated = (cur.results + item).sortedWith(
                                        compareByDescending<ScanResultItem> { it.reachable }
                                            .thenBy { if (it.rttMs > 0) it.rttMs else Long.MAX_VALUE }
                                    )
                                    cur.copy(
                                        completedTargets = cur.completedTargets + 1,
                                        aliveCount = cur.aliveCount + if (item.reachable) 1 else 0,
                                        results = updated
                                    )
                                }
                            }
                        }
                    }.awaitAll()
                }
                _state.update { cur ->
                    cur.copy(
                        isScanning = false,
                        statusMessage = "Scan complete: ${cur.aliveCount}/${cur.totalTargets} reachable."
                    )
                }
            } catch (_: kotlinx.coroutines.CancellationException) {
                // Stopped gracefully
            }
        }
    }

    private suspend fun probeTarget(
        target: ScanTarget,
        profile: VpnProfileEntity,
        mode: ScanMode,
        timeoutMs: Int
    ): ScanResultItem {
        val id = "${target.host}:${target.port}"
        return try {
            val address = InetAddress.getByName(target.host)
            when (mode) {
                ScanMode.AWG_UDP_OBFUSCATED -> probeAwgUdp(id, target, address, profile, timeoutMs)
                ScanMode.TLS_SNI_HANDSHAKE -> probeTlsSni(id, target, address, profile, timeoutMs)
                ScanMode.DUAL_HYBRID -> {
                    val awgRes = probeAwgUdp(id, target, address, profile, timeoutMs)
                    if (awgRes.reachable) {
                        awgRes
                    } else {
                        val tlsRes = probeTlsSni(id, target, address, profile, timeoutMs)
                        if (tlsRes.reachable) tlsRes else awgRes
                    }
                }
            }
        } catch (e: Exception) {
            ScanResultItem(
                id = id,
                host = target.host,
                port = target.port,
                sni = target.sni,
                protocolTag = profile.protocol.shortTag,
                rttMs = -1L,
                jitterMs = 0L,
                packetLossPercent = 100,
                reachable = false,
                signalDetail = "DNS/Host error: ${e.message ?: "unresolvable"}"
            )
        }
    }

    private suspend fun probeAwgUdp(
        id: String,
        target: ScanTarget,
        address: InetAddress,
        profile: VpnProfileEntity,
        timeoutMs: Int
    ): ScanResultItem {
        val rtts = mutableListOf<Long>()
        var awgMatched = false
        var lastDetail = "No UDP response"

        repeat(2) {
            DatagramSocket().use { socket ->
                val result = AmneziaPacketEngine.performHandshake(
                    socket = socket,
                    profile = profile.copy(endpointHost = target.host, endpointPort = target.port),
                    remoteAddress = address,
                    remotePort = target.port,
                    attempts = 1,
                    timeoutMs = timeoutMs,
                    logEvents = false
                )
                when (result) {
                    is HandshakeResult.Success -> {
                        rtts.add(result.rttMs)
                        awgMatched = true
                        lastDetail = "${profile.protocol.shortTag} H2/H3 reply (${result.bytesReceived} B)"
                    }
                    is HandshakeResult.Failure -> {
                        lastDetail = result.reason.take(72)
                    }
                }
            }
        }

        val avgRtt = if (rtts.isNotEmpty()) rtts.average().toLong() else -1L
        val jitter = if (rtts.size >= 2) abs(rtts[1] - rtts[0]) else 0L
        val loss = ((2 - rtts.size) * 100) / 2

        return ScanResultItem(
            id = id,
            host = target.host,
            port = target.port,
            sni = target.sni,
            protocolTag = profile.protocol.shortTag,
            rttMs = avgRtt,
            jitterMs = jitter,
            packetLossPercent = loss,
            reachable = awgMatched,
            signalDetail = lastDetail
        )
    }

    private fun probeTlsSni(
        id: String,
        target: ScanTarget,
        address: InetAddress,
        profile: VpnProfileEntity,
        timeoutMs: Int
    ): ScanResultItem {
        val rtts = mutableListOf<Long>()
        var lastCipher = ""
        var lastError = ""

        repeat(2) {
            val startNs = System.nanoTime()
            try {
                val raw = Socket()
                raw.connect(InetSocketAddress(address, target.port), timeoutMs)
                raw.soTimeout = timeoutMs
                val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val sslSocket = factory.createSocket(raw, target.sni.ifBlank { target.host }, target.port, true) as SSLSocket
                sslSocket.use { s ->
                    if (target.sni.isNotBlank()) {
                        val params = s.sslParameters
                        params.serverNames = listOf(SNIHostName(target.sni))
                        s.sslParameters = params
                    }
                    s.soTimeout = timeoutMs
                    s.startHandshake()
                    val rtt = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    rtts.add(rtt)
                    lastCipher = s.session.protocol
                }
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
            }
        }

        val avgRtt = if (rtts.isNotEmpty()) rtts.average().toLong() else -1L
        val jitter = if (rtts.size >= 2) abs(rtts[1] - rtts[0]) else 0L
        val loss = ((2 - rtts.size) * 100) / 2
        val ok = rtts.isNotEmpty()

        return ScanResultItem(
            id = id,
            host = target.host,
            port = target.port,
            sni = target.sni,
            protocolTag = if (ok) "$lastCipher / SNI" else profile.protocol.shortTag,
            rttMs = avgRtt,
            jitterMs = jitter,
            packetLossPercent = loss,
            reachable = ok,
            signalDetail = if (ok) "TLS SNI OK (${target.sni.ifBlank { target.host }})" else lastError.take(72)
        )
    }

    /**
     * Parses lines of `IP:Port`, `Host`, or `CIDR/24:Port` (up to 64 sampled hosts per CIDR) into targets.
     */
    fun parseTargets(rawInput: String, defaultSni: String, defaultPort: Int): List<ScanTarget> {
        val out = mutableListOf<ScanTarget>()
        rawInput.lines()
            .map { it.substringBefore('#').trim() }
            .filter { it.isNotEmpty() }
            .forEach { line ->
                // Support optional inline SNI: host:port|sni
                val pipeParts = line.split("|")
                val endpointPart = pipeParts[0].trim()
                val sni = pipeParts.getOrNull(1)?.trim()?.ifBlank { defaultSni } ?: defaultSni

                if (endpointPart.contains("/")) {
                    // Expand CIDR e.g. 162.159.192.0/24:2408 or 162.159.192.0/24
                    val (cidrPart, port) = if (endpointPart.contains(":")) {
                        val idx = endpointPart.lastIndexOf(':')
                        endpointPart.substring(0, idx) to (endpointPart.substring(idx + 1).toIntOrNull() ?: defaultPort)
                    } else {
                        endpointPart to defaultPort
                    }
                    val baseIp = cidrPart.substringBefore("/")
                    val prefix = cidrPart.substringAfter("/", "24").toIntOrNull() ?: 24
                    val octets = baseIp.split(".").mapNotNull { it.toIntOrNull() }
                    if (octets.size == 4 && prefix in 24..32) {
                        val hostCount = (1 shl (32 - prefix)).coerceAtMost(32)
                        val startLast = octets[3].coerceIn(1, 254)
                        for (i in 0 until hostCount) {
                            val lastOctet = (startLast + i).coerceAtMost(254)
                            out.add(ScanTarget("${octets[0]}.${octets[1]}.${octets[2]}.$lastOctet", port, sni))
                        }
                    }
                } else {
                    val lastColon = endpointPart.lastIndexOf(':')
                    val (host, port) = if (lastColon > 0 && !endpointPart.endsWith("]")) {
                        endpointPart.substring(0, lastColon).trim() to
                            (endpointPart.substring(lastColon + 1).trim().toIntOrNull() ?: defaultPort)
                    } else {
                        endpointPart to defaultPort
                    }
                    if (host.isNotBlank() && port in 1..65535) {
                        out.add(ScanTarget(host, port, sni))
                    }
                }
            }
        return out.distinctBy { "${it.host}:${it.port}" }.take(128)
    }
}
