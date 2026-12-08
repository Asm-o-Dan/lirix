package com.lirix.app.lrchub

import java.io.ByteArrayOutputStream
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

/**
 * The anonymous device key that signs LRC Hub writes. [keyId] is SHA-256 of the SPKI bytes.
 * Nothing in it identifies the user; a new key is a new, unrelated identity.
 */
class LrcHubIdentity(val keyId: String, val publicKeySpki: ByteArray, val privateKey: PrivateKey) {
    val publicKeyBase64: String get() = Base64.getEncoder().encodeToString(publicKeySpki)
    val privateKeyPkcs8Base64: String get() = Base64.getEncoder().encodeToString(privateKey.encoded)
    /** The short form shown to the user and used as the author tag of entries. */
    val shortId: String get() = keyId.take(8)
}

/**
 * ECDSA P-256 / SHA-256 request signing of contract §3 with only `java.security` (Android API 26+).
 * Android and older JDKs sign in ASN.1 DER; Cloudflare Web Crypto verifies IEEE P1363 (64 bytes
 * `r || s`), so signatures are converted here in both directions.
 */
object LrcHubCrypto {
    const val HEADER_KEY_ID = "X-Lirix-Key-Id"
    const val HEADER_PUBLIC_KEY = "X-Lirix-PubKey"
    const val HEADER_TIMESTAMP = "X-Lirix-Timestamp"
    const val HEADER_NONCE = "X-Lirix-Nonce"
    const val HEADER_SIGNATURE = "X-Lirix-Signature"
    private const val COORDINATE = 32

