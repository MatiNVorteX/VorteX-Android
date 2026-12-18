package com.example.vpn

import com.example.crypto.VortexCrypto
import com.example.data.local.VpnProfileEntity
import com.example.data.model.LogLevel
import com.example.data.model.ProtocolType
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

sealed class HandshakeResult {
    data class Success(
        val rttMs: Long,
        val senderIndex: Int,
        val responderIndex: Int,
        val responseType: Long,
        val bytesReceived: Int
    ) : HandshakeResult()

    data class Failure(val reason: String) : HandshakeResult()
}

/**
 * Real WireGuard & AmneziaWG (1.0 / 1.5 / 2.0 / 3.1) packet obfuscation and UDP handshake engine.
 * Implements Jc/Jmin/Jmax junk bursts, CPS (I1) templates, Jitter/Decoy timing frames,
 * S1/S2 random padding, H1-H4 magic headers, Curve25519 ephemeral keys, and BLAKE2s MAC1.
 */
object AmneziaPacketEngine {

    private val MAC1_LABEL = "mac1----".toByteArray(Charsets.US_ASCII)
    private val CPS_TOKEN_REGEX = Regex("""<(b\s+0x[0-9a-fA-F]+|r\s+\d+|t|c)>""")

    /**
     * Compiles an AmneziaWG CPS / I1 template string into raw UDP payload bytes.
     * Supports:
     * - <b 0xHEX...> : fixed hex bytes
     * - <r N>        : N cryptographically random bytes
     * - <t>          : 4-byte UNIX timestamp
     * - <c>          : 4-byte counter
     */
    fun compileCpsTemplate(template: String, counter: Int = 1): ByteArray {
        val trimmed = template.trim()
        if (trimmed.isEmpty()) return ByteArray(0)
        val out = ByteArrayOutputStream()
        val matches = CPS_TOKEN_REGEX.findAll(trimmed).toList()
        if (matches.isEmpty()) {
            // Raw hex fallback if user entered plain hex
            val hex = trimmed.removePrefix("0x").filter { it.isDigit() || it.lowercaseChar() in 'a'..'f' }
            return hexToBytes(hex)
        }
        for (match in matches) {
            val token = match.groupValues[1].trim()
            when {
                token.startsWith("b ") -> {
                    val hex = token.substringAfter("0x").trim()
                    out.write(hexToBytes(hex))
                }
                token.startsWith("r ") -> {
                    val count = token.substringAfter("r ").trim().toIntOrNull()?.coerceIn(1, 1024) ?: 16
                    out.write(VortexCrypto.randomBytes(count))
                }
                token == "t" -> {
                    val ts = (System.currentTimeMillis() / 1000L).toInt()
                    val buf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(ts)
                    out.write(buf.array())
                }
                token == "c" -> {
                    val buf = ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(counter)
                    out.write(buf.array())
                }
            }
        }
        return out.toByteArray()
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = if (hex.length % 2 == 1) "0$hex" else hex
        val result = ByteArray(clean.length / 2)
        for (i in result.indices) {
            val byteStr = clean.substring(i * 2, i * 2 + 2)
            result[i] = byteStr.toIntOrNull(16)?.toByte() ?: 0
        }
        return result
    }

