package com.example.config

import com.example.crypto.VortexCrypto
import com.example.data.local.VpnProfileEntity
import com.example.data.model.ProtocolType

data class ConfigValidationResult(
    val isValid: Boolean,
    val errors: List<String> = emptyList()
)

object WgConfigParser {

    /**
     * Parses WireGuard / AmneziaWG (1.0 / 1.5 / 2.0 / 3.1) INI configuration into a VpnProfileEntity.
     */
    fun parseConfig(rawConfig: String, defaultName: String = "Imported Profile"): Result<VpnProfileEntity> {
        val lines = rawConfig.lines()
        var section = ""
        val interfaceMap = mutableMapOf<String, String>()
        val peerMap = mutableMapOf<String, String>()

        for (rawLine in lines) {
            val line = rawLine.substringBefore('#').trim()
            if (line.isEmpty()) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length - 1).trim().lowercase()
                continue
            }
            val eqIdx = line.indexOf('=')
            if (eqIdx <= 0) continue
            val key = line.substring(0, eqIdx).trim()
            val value = line.substring(eqIdx + 1).trim()
            when (section) {
                "interface" -> interfaceMap[key.lowercase()] = value
                "peer" -> peerMap[key.lowercase()] = value
            }
        }

        if (interfaceMap.isEmpty() && peerMap.isEmpty()) {
            return Result.failure(IllegalArgumentException("Config must contain [Interface] and [Peer] sections."))
        }

        val endpointRaw = peerMap["endpoint"].orEmpty()
        val (host, port) = parseHostPort(endpointRaw)

        val hasAwgCore = interfaceMap.containsKey("jc") || interfaceMap.containsKey("h1") || interfaceMap.containsKey("s1")
        val hasCps = interfaceMap.containsKey("i1") || interfaceMap.containsKey("cps")
        val hasJitterOrDecoy = interfaceMap.containsKey("jitter") || interfaceMap.containsKey("decoy")

        val detectedProtocol = when {
            hasJitterOrDecoy -> ProtocolType.AMNEZIA_WG_3_1
            hasCps -> ProtocolType.AMNEZIA_WG_2_0
            hasAwgCore -> ProtocolType.AMNEZIA_WG_1_0
            else -> ProtocolType.WIREGUARD
        }

        val profile = VpnProfileEntity(
            name = defaultName.trim().ifBlank { "Imported Profile" },
            protocolName = detectedProtocol.name,
            privateKey = interfaceMap["privatekey"].orEmpty(),
            addressCidr = interfaceMap["address"] ?: "10.8.0.2/32",
            dnsServers = interfaceMap["dns"] ?: "1.1.1.1, 1.0.0.1",
            mtu = interfaceMap["mtu"]?.toIntOrNull() ?: 1280,
            peerPublicKey = peerMap["publickey"].orEmpty(),
            presharedKey = peerMap["presharedkey"].orEmpty(),
            endpointHost = host,
            endpointPort = port,
            allowedIps = peerMap["allowedips"] ?: "0.0.0.0/0, ::/0",
            persistentKeepalive = peerMap["persistentkeepalive"]?.toIntOrNull() ?: 25,
            jc = interfaceMap["jc"]?.toIntOrNull() ?: 4,
            jmin = interfaceMap["jmin"]?.toIntOrNull() ?: 40,
            jmax = interfaceMap["jmax"]?.toIntOrNull() ?: 70,
            s1 = interfaceMap["s1"]?.toIntOrNull() ?: 32,
            s2 = interfaceMap["s2"]?.toIntOrNull() ?: 64,
            h1 = interfaceMap["h1"]?.toLongOrNull() ?: 1042158391L,
            h2 = interfaceMap["h2"]?.toLongOrNull() ?: 2019482713L,
            h3 = interfaceMap["h3"]?.toLongOrNull() ?: 3102948127L,
            h4 = interfaceMap["h4"]?.toLongOrNull() ?: 3981726451L,
            cps = interfaceMap["cps"] ?: interfaceMap["i1"] ?: "",
            jitterMs = interfaceMap["jitter"]?.toIntOrNull() ?: 0,
            decoyEnabled = interfaceMap["decoy"]?.lowercase() in listOf("true", "1", "on", "yes") ||
                !interfaceMap["decoypayload"].isNullOrBlank(),
            decoyPayload = interfaceMap["decoypayload"] ?: "<b 0x16030100a8010000a40303><r 32>"
        )

        val validation = validate(profile)
        return if (validation.isValid) {
            Result.success(profile)
        } else {
            Result.failure(IllegalArgumentException(validation.errors.joinToString("\n")))
        }
    }

    fun exportConfig(profile: VpnProfileEntity): String = buildString {
        appendLine("[Interface]")
        appendLine("PrivateKey = ${profile.privateKey}")
        appendLine("Address = ${profile.addressCidr}")
        if (profile.dnsServers.isNotBlank()) appendLine("DNS = ${profile.dnsServers}")
        appendLine("MTU = ${profile.mtu}")
        if (profile.protocol.isAmnezia) {
            appendLine("Jc = ${profile.jc}")
            appendLine("Jmin = ${profile.jmin}")
            appendLine("Jmax = ${profile.jmax}")
            appendLine("S1 = ${profile.s1}")
            appendLine("S2 = ${profile.s2}")
            appendLine("H1 = ${profile.h1}")
            appendLine("H2 = ${profile.h2}")
            appendLine("H3 = ${profile.h3}")
            appendLine("H4 = ${profile.h4}")
            if (profile.protocol != ProtocolType.AMNEZIA_WG_1_0 && profile.cps.isNotBlank()) {
                appendLine("I1 = ${profile.cps}")
                appendLine("CPS = ${profile.cps}")
            }
            if (profile.protocol == ProtocolType.AMNEZIA_WG_2_0 || profile.protocol == ProtocolType.AMNEZIA_WG_3_1) {
                appendLine("Jitter = ${profile.jitterMs}")
                appendLine("Decoy = ${profile.decoyEnabled}")
                if (profile.decoyEnabled && profile.decoyPayload.isNotBlank()) {
                    appendLine("DecoyPayload = ${profile.decoyPayload}")
                }
            }
        }
        appendLine()
        appendLine("[Peer]")
        appendLine("PublicKey = ${profile.peerPublicKey}")
        if (profile.presharedKey.isNotBlank()) appendLine("PresharedKey = ${profile.presharedKey}")
        appendLine("Endpoint = ${profile.endpointHost}:${profile.endpointPort}")
        appendLine("AllowedIPs = ${profile.allowedIps}")
        if (profile.persistentKeepalive > 0) {
            appendLine("PersistentKeepalive = ${profile.persistentKeepalive}")
        }
    }

    fun validate(profile: VpnProfileEntity): ConfigValidationResult {
        val errors = mutableListOf<String>()

        if (profile.protocol == ProtocolType.LOCAL_PROXY) {
            if (profile.localProxyHost.isBlank()) errors.add("Local proxy bind host cannot be empty.")
            if (profile.localProxyPort !in 1024..65535) errors.add("Local proxy port must be between 1024 and 65535.")
            return ConfigValidationResult(errors.isEmpty(), errors)
        }

        if (!VortexCrypto.isValidKey(profile.privateKey)) {
            errors.add("Invalid Interface PrivateKey (must be 32-byte Base64 Curve25519 key).")
        }
        if (!VortexCrypto.isValidKey(profile.peerPublicKey)) {
            errors.add("Invalid Peer PublicKey (must be 32-byte Base64 Curve25519 key).")
        }
        if (profile.presharedKey.isNotBlank() && !VortexCrypto.isValidKey(profile.presharedKey)) {
            errors.add("Invalid PresharedKey (must be 32-byte Base64 key or empty).")
        }
        if (profile.endpointHost.isBlank()) {
            errors.add("Endpoint host/IP is required.")
        }
        if (profile.endpointPort !in 1..65535) {
            errors.add("Endpoint port must be between 1 and 65535.")
        }
        if (profile.mtu !in 576..1500) {
            errors.add("MTU must be between 576 and 1500.")
        }

        if (profile.protocol.isAmnezia) {
            if (profile.jc !in 0..128) errors.add("Jc must be between 0 and 128.")
            if (profile.jmin < 0 || profile.jmax < profile.jmin || profile.jmax > 1280) {
                errors.add("Junk sizes must satisfy 0 <= Jmin <= Jmax <= 1280.")
            }
            if (profile.s1 !in 0..1132 || profile.s2 !in 0..1188) {
                errors.add("S1 (0..1132) or S2 (0..1188) is out of range.")
            }
            if (profile.s1 + 56 == profile.s2) {
                errors.add("AmneziaWG protocol invariant violated: S1 + 56 must not equal S2.")
            }
            val headers = listOf(profile.h1, profile.h2, profile.h3, profile.h4)
            if (headers.any { it < 5L || it > 0xFFFFFFFFL }) {
                errors.add("Headers H1-H4 must be unsigned 32-bit integers >= 5.")
            }
            if (headers.distinct().size != 4) {
                errors.add("Headers H1, H2, H3, H4 must all be unique.")
            }
            if (profile.jitterMs !in 0..2000) {
                errors.add("Jitter must be between 0 and 2000 ms.")
            }
        }

        return ConfigValidationResult(errors.isEmpty(), errors)
    }

    fun parseHostPort(endpoint: String): Pair<String, Int> {
        val trimmed = endpoint.trim()
        if (trimmed.isEmpty()) return "" to 51820
        // Handle IPv6 [addr]:port
        if (trimmed.startsWith("[")) {
            val closeIdx = trimmed.indexOf(']')
            if (closeIdx > 0) {
                val host = trimmed.substring(1, closeIdx)
                val port = trimmed.substring(closeIdx + 1).removePrefix(":").toIntOrNull() ?: 51820
                return host to port
            }
        }
        val lastColon = trimmed.lastIndexOf(':')
        return if (lastColon > 0) {
            val host = trimmed.substring(0, lastColon).trim()
            val port = trimmed.substring(lastColon + 1).trim().toIntOrNull() ?: 51820
            host to port
        } else {
            trimmed to 51820
        }
    }
}
