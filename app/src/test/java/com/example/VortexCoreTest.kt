package com.example

import com.example.config.WgConfigParser
import com.example.crypto.VortexCrypto
import com.example.data.local.VpnProfileEntity
import com.example.data.model.ProtocolType
import com.example.scanner.AmneziaScannerEngine
import com.example.vpn.AmneziaPacketEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VortexCoreTest {

    @Test
    fun `curve25519 keygen and public key derivation are deterministic`() {
        val kp = VortexCrypto.generateKeyPair()
        assertTrue(VortexCrypto.isValidKey(kp.privateKeyBase64))
        assertTrue(VortexCrypto.isValidKey(kp.publicKeyBase64))
        assertEquals(kp.publicKeyBase64, VortexCrypto.derivePublicKey(kp.privateKeyBase64))

        val hash = VortexCrypto.blake2s("vortex-android".toByteArray(), outLen = 16)
        assertEquals(16, hash.size)
    }

    @Test
    fun `amneziawg 3_1 config roundtrip and invariant validation`() {
        val kp1 = VortexCrypto.generateKeyPair()
        val kp2 = VortexCrypto.generateKeyPair()
        val rawConf = """
            [Interface]
            PrivateKey = ${kp1.privateKeyBase64}
            Address = 10.9.0.2/32
            DNS = 1.1.1.1
            MTU = 1280
            Jc = 6
            Jmin = 40
            Jmax = 90
            S1 = 30
            S2 = 64
            H1 = 1001001001
            H2 = 2002002002
            H3 = 3003003003
            H4 = 4004004004
            CPS = <b 0xc70000000108><r 16><t>
            Jitter = 45
            Decoy = true

            [Peer]
            PublicKey = ${kp2.publicKeyBase64}
            Endpoint = 162.159.192.1:2408
            AllowedIPs = 0.0.0.0/0, ::/0
            PersistentKeepalive = 25
        """.trimIndent()

        val parsed = WgConfigParser.parseConfig(rawConf, "AWG 3.1 Test").getOrThrow()
        assertEquals(ProtocolType.AMNEZIA_WG_3_1, parsed.protocol)
        assertEquals(6, parsed.jc)
        assertEquals(45, parsed.jitterMs)
        assertTrue(parsed.decoyEnabled)
        assertEquals("162.159.192.1", parsed.endpointHost)
        assertEquals(2408, parsed.endpointPort)

        // S1 + 56 == S2 must fail validation
        val invalid = parsed.copy(s1 = 10, s2 = 66)
        assertFalse(WgConfigParser.validate(invalid).isValid)

        // Build real AmneziaWG initiation packet: size must equal S1 + 148
        val packet = AmneziaPacketEngine.buildInitiationPacket(parsed, senderIndex = 42).getOrThrow()
        assertEquals(parsed.s1 + 148, packet.size)
    }

    @Test
    fun `cps template compiler and scanner target parser work`() {
        val compiled = AmneziaPacketEngine.compileCpsTemplate("<b 0xc7000000><r 12><t><c>", counter = 7)
        assertEquals(4 + 12 + 4 + 4, compiled.size)

        val scanner = AmneziaScannerEngine()
        val targets = scanner.parseTargets(
            "162.159.192.1:2408|cloudflare.com\n162.159.193.1/30:51820",
            defaultSni = "example.com",
            defaultPort = 443
        )
        assertTrue(targets.size >= 5)
        assertNotNull(targets.firstOrNull { it.host == "162.159.192.1" && it.sni == "cloudflare.com" })
    }
}