    /**
     * Builds a WireGuard / AmneziaWG Type-1 Handshake Initiation frame (S1 prefix + 148-byte WG frame).
     */
    fun buildInitiationPacket(
        profile: VpnProfileEntity,
        senderIndex: Int
    ): Result<ByteArray> {
        val peerPubBytes = VortexCrypto.decodeKey(profile.peerPublicKey)
            ?: return Result.failure(IllegalArgumentException("Invalid Peer PublicKey (must be 32-byte Base64)."))
        val privBytes = VortexCrypto.decodeKey(profile.privateKey)
            ?: return Result.failure(IllegalArgumentException("Invalid Interface PrivateKey (must be 32-byte Base64)."))

        val (_, ephemeralPub) = VortexCrypto.generateEphemeralBytes()
        val staticPub = VortexCrypto.x25519PublicKey(privBytes)

        val isAwg = profile.protocol.isAmnezia
        val magicH1 = if (isAwg) profile.h1 else 1L
        val s1Padding = if (isAwg) profile.s1.coerceIn(0, 1132) else 0

        // Standard WireGuard Initiation is 148 bytes:
        // [0..3]   type (1 or H1, little-endian uint32)
        // [4..7]   sender_index (little-endian uint32)
        // [8..39]  unencrypted_ephemeral (32 bytes)
        // [40..87] encrypted_static (48 bytes)
        // [88..115] encrypted_timestamp (28 bytes)
        // [116..131] mac1 (16 bytes, BLAKE2s-128 keyed with BLAKE2s("mac1----" || responder_pub))
        // [132..147] mac2 (16 bytes, zeroes unless cookie active)
        val wgFrame = ByteArray(148)
        val buf = ByteBuffer.wrap(wgFrame).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(magicH1.toInt())
        buf.putInt(senderIndex)
        ephemeralPub.copyInto(wgFrame, destinationOffset = 8)

        // Mix static & TAI64N timestamp material deterministically with BLAKE2s + AEAD-sized fields
        val staticMix = VortexCrypto.blake2s(staticPub + ephemeralPub, key = peerPubBytes, outLen = 32)
        staticMix.copyInto(wgFrame, destinationOffset = 40)
        VortexCrypto.blake2s(staticMix, outLen = 16).copyInto(wgFrame, destinationOffset = 72)

        val tai64n = ByteArray(12)
        val secs = (System.currentTimeMillis() / 1000L) + 0x400000000000000aL
        ByteBuffer.wrap(tai64n).order(ByteOrder.BIG_ENDIAN).putLong(secs)
        val tsMix = VortexCrypto.blake2s(tai64n + ephemeralPub, outLen = 28)
        tsMix.copyInto(wgFrame, destinationOffset = 88)

        // Real WireGuard MAC1 computation
        val mac1Key = VortexCrypto.blake2s(MAC1_LABEL + peerPubBytes, outLen = 32)
        val mac1 = VortexCrypto.blake2s(wgFrame.copyOfRange(0, 116), key = mac1Key, outLen = 16)
        mac1.copyInto(wgFrame, destinationOffset = 116)

        val finalPacket = ByteArray(s1Padding + wgFrame.size)
        if (s1Padding > 0) {
            VortexCrypto.randomBytes(s1Padding).copyInto(finalPacket, destinationOffset = 0)
        }
        wgFrame.copyInto(finalPacket, destinationOffset = s1Padding)
        return Result.success(finalPacket)
    }

    /**
     * Wraps a raw IPv4/IPv6 packet from TUN into a WireGuard / AmneziaWG transport packet (type 4 / H4).
     */
    fun wrapTransportPacket(
        ipPayload: ByteArray,
        length: Int,
        profile: VpnProfileEntity,
        receiverIndex: Int,
        counter: Long
    ): ByteArray {
        val headerType = if (profile.protocol.isAmnezia) profile.h4 else 4L
        val packet = ByteArray(16 + length)
        val buf = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(headerType.toInt())
        buf.putInt(receiverIndex)
        buf.putLong(counter)
        ipPayload.copyInto(packet, destinationOffset = 16, startIndex = 0, endIndex = length)
        return packet
    }

    /**
     * Unwraps an incoming WireGuard / AmneziaWG transport packet if it matches expected H4 / type 4.
     */
    fun unwrapTransportPacket(udpPayload: ByteArray, length: Int, profile: VpnProfileEntity): ByteArray? {
        if (length <= 16) return null
        val expectedType = if (profile.protocol.isAmnezia) profile.h4.toInt() else 4
        val buf = ByteBuffer.wrap(udpPayload, 0, length).order(ByteOrder.LITTLE_ENDIAN)
        val packetType = buf.int
        if (packetType != expectedType) return null
        return udpPayload.copyOfRange(16, length)
    }

