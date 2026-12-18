package com.example.vpn

import com.example.data.local.ExitNodeEntity
import com.example.data.local.VpnProfileEntity
import com.example.data.model.ChainVerificationResult
import com.example.data.model.ExitNodeType
import com.example.data.model.ProtocolType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Fetches real public ingress/egress IP addresses and performs strict, fail-closed
 * Exit Node Chaining verification (zero silent fallback).
 */
object NetworkInspector {

    private val ipEndpoints = listOf(
        "https://api.ipify.org",
        "https://ifconfig.me/ip",
        "https://icanhazip.com"
    )

    private val baseClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(7, TimeUnit.SECONDS)
        .build()

    suspend fun fetchPublicIp(proxy: Proxy? = null, proxyUser: String = "", proxyPass: String = ""): Result<String> =
        withContext(Dispatchers.IO) {
            val client = if (proxy == null) {
                baseClient
            } else {
                baseClient.newBuilder()
                    .proxy(proxy)
                    .apply {
                        if (proxyUser.isNotBlank()) {
                            proxyAuthenticator { _, response ->
                                val credential = Credentials.basic(proxyUser, proxyPass)
                                response.request.newBuilder()
                                    .header("Proxy-Authorization", credential)
                                    .build()
                            }
                        }
                    }
                    .build()
            }

            var lastError: Throwable? = null
            for (url in ipEndpoints) {
                try {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", "Vortex-Android/1.0")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string()?.trim().orEmpty()
                            if (body.isNotBlank() && body.length <= 64 && !body.contains('<')) {
                                return@withContext Result.success(body)
                            }
                        }
                        lastError = IllegalStateException("HTTP ${resp.code} from $url")
                    }
                } catch (e: Exception) {
                    lastError = e
                }
            }
            Result.failure(lastError ?: IllegalStateException("Unable to resolve public IP."))
        }

    /**
     * Strictly verifies Exit Node reachability and real Egress IP through the Exit Node.
     * NEVER silently falls back to direct IP on failure.
     */
    suspend fun verifyExitNodeChain(
        exitNode: ExitNodeEntity,
        entryIp: String?,
        activeProfile: VpnProfileEntity? = null
    ): ChainVerificationResult = withContext(Dispatchers.IO) {
        val startNs = System.nanoTime()
        try {
            when (exitNode.type) {
                ExitNodeType.SOCKS5_RELAY -> {
                    val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(exitNode.host, exitNode.port))
                    val egressResult = fetchPublicIp(proxy, exitNode.username, exitNode.password)
                    val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    egressResult.fold(
                        onSuccess = { egressIp ->
                            ChainVerificationResult(
                                success = true,
                                entryIp = entryIp,
                                egressIp = egressIp,
                                exitNodeLabel = exitNode.label,
                                exitNodeAddress = exitNode.addressDisplay,
                                latencyMs = latencyMs
                            )
                        },
                        onFailure = { err ->
                            ChainVerificationResult(
                                success = false,
                                entryIp = entryIp,
                                egressIp = null,
                                exitNodeLabel = exitNode.label,
                                exitNodeAddress = exitNode.addressDisplay,
                                latencyMs = null,
                                errorMessage = "SOCKS5 Exit Node ${exitNode.addressDisplay} failed: ${err.message} (strict chain active — no silent fallback)"
                            )
                        }
                    )
                }

                ExitNodeType.HTTP_CONNECT_RELAY -> {
                    val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress(exitNode.host, exitNode.port))
                    val egressResult = fetchPublicIp(proxy, exitNode.username, exitNode.password)
                    val latencyMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
                    egressResult.fold(
                        onSuccess = { egressIp ->
                            ChainVerificationResult(
                                success = true,
                                entryIp = entryIp,
                                egressIp = egressIp,
                                exitNodeLabel = exitNode.label,
                                exitNodeAddress = exitNode.addressDisplay,
                                latencyMs = latencyMs
                            )
                        },
                        onFailure = { err ->
                            ChainVerificationResult(
                                success = false,
                                entryIp = entryIp,
                                egressIp = null,
                                exitNodeLabel = exitNode.label,
                                exitNodeAddress = exitNode.addressDisplay,
                                latencyMs = null,
                                errorMessage = "HTTP Relay Exit Node ${exitNode.addressDisplay} failed: ${err.message} (strict chain active — no silent fallback)"
                            )
                        }
                    )
                }

                ExitNodeType.AMNEZIA_WG_HOP, ExitNodeType.WIREGUARD_HOP -> {
                    val base = activeProfile ?: VpnProfileEntity(name = "ExitHop")
                    val hopProfile = base.copy(
                        protocolName = if (exitNode.type == ExitNodeType.AMNEZIA_WG_HOP) {
                            ProtocolType.AMNEZIA_WG_3_1.name
                        } else {
                            ProtocolType.WIREGUARD.name
                        },
                        peerPublicKey = exitNode.peerPublicKey.ifBlank { base.peerPublicKey },
                        endpointHost = exitNode.host,
                        endpointPort = exitNode.port
                    )
                    val remoteAddr = InetAddress.getByName(exitNode.host)
                    DatagramSocket().use { udpSocket ->
                        when (val hs = AmneziaPacketEngine.performHandshake(
                            socket = udpSocket,
                            profile = hopProfile,
                            remoteAddress = remoteAddr,
                            remotePort = exitNode.port,
                            attempts = 2,
                            timeoutMs = 2000,
                            logEvents = false
                        )) {
                            is HandshakeResult.Success -> ChainVerificationResult(
                                success = true,
                                entryIp = entryIp,
                                egressIp = remoteAddr.hostAddress,
                                exitNodeLabel = exitNode.label,
                                exitNodeAddress = exitNode.addressDisplay,
                                latencyMs = hs.rttMs
                            )
                            is HandshakeResult.Failure -> ChainVerificationResult(
                                success = false,
                                entryIp = entryIp,
                                egressIp = null,
                                exitNodeLabel = exitNode.label,
                                exitNodeAddress = exitNode.addressDisplay,
                                latencyMs = null,
                                errorMessage = "2nd-Hop ${exitNode.type.displayName} chain failed: ${hs.reason} (no silent fallback)"
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            ChainVerificationResult(
                success = false,
                entryIp = entryIp,
                egressIp = null,
                exitNodeLabel = exitNode.label,
                exitNodeAddress = exitNode.addressDisplay,
                latencyMs = null,
                errorMessage = "Exit Node Chain error (${e.javaClass.simpleName}): ${e.message} — strict fail-closed"
            )
        }
    }
}
