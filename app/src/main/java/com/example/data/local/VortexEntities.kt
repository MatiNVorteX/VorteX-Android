package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.data.model.ExitNodeType
import com.example.data.model.ProtocolType

@Entity(tableName = "vpn_profiles")
data class VpnProfileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val protocolName: String = ProtocolType.AMNEZIA_WG_3_1.name,
    // Interface parameters
    val privateKey: String = "",
    val addressCidr: String = "10.8.0.2/32",
    val dnsServers: String = "1.1.1.1, 1.0.0.1",
    val mtu: Int = 1280,
    // Peer parameters
    val peerPublicKey: String = "",
    val presharedKey: String = "",
    val endpointHost: String = "",
    val endpointPort: Int = 51820,
    val allowedIps: String = "0.0.0.0/0, ::/0",
    val persistentKeepalive: Int = 25,
    // AmneziaWG 1 / 1.5 / 2 / 3.1 obfuscation parameters
    val jc: Int = 4,
    val jmin: Int = 40,
    val jmax: Int = 70,
    val s1: Int = 32,
    val s2: Int = 64,
    val h1: Long = 1042158391L,
    val h2: Long = 2019482713L,
    val h3: Long = 3102948127L,
    val h4: Long = 3981726451L,
    val cps: String = "<b 0xc70000000108><r 16><t><r 32>",
    val jitterMs: Int = 35,
    val decoyEnabled: Boolean = true,
    val decoyPayload: String = "<b 0x16030100a8010000a40303><r 32>",
    // Local Proxy (127.0.0.1:10808) settings
    val localProxyHost: String = "127.0.0.1",
    val localProxyPort: Int = 10808,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val protocol: ProtocolType
        get() = ProtocolType.fromName(protocolName)

    val endpointDisplay: String
        get() = if (protocol == ProtocolType.LOCAL_PROXY) {
            "$localProxyHost:$localProxyPort"
        } else if (endpointHost.isBlank()) {
            "Not configured"
        } else {
            "$endpointHost:$endpointPort"
        }
}

@Entity(tableName = "exit_nodes")
data class ExitNodeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val regionCode: String = "EU",
    val typeName: String = ExitNodeType.SOCKS5_RELAY.name,
    val host: String,
    val port: Int = 1080,
    val username: String = "",
    val password: String = "",
    val peerPublicKey: String = "",
    val lastVerifiedIp: String? = null,
    val lastLatencyMs: Long? = null,
    val updatedAtMs: Long = System.currentTimeMillis()
) {
    val type: ExitNodeType
        get() = ExitNodeType.fromName(typeName)

    val addressDisplay: String
        get() = "$host:$port"
}
