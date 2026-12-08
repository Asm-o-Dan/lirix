package com.lirix.app.lrchub

import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Signing interop with Cloudflare Web Crypto. The JDK's own `SHA256withECDSAinP1363Format`
 * (not available on Android, hence the converter) is the independent oracle for the P1363 form.
 */
class LrcHubCryptoTest {
    private val spki = Base64.getDecoder().decode(LrcHubGolden.sig("publicKeySpki"))
    private val p1363 = Base64.getUrlDecoder().decode(LrcHubGolden.sig("signatureP1363Base64Url"))
    private val der = Base64.getDecoder().decode(LrcHubGolden.sig("signatureDerBase64"))
    private val payload = LrcHubGolden.sig("canonicalPayload").toByteArray(Charsets.UTF_8)

    private fun jdkP1363Verify(publicSpki: ByteArray, data: ByteArray, signature: ByteArray): Boolean {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicSpki))
        return Signature.getInstance("SHA256withECDSAinP1363Format").run { initVerify(key); update(data); verify(signature) }
    }

    @Test fun goldenKeyIdBodyHashAndCanonicalPayload() {
        assertEquals(LrcHubGolden.sig("keyId"), LrcHubCrypto.keyId(spki))
        assertEquals(LrcHubGolden.sig("bodySha256"), LrcHubCrypto.sha256Hex(LrcHubGolden.sig("body").toByteArray(Charsets.UTF_8)))
        assertEquals(LrcHubGolden.sig("canonicalPayload"), LrcHubCrypto.canonicalPayload(
            LrcHubGolden.sig("method"), LrcHubGolden.sig("path"), LrcHubGolden.timestampSec, LrcHubGolden.sig("nonce"), LrcHubGolden.sig("bodySha256")))
    }

    @Test fun goldenSignatureVerifiesAndConvertsBothWays() {
        assertEquals(64, p1363.size)
        assertTrue(LrcHubCrypto.verifyP1363(spki, payload, p1363))
        assertContentEquals(p1363, LrcHubCrypto.derToP1363(der))
        assertContentEquals(der, LrcHubCrypto.p1363ToDer(p1363))
        val tampered = p1363.copyOf().also { it[10] = (it[10].toInt() xor 1).toByte() }
        assertFalse(LrcHubCrypto.verifyP1363(spki, payload, tampered))
        assertFalse(LrcHubCrypto.verifyP1363(spki, payload + 0x20, p1363))
    }

    @Test fun goldenPrivateKeyRestoresAndItsFreshSignaturesVerifyWithTheJdkP1363Verifier() {
        val identity = assertNotNull(LrcHubCrypto.identityFrom(LrcHubGolden.sig("privateKeyPkcs8"), LrcHubGolden.sig("publicKeySpki")))
        assertEquals(LrcHubGolden.sig("keyId"), identity.keyId)
        repeat(50) { i ->
            val data = "payload $i".toByteArray()
            val signature = LrcHubCrypto.signP1363(identity.privateKey, data)
            assertEquals(64, signature.size)
            assertTrue(jdkP1363Verify(spki, data, signature), "signature $i")
        }
    }

    @Test fun signedHeadersAreWhatTheWorkerChecks() {
        val identity = LrcHubCrypto.generateIdentity()
        val body = """{"vote":1}""".toByteArray()
        val headers = LrcHubCrypto.signRequest(identity, "POST", "/v1/lrc/${"a".repeat(32)}/vote", body, 1_765_180_800, "n0nce0123456789abcdef")
        assertEquals(identity.keyId, headers.getValue("X-Lirix-Key-Id"))
        assertEquals(LrcHubCrypto.keyId(Base64.getDecoder().decode(headers.getValue("X-Lirix-PubKey"))), identity.keyId)
        assertEquals("1765180800", headers.getValue("X-Lirix-Timestamp"))
        val signature = headers.getValue("X-Lirix-Signature")
        assertTrue(Regex("^[A-Za-z0-9_-]{86}$").matches(signature), signature)
        val expectedPayload = "POST\n/v1/lrc/${"a".repeat(32)}/vote\n1765180800\nn0nce0123456789abcdef\n" + LrcHubCrypto.sha256Hex(body)
        assertTrue(jdkP1363Verify(identity.publicKeySpki, expectedPayload.toByteArray(), Base64.getUrlDecoder().decode(signature)))
    }

    @Test fun derIntegersWithLeadingZerosAndHighBitsArePaddedCorrectly() {
        // r = 0x00…01 (31 zero bytes), s with the high bit set: DER is 02 01 01 / 02 21 00 ff….
        val raw = ByteArray(64).also { it[31] = 1; for (i in 32 until 64) it[i] = 0xff.toByte() }
        val encoded = LrcHubCrypto.p1363ToDer(raw)
        assertContentEquals(byteArrayOf(0x30, 38, 0x02, 0x01, 0x01, 0x02, 0x21, 0x00) + ByteArray(32) { 0xff.toByte() }, encoded)
        assertContentEquals(raw, LrcHubCrypto.derToP1363(encoded))
        // The JDK agrees on the same conversion for many real signatures (r or s shorter than 32 bytes included).
        val identity = LrcHubCrypto.generateIdentity()
        repeat(200) { i ->
            val data = byteArrayOf(i.toByte())
            val jdkDer = Signature.getInstance("SHA256withECDSA").run { initSign(identity.privateKey); update(data); sign() }
            assertTrue(jdkP1363Verify(identity.publicKeySpki, data, LrcHubCrypto.derToP1363(jdkDer)))
            assertContentEquals(jdkDer, LrcHubCrypto.p1363ToDer(LrcHubCrypto.derToP1363(jdkDer)))
        }
    }

    @Test fun malformedDerIsRejected() {
        assertFailsWith<IllegalArgumentException> { LrcHubCrypto.derToP1363(byteArrayOf(0x31, 6, 2, 1, 1, 2, 1, 1)) }
        assertFailsWith<IllegalArgumentException> { LrcHubCrypto.derToP1363(der + 0) }
        assertFailsWith<IllegalArgumentException> { LrcHubCrypto.derToP1363(der.copyOf(der.size - 1)) }
        assertFailsWith<IllegalArgumentException> { LrcHubCrypto.p1363ToDer(ByteArray(63)) }
        val negative = byteArrayOf(0x30, 6, 0x02, 0x01, 0x80.toByte(), 0x02, 0x01, 0x01)
        assertFailsWith<IllegalArgumentException> { LrcHubCrypto.derToP1363(negative) }
        assertFalse(LrcHubCrypto.verifyP1363(spki, payload, ByteArray(10)))
    }

    @Test fun damagedOrMismatchedStoredIdentityIsRefused() {
        val a = LrcHubCrypto.generateIdentity()
        val b = LrcHubCrypto.generateIdentity()
        assertNotNull(LrcHubCrypto.identityFrom(a.privateKeyPkcs8Base64, a.publicKeyBase64))
        assertNull(LrcHubCrypto.identityFrom(a.privateKeyPkcs8Base64, b.publicKeyBase64))
        assertNull(LrcHubCrypto.identityFrom("not base64!", a.publicKeyBase64))
        assertNull(LrcHubCrypto.identityFrom(a.privateKeyPkcs8Base64, ""))
        assertTrue(a.keyId != b.keyId)
        assertEquals(8, a.shortId.length)
        assertTrue(Regex("^[0-9a-f]{32}$").matches(LrcHubCrypto.newNonce()))
    }
}
