package com.example.crypto

import android.util.Base64
import java.math.BigInteger
import java.security.SecureRandom

/**
 * Pure-Kotlin RFC 7748 X25519 (Curve25519) + RFC 7693 BLAKE2s cryptographic primitives
 * for real WireGuard and AmneziaWG key generation and handshake MAC1 packet synthesis.
 */
object VortexCrypto {

    private val P: BigInteger = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19))
    private val A24: BigInteger = BigInteger.valueOf(121665)
    private val BASE_POINT_U: BigInteger = BigInteger.valueOf(9)
    private val random = SecureRandom()

    data class KeyPair(
        val privateKeyBase64: String,
        val publicKeyBase64: String
    )

    fun generateKeyPair(): KeyPair {
        val privateBytes = ByteArray(32)
        random.nextBytes(privateBytes)
        clampScalar(privateBytes)
        val publicBytes = x25519PublicKey(privateBytes)
        return KeyPair(
            privateKeyBase64 = Base64.encodeToString(privateBytes, Base64.NO_WRAP),
            publicKeyBase64 = Base64.encodeToString(publicBytes, Base64.NO_WRAP)
        )
    }

    fun generateEphemeralBytes(): Pair<ByteArray, ByteArray> {
        val priv = ByteArray(32)
        random.nextBytes(priv)
        clampScalar(priv)
        return priv to x25519PublicKey(priv)
    }

    fun derivePublicKey(privateKeyBase64: String): String? {
        val priv = decodeKey(privateKeyBase64) ?: return null
        val clamped = priv.copyOf()
        clampScalar(clamped)
        return Base64.encodeToString(x25519PublicKey(clamped), Base64.NO_WRAP)
    }

    fun decodeKey(base64Key: String): ByteArray? {
        val trimmed = base64Key.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val decoded = Base64.decode(trimmed, Base64.DEFAULT)
            if (decoded.size == 32) decoded else null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun isValidKey(base64Key: String): Boolean = decodeKey(base64Key) != null

    fun randomBytes(length: Int): ByteArray {
        if (length <= 0) return ByteArray(0)
        return ByteArray(length).also { random.nextBytes(it) }
    }

    private fun clampScalar(k: ByteArray) {
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = (k[31].toInt() and 127).toByte()
        k[31] = (k[31].toInt() or 64).toByte()
    }

    fun x25519PublicKey(privateKey: ByteArray): ByteArray {
        val uBytes = ByteArray(32).apply { this[0] = 9 }
        return x25519(privateKey, uBytes)
    }

    fun x25519(scalarInput: ByteArray, uInput: ByteArray): ByteArray {
        val kBytes = scalarInput.copyOf(32)
        clampScalar(kBytes)
        val uBytes = uInput.copyOf(32)
        uBytes[31] = (uBytes[31].toInt() and 127).toByte()

        val u = decodeLittleEndian(uBytes).mod(P)
        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = u
        var z3 = BigInteger.ONE
        var swap = 0

        for (t in 254 downTo 0) {
            val kt = (kBytes[t ushr 3].toInt() ushr (t and 7)) and 1
            swap = swap xor kt
            if (swap == 1) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = kt

            val a = x2.add(z2).mod(P)
            val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P)
            val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P)
            val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P)
            val cb = c.multiply(b).mod(P)

            val daPlusCb = da.add(cb).mod(P)
            val daMinusCb = da.subtract(cb).mod(P)

            x3 = daPlusCb.multiply(daPlusCb).mod(P)
            z3 = u.multiply(daMinusCb.multiply(daMinusCb).mod(P)).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e).mod(P)).mod(P)).mod(P)
        }

        if (swap == 1) {
            val tx = x2; x2 = x3; x3 = tx
            val tz = z2; z2 = z3; z3 = tz
        }

        val result = x2.multiply(z2.modPow(P.subtract(BigInteger.TWO), P)).mod(P)
        return encodeLittleEndian(result)
    }

    private fun decodeLittleEndian(bytes: ByteArray): BigInteger {
        val reversed = ByteArray(bytes.size)
        for (i in bytes.indices) {
            reversed[bytes.size - 1 - i] = bytes[i]
        }
        return BigInteger(1, reversed)
    }

    private fun encodeLittleEndian(value: BigInteger): ByteArray {
        val be = value.toByteArray()
        val out = ByteArray(32)
        var outIdx = 0
        for (i in be.size - 1 downTo 0) {
            if (outIdx >= 32) break
            out[outIdx++] = be[i]
        }
        return out
    }

    // --- RFC 7693 BLAKE2s (used by WireGuard / AmneziaWG for Noise hashing and MAC1) ---

    private val IV = intArrayOf(
        0x6A09E667, 0xBB67AE85.toInt(), 0x3C6EF372, 0xA54FF53A.toInt(),
        0x510E527F, 0x9B05688C.toInt(), 0x1F83D9AB, 0x5BE0CD19
    )

    private val SIGMA = arrayOf(
        intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15),
        intArrayOf(14, 10, 4, 8, 9, 15, 13, 6, 1, 12, 0, 2, 11, 7, 5, 3),
        intArrayOf(11, 8, 12, 0, 5, 2, 15, 13, 10, 14, 3, 6, 7, 1, 9, 4),
        intArrayOf(7, 9, 3, 1, 13, 12, 11, 14, 2, 6, 5, 10, 4, 0, 15, 8),
        intArrayOf(9, 0, 5, 7, 2, 4, 10, 15, 14, 1, 11, 12, 6, 8, 3, 13),
        intArrayOf(2, 12, 6, 10, 0, 11, 8, 3, 4, 13, 7, 5, 15, 14, 1, 9),
        intArrayOf(12, 5, 1, 15, 14, 13, 4, 10, 0, 7, 6, 3, 9, 2, 8, 11),
        intArrayOf(13, 11, 7, 14, 12, 1, 3, 9, 5, 0, 15, 4, 8, 6, 2, 10),
        intArrayOf(6, 15, 14, 9, 11, 3, 0, 8, 12, 2, 13, 7, 1, 4, 10, 5),
        intArrayOf(10, 2, 8, 4, 7, 6, 1, 5, 15, 11, 9, 14, 3, 12, 13, 0)
    )

    fun blake2s(data: ByteArray, key: ByteArray = ByteArray(0), outLen: Int = 32): ByteArray {
        require(outLen in 1..32)
        require(key.size <= 32)

        val h = IV.copyOf()
        h[0] = h[0] xor (0x01010000 xor (key.size shl 8) xor outLen)

        val totalBlocks = mutableListOf<ByteArray>()
        if (key.isNotEmpty()) {
            val keyBlock = ByteArray(64)
            key.copyInto(keyBlock)
            totalBlocks.add(keyBlock)
        }

        var offset = 0
        while (offset < data.size) {
            val chunkLen = minOf(64, data.size - offset)
            val block = ByteArray(64)
            data.copyInto(block, 0, offset, offset + chunkLen)
            totalBlocks.add(block)
            offset += chunkLen
        }
        if (totalBlocks.isEmpty()) {
            totalBlocks.add(ByteArray(64))
        }

        val totalInputBytes = (if (key.isNotEmpty()) 64 else 0) + data.size
        var bytesProcessed = 0
        for (i in totalBlocks.indices) {
            val isLast = (i == totalBlocks.lastIndex)
            bytesProcessed = if (isLast) totalInputBytes else bytesProcessed + 64
            compress(h, totalBlocks[i], bytesProcessed.toLong(), isLast)
        }

        val output = ByteArray(outLen)
        for (i in 0 until outLen) {
            output[i] = ((h[i ushr 2] ushr ((i and 3) * 8)) and 0xFF).toByte()
        }
        return output
    }

    private fun compress(h: IntArray, block: ByteArray, t: Long, isLast: Boolean) {
        val v = IntArray(16)
        val m = IntArray(16)
        for (i in 0 until 8) {
            v[i] = h[i]
            v[i + 8] = IV[i]
        }
        v[12] = v[12] xor (t and 0xFFFFFFFFL).toInt()
        v[13] = v[13] xor ((t ushr 32) and 0xFFFFFFFFL).toInt()
        if (isLast) {
            v[14] = v[14].inv()
        }
        for (i in 0 until 16) {
            val b = i * 4
            m[i] = (block[b].toInt() and 0xFF) or
                ((block[b + 1].toInt() and 0xFF) shl 8) or
                ((block[b + 2].toInt() and 0xFF) shl 16) or
                ((block[b + 3].toInt() and 0xFF) shl 24)
        }

        for (r in 0 until 10) {
            val s = SIGMA[r]
            mix(v, 0, 4, 8, 12, m[s[0]], m[s[1]])
            mix(v, 1, 5, 9, 13, m[s[2]], m[s[3]])
            mix(v, 2, 6, 10, 14, m[s[4]], m[s[5]])
            mix(v, 3, 7, 11, 15, m[s[6]], m[s[7]])
            mix(v, 0, 5, 10, 15, m[s[8]], m[s[9]])
            mix(v, 1, 6, 11, 12, m[s[10]], m[s[11]])
            mix(v, 2, 7, 8, 13, m[s[12]], m[s[13]])
            mix(v, 3, 4, 9, 14, m[s[14]], m[s[15]])
        }

        for (i in 0 until 8) {
            h[i] = h[i] xor v[i] xor v[i + 8]
        }
    }

    private fun mix(v: IntArray, a: Int, b: Int, c: Int, d: Int, x: Int, y: Int) {
        v[a] = v[a] + v[b] + x
        v[d] = Integer.rotateRight(v[d] xor v[a], 16)
        v[c] = v[c] + v[d]
        v[b] = Integer.rotateRight(v[b] xor v[c], 12)
        v[a] = v[a] + v[b] + y
        v[d] = Integer.rotateRight(v[d] xor v[a], 8)
        v[c] = v[c] + v[d]
        v[b] = Integer.rotateRight(v[b] xor v[c], 7)
    }
}