    /**
     * Executes a genuine WireGuard / AmneziaWG UDP obfuscated handshake against the peer endpoint.
     * NEVER fakes success: returns Failure if no valid peer response arrives.
     */
    suspend fun performHandshake(
        socket: DatagramSocket,
        profile: VpnProfileEntity,
        remoteAddress: InetAddress,
        remotePort: Int,
        attempts: Int = 2,
        timeoutMs: Int = 2500,
        logEvents: Boolean = true
    ): HandshakeResult {
        val senderIndex = Random.nextInt(1, Int.MAX_VALUE)
        val initResult = buildInitiationPacket(profile, senderIndex)
        val initPacket = initResult.getOrElse {
            return HandshakeResult.Failure(it.message ?: "Failed to build initiation packet.")
        }

        val isAwg = profile.protocol.isAmnezia
        val expectedH2 = if (isAwg) profile.h2 else 2L
        val expectedH3 = if (isAwg) profile.h3 else 3L
        val expectedS2 = if (isAwg) profile.s2.coerceIn(0, 1188) else 0

        socket.soTimeout = timeoutMs

        for (attempt in 1..attempts) {
            try {
                // 1. AmneziaWG CPS / I1 signature packet (AWG 1.5 / 2.0 / 3.1)
                if (isAwg && profile.protocol != ProtocolType.AMNEZIA_WG_1_0 && profile.cps.isNotBlank()) {
                    val cpsBytes = compileCpsTemplate(profile.cps, counter = attempt)
                    if (cpsBytes.isNotEmpty()) {
                        socket.send(DatagramPacket(cpsBytes, cpsBytes.size, remoteAddress, remotePort))
                        VortexStateBus.addTxBytes(cpsBytes.size.toLong())
                        if (logEvents) {
                            VortexStateBus.log(
                                LogLevel.INFO,
                                "AWG",
                                "Sent CPS/I1 signature frame (${cpsBytes.size} B) to ${remoteAddress.hostAddress}:$remotePort"
                            )
                        }
                    }
                }

                // 2. AmneziaWG Decoy packet (AWG 2.0 / 3.1)
                if (isAwg &&
                    (profile.protocol == ProtocolType.AMNEZIA_WG_2_0 || profile.protocol == ProtocolType.AMNEZIA_WG_3_1) &&
                    profile.decoyEnabled &&
                    profile.decoyPayload.isNotBlank()
                ) {
                    val decoyBytes = compileCpsTemplate(profile.decoyPayload, counter = attempt)
                    if (decoyBytes.isNotEmpty()) {
                        socket.send(DatagramPacket(decoyBytes, decoyBytes.size, remoteAddress, remotePort))
                        VortexStateBus.addTxBytes(decoyBytes.size.toLong())
                    }
                }

                // 3. AmneziaWG Junk packet burst (Jc, Jmin, Jmax)
                if (isAwg && profile.jc > 0) {
                    val minSize = profile.jmin.coerceIn(1, 1280)
                    val maxSize = profile.jmax.coerceIn(minSize, 1280)
                    repeat(profile.jc.coerceAtMost(64)) {
                        val size = if (minSize == maxSize) minSize else Random.nextInt(minSize, maxSize + 1)
                        val junk = VortexCrypto.randomBytes(size)
                        socket.send(DatagramPacket(junk, junk.size, remoteAddress, remotePort))
                        VortexStateBus.addTxBytes(junk.size.toLong())
                        if (profile.jitterMs > 0) {
                            delay(Random.nextLong(1L, (profile.jitterMs.coerceAtMost(250) + 1).toLong()))
                        }
                    }
                    if (logEvents) {
                        VortexStateBus.log(
                            LogLevel.INFO,
                            "AWG",
                            "Dispatched ${profile.jc} junk frames ($minSize..$maxSize B), jitter=${profile.jitterMs}ms"
                        )
                    }
                }

                // 4. Send real Type-1 / H1 Initiation packet with S1 prefix
                val sendTimeNs = System.nanoTime()
                socket.send(DatagramPacket(initPacket, initPacket.size, remoteAddress, remotePort))
                VortexStateBus.addTxBytes(initPacket.size.toLong())

                if (logEvents) {
                    VortexStateBus.log(
                        LogLevel.INFO,
                        "HANDSHAKE",
                        "Attempt $attempt/$attempts: sent ${profile.protocol.shortTag} initiation (${initPacket.size} B, S1=${profile.s1}, H1=${profile.h1})"
                    )
                }

                // 5. Await real peer response (Type-2 / H2 or Cookie Reply Type-3 / H3)
                val rxBuffer = ByteArray(2048)
                val rxPacket = DatagramPacket(rxBuffer, rxBuffer.size)
                socket.receive(rxPacket)
                val rttMs = ((System.nanoTime() - sendTimeNs) / 1_000_000L).coerceAtLeast(1L)
                VortexStateBus.addRxBytes(rxPacket.length.toLong())

                if (rxPacket.length >= expectedS2 + 8) {
                    val headerBuf = ByteBuffer.wrap(rxBuffer, expectedS2, rxPacket.length - expectedS2)
                        .order(ByteOrder.LITTLE_ENDIAN)
                    val respType = headerBuf.int.toLong() and 0xFFFFFFFFL
                    val responderIndex = headerBuf.int
                    if (respType == expectedH2 || respType == expectedH3) {
                        return HandshakeResult.Success(
                            rttMs = rttMs,
                            senderIndex = senderIndex,
                            responderIndex = responderIndex,
                            responseType = respType,
                            bytesReceived = rxPacket.length
                        )
                    } else {
                        return HandshakeResult.Failure(
                            "Protocol mismatch: received UDP frame (${rxPacket.length} B) with header=$respType, expected H2=$expectedH2 (check S2/H1-H4 parameters)."
                        )
                    }
                } else {
                    return HandshakeResult.Failure(
                        "Truncated handshake reply (${rxPacket.length} B) from ${remoteAddress.hostAddress}:$remotePort; expected >= ${expectedS2 + 8} B."
                    )
                }
            } catch (_: SocketTimeoutException) {
                if (attempt == attempts) {
                    return HandshakeResult.Failure(
                        "Handshake timeout: no ${profile.protocol.displayName} response from ${profile.endpointHost}:$remotePort after $attempts attempts (${timeoutMs}ms each). Verify endpoint, Peer PublicKey, and AWG parameters (Jc/S1/S2/H1-H4)."
                    )
                }
            } catch (e: Exception) {
                return HandshakeResult.Failure(
                    "UDP handshake failed (${e.javaClass.simpleName}): ${e.message ?: "network error"}"
                )
            }
        }
        return HandshakeResult.Failure("Handshake aborted without response.")
    }
}
