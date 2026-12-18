package com.example.data.model

enum class ProtocolType(val displayName: String, val shortTag: String, val isAmnezia: Boolean) {
    AMNEZIA_WG_3_1("AmneziaWG 3.1", "AWG 3.1", true),
    AMNEZIA_WG_2_0("AmneziaWG 2.0", "AWG 2.0", true),
    AMNEZIA_WG_1_5("AmneziaWG 1.5", "AWG 1.5", true),
    AMNEZIA_WG_1_0("AmneziaWG 1.0", "AWG 1.0", true),
    WIREGUARD("WireGuard", "WG", false),
    LOCAL_PROXY("Local Proxy (127.0.0.1:10808)", "PROXY", false);

    companion object {
        fun fromName(name: String): ProtocolType =
            entries.firstOrNull { it.name == name } ?: AMNEZIA_WG_3_1
    }
}

enum class SplitTunnelMode(val title: String, val description: String) {
    INCLUDE_ONLY(
        "Isolated Split Tunnel",
        "Only selected apps enter the VPN tunnel. All other apps and system traffic stay untouched."
    ),
    EXCLUDE_SELECTED(
        "Bypass Selected Apps",
        "All apps use the VPN tunnel except the apps selected below."
    ),
    GLOBAL(
        "Global Tunnel",
        "Route all device traffic through the VPN tunnel."
    );

    companion object {
        fun fromName(name: String): SplitTunnelMode =
            entries.firstOrNull { it.name == name } ?: INCLUDE_ONLY
    }
}

enum class ExitNodeType(val displayName: String) {
    SOCKS5_RELAY("SOCKS5 Relay"),
    HTTP_CONNECT_RELAY("HTTP CONNECT Relay"),
    AMNEZIA_WG_HOP("AmneziaWG 2nd Hop"),
    WIREGUARD_HOP("WireGuard 2nd Hop");

    companion object {
        fun fromName(name: String): ExitNodeType =
            entries.firstOrNull { it.name == name } ?: SOCKS5_RELAY
    }
}

enum class ThemePreference(val displayName: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System");

    companion object {
        fun fromName(name: String): ThemePreference =
            entries.firstOrNull { it.name == name } ?: DARK
    }
}

enum class VpnConnectionStatus {
    DISCONNECTED,
    PREPARING,
    HANDSHAKING,
    CHAINING,
    CONNECTED,
    RECONNECTING,
    ERROR
}

enum class LogLevel {
    INFO,
    SUCCESS,
    WARN,
    ERROR
}

data class LogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val level: LogLevel,
    val tag: String,
    val message: String
)

data class ThroughputSample(
    val txBytesPerSec: Long,
    val rxBytesPerSec: Long
)

data class VpnRuntimeState(
    val status: VpnConnectionStatus = VpnConnectionStatus.DISCONNECTED,
    val activeProfileId: Long? = null,
    val activeProfileName: String = "",
    val activeProtocol: ProtocolType = ProtocolType.AMNEZIA_WG_3_1,
    val activeEndpoint: String = "",
    val ingressIp: String? = null,
    val egressIp: String? = null,
    val exitNodeLabel: String? = null,
    val exitNodeVerified: Boolean = false,
    val txBytes: Long = 0L,
    val rxBytes: Long = 0L,
    val txBytesPerSec: Long = 0L,
    val rxBytesPerSec: Long = 0L,
    val throughputHistory: List<ThroughputSample> = emptyList(),
    val connectedSinceMs: Long? = null,
    val localProxyEndpoint: String? = null,
    val activeProxyConnections: Int = 0,
    val splitTunnelSummary: String = "Isolated Split Tunnel",
    val killSwitchActive: Boolean = false,
    val autoReconnectActive: Boolean = true,
    val handshakeRttMs: Long? = null,
    val lastError: String? = null,
    val logs: List<LogEntry> = emptyList()
)

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val isSelected: Boolean = false
)

enum class SplitPreset(val id: String, val label: String, val packages: List<String>) {
    TELEGRAM(
        "telegram",
        "Telegram",
        listOf(
            "org.telegram.messenger",
            "org.telegram.messenger.web",
            "org.thunderdog.challegram",
            "tw.nekomimi.nekogram",
            "org.forkgram.messenger",
            "com.exteragram.messenger"
        )
    ),
    BROWSERS(
        "browsers",
        "Browsers",
        listOf(
            "com.android.chrome",
            "com.chrome.beta",
            "org.mozilla.firefox",
            "org.mozilla.fenix",
            "com.brave.browser",
            "com.microsoft.emmx",
            "com.opera.browser",
            "com.vivaldi.browser",
            "com.duckduckgo.mobile.android"
        )
    ),
    DISCORD(
        "discord",
        "Discord & Voice",
        listOf(
            "com.discord",
            "com.whatsapp",
            "org.thoughtcrime.securesms",
            "com.viber.voip"
        )
    ),
    STREAMING(
        "streaming",
        "Media & Social",
        listOf(
            "com.google.android.youtube",
            "com.instagram.android",
            "com.twitter.android",
            "com.spotify.music",
            "tv.twitch.android.app"
        )
    )
}

enum class ScanMode(val displayName: String) {
    AWG_UDP_OBFUSCATED("AmneziaWG UDP + Obfuscation"),
    TLS_SNI_HANDSHAKE("TLS SNI Handshake"),
    DUAL_HYBRID("Hybrid (AWG UDP + TLS SNI)")
}

data class ScanResultItem(
    val id: String,
    val host: String,
    val port: Int,
    val sni: String,
    val protocolTag: String,
    val rttMs: Long,
    val jitterMs: Long,
    val packetLossPercent: Int,
    val reachable: Boolean,
    val signalDetail: String,
    val scannedAtMs: Long = System.currentTimeMillis()
)

data class ChainVerificationResult(
    val success: Boolean,
    val entryIp: String?,
    val egressIp: String?,
    val exitNodeLabel: String,
    val exitNodeAddress: String,
    val latencyMs: Long?,
    val errorMessage: String? = null
)
