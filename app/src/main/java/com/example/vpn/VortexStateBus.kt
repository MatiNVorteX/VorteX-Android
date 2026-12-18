package com.example.vpn

import com.example.data.model.LogEntry
import com.example.data.model.LogLevel
import com.example.data.model.ProtocolType
import com.example.data.model.ThroughputSample
import com.example.data.model.VpnConnectionStatus
import com.example.data.model.VpnRuntimeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object VortexStateBus {

    private val _state = MutableStateFlow(VpnRuntimeState())
    val state: StateFlow<VpnRuntimeState> = _state.asStateFlow()

    private val txTotal = AtomicLong(0L)
    private val rxTotal = AtomicLong(0L)
    private val lastTxSnapshot = AtomicLong(0L)
    private val lastRxSnapshot = AtomicLong(0L)
    private val proxyConnCounter = AtomicInteger(0)

    fun resetCounters() {
        txTotal.set(0L)
        rxTotal.set(0L)
        lastTxSnapshot.set(0L)
        lastRxSnapshot.set(0L)
        proxyConnCounter.set(0)
        _state.update {
            it.copy(
                txBytes = 0L,
                rxBytes = 0L,
                txBytesPerSec = 0L,
                rxBytesPerSec = 0L,
                throughputHistory = emptyList(),
                activeProxyConnections = 0
            )
        }
    }

    fun addTxBytes(bytes: Long) {
        if (bytes > 0) txTotal.addAndGet(bytes)
    }

    fun addRxBytes(bytes: Long) {
        if (bytes > 0) rxTotal.addAndGet(bytes)
    }

    fun incrementProxyConnections(): Int {
        val v = proxyConnCounter.incrementAndGet()
        _state.update { it.copy(activeProxyConnections = v) }
        return v
    }

    fun decrementProxyConnections(): Int {
        val v = proxyConnCounter.decrementAndGet().coerceAtLeast(0)
        _state.update { it.copy(activeProxyConnections = v) }
        return v
    }

    fun sampleThroughputTick() {
        val currentTx = txTotal.get()
        val currentRx = rxTotal.get()
        val prevTx = lastTxSnapshot.getAndSet(currentTx)
        val prevRx = lastRxSnapshot.getAndSet(currentRx)
        val deltaTx = (currentTx - prevTx).coerceAtLeast(0L)
        val deltaRx = (currentRx - prevRx).coerceAtLeast(0L)

        _state.update { current ->
            val updatedHistory = (current.throughputHistory + ThroughputSample(deltaTx, deltaRx))
                .takeLast(32)
            current.copy(
                txBytes = currentTx,
                rxBytes = currentRx,
                txBytesPerSec = deltaTx,
                rxBytesPerSec = deltaRx,
                throughputHistory = updatedHistory
            )
        }
    }

    fun updateState(transform: (VpnRuntimeState) -> VpnRuntimeState) {
        _state.update(transform)
    }

    fun setStatus(
        status: VpnConnectionStatus,
        error: String? = null
    ) {
        _state.update { current ->
            current.copy(
                status = status,
                lastError = error,
                connectedSinceMs = when (status) {
                    VpnConnectionStatus.CONNECTED -> current.connectedSinceMs ?: System.currentTimeMillis()
                    VpnConnectionStatus.DISCONNECTED, VpnConnectionStatus.ERROR -> null
                    else -> current.connectedSinceMs
                }
            )
        }
    }

    fun setActiveSessionMetadata(
        profileId: Long?,
        profileName: String,
        protocol: ProtocolType,
        endpoint: String,
        splitSummary: String,
        killSwitch: Boolean,
        autoReconnect: Boolean,
        localProxyEndpoint: String?,
        exitNodeLabel: String?
    ) {
        _state.update {
            it.copy(
                activeProfileId = profileId,
                activeProfileName = profileName,
                activeProtocol = protocol,
                activeEndpoint = endpoint,
                splitTunnelSummary = splitSummary,
                killSwitchActive = killSwitch,
                autoReconnectActive = autoReconnect,
                localProxyEndpoint = localProxyEndpoint,
                exitNodeLabel = exitNodeLabel,
                exitNodeVerified = false
            )
        }
    }

    fun log(level: LogLevel, tag: String, message: String) {
        val entry = LogEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = message
        )
        _state.update { current ->
            current.copy(logs = (current.logs + entry).takeLast(120))
        }
    }

    fun clearLogs() {
        _state.update { it.copy(logs = emptyList()) }
    }
}