    fun generateIdentity(random: SecureRandom = SecureRandom()): LrcHubIdentity {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec("secp256r1"), random)
        val pair = generator.generateKeyPair()
        val spki = pair.public.encoded
        return LrcHubIdentity(keyId(spki), spki, pair.private)
    }

    /** Restores a stored identity; null when the parts are damaged or do not belong together. */
    fun identityFrom(privatePkcs8Base64: String, publicSpkiBase64: String): LrcHubIdentity? = runCatching {
        val factory = KeyFactory.getInstance("EC")
        val spki = Base64.getDecoder().decode(publicSpkiBase64.trim())
        val publicKey = factory.generatePublic(X509EncodedKeySpec(spki))
        require(isP256(publicKey))
        val privateKey = factory.generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(privatePkcs8Base64.trim())))
        val probe = "lirix-lrc-hub-identity".toByteArray(Charsets.UTF_8)
        require(verifyP1363(spki, probe, signP1363(privateKey, probe)))
        LrcHubIdentity(keyId(spki), spki, privateKey)
    }.getOrNull()

    fun keyId(spki: ByteArray): String = LrcHubFingerprint.sha256Hex(spki)

    fun sha256Hex(bytes: ByteArray): String = LrcHubFingerprint.sha256Hex(bytes)

    /** `METHOD\nPATH\nTIMESTAMP\nNONCE\nSHA256_HEX(RAW_BODY)`; PATH without the query string. */
    fun canonicalPayload(method: String, path: String, timestampSec: Long, nonce: String, bodySha256Hex: String): String =
        "${method.uppercase()}\n$path\n$timestampSec\n$nonce\n$bodySha256Hex"

    /** 32 lowercase hex characters from a secure random source (contract: 16–64 alphanumerics). */
    fun newNonce(random: SecureRandom = SecureRandom()): String =
        ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

    fun signP1363(privateKey: PrivateKey, data: ByteArray): ByteArray {
        val der = Signature.getInstance("SHA256withECDSA").run { initSign(privateKey); update(data); sign() }
        return derToP1363(der)
    }

    fun verifyP1363(publicSpki: ByteArray, data: ByteArray, signature: ByteArray): Boolean = runCatching {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicSpki))
        if (!isP256(key)) return@runCatching false
        Signature.getInstance("SHA256withECDSA").run { initVerify(key); update(data); verify(p1363ToDer(signature)) }
    }.getOrDefault(false)

    /** The five signature headers for one request with exactly these [body] bytes. */
    fun signRequest(
        identity: LrcHubIdentity, method: String, path: String, body: ByteArray, timestampSec: Long, nonce: String
    ): Map<String, String> {
        val payload = canonicalPayload(method, path, timestampSec, nonce, sha256Hex(body))
        val signature = signP1363(identity.privateKey, payload.toByteArray(Charsets.UTF_8))
        return linkedMapOf(
            HEADER_KEY_ID to identity.keyId,
            HEADER_PUBLIC_KEY to identity.publicKeyBase64,
            HEADER_TIMESTAMP to timestampSec.toString(),
            HEADER_NONCE to nonce,
            HEADER_SIGNATURE to Base64.getUrlEncoder().withoutPadding().encodeToString(signature)
        )
    }

    /** Order n of NIST P-256 (secp256r1); secp256k1 has the same sizes, so the value is compared. */
    private val P256_ORDER = java.math.BigInteger("FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16)

    private fun isP256(key: PublicKey): Boolean =
        key is ECPublicKey && key.params.curve.field.fieldSize == 256 && key.params.order == P256_ORDER

    /** ASN.1 `SEQUENCE { INTEGER r, INTEGER s }` → 64 bytes `r || s`, each left-padded to 32 bytes. */
    fun derToP1363(der: ByteArray): ByteArray {
        var index = 0
        require(der.size >= 8 && der[index++] == 0x30.toByte()) { "not a DER sequence" }
        val (sequenceLength, afterLength) = readLength(der, index)
        index = afterLength
        require(index + sequenceLength == der.size) { "DER length mismatch" }
        val (r, afterR) = readInteger(der, index)
        val (s, afterS) = readInteger(der, afterR)
        require(afterS == der.size) { "trailing DER bytes" }
        val out = ByteArray(2 * COORDINATE)
        r.copyInto(out, COORDINATE - r.size)
        s.copyInto(out, 2 * COORDINATE - s.size)
        return out
    }

    /** 64 bytes `r || s` → minimal ASN.1 DER, as `Signature.verify` expects. */
    fun p1363ToDer(raw: ByteArray): ByteArray {
        require(raw.size == 2 * COORDINATE) { "P1363 signature must be 64 bytes" }
        val r = derInteger(raw.copyOfRange(0, COORDINATE))
        val s = derInteger(raw.copyOfRange(COORDINATE, 2 * COORDINATE))
        val body = r + s
        return ByteArrayOutputStream().apply {
            write(0x30)
            writeLength(body.size)
            write(body)
        }.toByteArray()
    }

    private fun ByteArrayOutputStream.writeLength(length: Int) {
        if (length < 0x80) write(length) else { write(0x81); write(length) }
    }

    private fun derInteger(unsigned: ByteArray): ByteArray {
        var start = 0
        while (start < unsigned.size - 1 && unsigned[start] == 0.toByte()) start++
        var value = unsigned.copyOfRange(start, unsigned.size)
        if (value[0].toInt() and 0x80 != 0) value = byteArrayOf(0) + value
        return byteArrayOf(0x02, value.size.toByte()) + value
    }

    private fun readLength(der: ByteArray, at: Int): Pair<Int, Int> {
        require(at < der.size) { "truncated DER" }
        val first = der[at].toInt() and 0xff
        return when {
            first < 0x80 -> first to at + 1
            first == 0x81 && at + 1 < der.size -> (der[at + 1].toInt() and 0xff).also { require(it >= 0x80) { "non-minimal DER length" } } to at + 2
            else -> throw IllegalArgumentException("unsupported DER length")
        }
    }

    /** An unsigned big-endian value of at most 32 bytes, without its sign padding. */
    private fun readInteger(der: ByteArray, at: Int): Pair<ByteArray, Int> {
        require(at < der.size && der[at] == 0x02.toByte()) { "expected DER INTEGER" }
        val (length, start) = readLength(der, at + 1)
        require(length in 1..COORDINATE + 1 && start + length <= der.size) { "bad DER INTEGER length" }
        var value = der.copyOfRange(start, start + length)
        require(value[0].toInt() and 0x80 == 0) { "negative DER INTEGER" }
        while (value.size > 1 && value[0] == 0.toByte()) value = value.copyOfRange(1, value.size)
        require(value.size <= COORDINATE) { "DER INTEGER too large for P-256" }
        return value to start + length
    }
}
