package com.example.network.hatch

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Noise_XX_25519_AESGCM_SHA256 client initiator matching muse.ai / Hatch gateway.
 */
object NoisePrimitives {
  private val PROTOCOL_NAME = "Noise_XX_25519_AESGCM_SHA256".toByteArray(Charsets.US_ASCII)

  fun sha256(data: ByteArray): ByteArray =
    MessageDigest.getInstance("SHA-256").digest(data)

  fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key, "HmacSHA256"))
    return mac.doFinal(data)
  }

  fun hkdf2(chainingKey: ByteArray, inputKeyMaterial: ByteArray): Pair<ByteArray, ByteArray> {
    val tempKey = hmacSha256(chainingKey, inputKeyMaterial)
    val out1 = hmacSha256(tempKey, byteArrayOf(0x01))
    val out2 = hmacSha256(tempKey, out1 + byteArrayOf(0x02))
    return out1 to out2
  }

  fun initialSymmetricHash(): ByteArray =
    if (PROTOCOL_NAME.size <= 32) {
      PROTOCOL_NAME.copyOf(32)
    } else {
      sha256(PROTOCOL_NAME)
    }

  fun nonce12(counter: Long): ByteArray {
    require(counter >= 0L) { "Noise nonce counter cannot be negative" }
    val nonce = ByteArray(12)
    for (i in 0 until 8) {
      nonce[4 + i] = ((counter ushr ((7 - i) * 8)) and 0xffL).toByte()
    }
    return nonce
  }
}

class NoiseCipherState(initialKey: ByteArray? = null) {
  private var key: ByteArray? = initialKey?.copyOf()
  private var nonceCounter: Long = 0L

  val hasKey: Boolean
    get() = key != null

  fun encryptWithAd(ad: ByteArray, plaintext: ByteArray): ByteArray {
    val activeKey = key ?: return plaintext.copyOf()
    val iv = NoisePrimitives.nonce12(nonceCounter++)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(activeKey, "AES"), GCMParameterSpec(128, iv))
    if (ad.isNotEmpty()) {
      cipher.updateAAD(ad)
    }
    return cipher.doFinal(plaintext)
  }

  fun decryptWithAd(ad: ByteArray, ciphertext: ByteArray): ByteArray {
    val activeKey = key ?: return ciphertext.copyOf()
    val iv = NoisePrimitives.nonce12(nonceCounter++)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(activeKey, "AES"), GCMParameterSpec(128, iv))
    if (ad.isNotEmpty()) {
      cipher.updateAAD(ad)
    }
    return cipher.doFinal(ciphertext)
  }
}

class NoiseSymmetricState {
  private var ck: ByteArray = NoisePrimitives.initialSymmetricHash()
  var h: ByteArray = ck.copyOf()
    private set
  private var cipher = NoiseCipherState(null)

  init {
    // Explicit empty prologue MixHash("") matching Muse web client
    mixHash(ByteArray(0))
  }

  fun mixHash(data: ByteArray) {
    h = NoisePrimitives.sha256(h + data)
  }

  fun mixKey(ikm: ByteArray) {
    val (newCk, tempK) = NoisePrimitives.hkdf2(ck, ikm)
    ck = newCk
    cipher = NoiseCipherState(tempK)
  }

  fun encryptAndHash(plaintext: ByteArray): ByteArray {
    val ciphertext = cipher.encryptWithAd(h, plaintext)
    mixHash(ciphertext)
    return ciphertext
  }

  fun decryptAndHash(ciphertext: ByteArray): ByteArray {
    val plaintext = cipher.decryptWithAd(h, ciphertext)
    mixHash(ciphertext)
    return plaintext
  }

  fun split(): Pair<NoiseCipherState, NoiseCipherState> {
    val (k1, k2) = NoisePrimitives.hkdf2(ck, ByteArray(0))
    return NoiseCipherState(k1) to NoiseCipherState(k2)
  }
}

class NoiseXXInitiator(
  private val random: SecureRandom = SecureRandom(),
) {
  private val symmetric = NoiseSymmetricState()
  private var ePriv: ByteArray? = null
  private var sPriv: ByteArray? = null
  private var re: ByteArray? = null
  var remoteStaticPublicKey: ByteArray? = null
    private set
  private var phase: Int = 1

  fun writeMessage1(payload: ByteArray = defaultClientNoncePayload()): ByteArray {
    check(phase == 1) { "writeMessage1 called in phase $phase" }
    val kp = X25519.generateKeyPair(random)
    ePriv = kp.privateKey
    symmetric.mixHash(kp.publicKey)
    val encryptedPayload = symmetric.encryptAndHash(payload)
    phase = 2
    return kp.publicKey + encryptedPayload
  }

  fun readMessage2(msg: ByteArray): ByteArray {
    check(phase == 2) { "readMessage2 called in phase $phase" }
    require(msg.size >= 80) { "Noise message2 too short: ${msg.size} bytes" }
    val localE = requireNotNull(ePriv)

    val responderE = msg.copyOfRange(0, 32)
    re = responderE
    symmetric.mixHash(responderE)
    symmetric.mixKey(dh(localE, responderE)) // ee

    val encryptedRs = msg.copyOfRange(32, 80)
    val rs = symmetric.decryptAndHash(encryptedRs)
    require(rs.size == 32) { "Responder static key must be 32 bytes" }
    remoteStaticPublicKey = rs
    symmetric.mixKey(dh(localE, rs)) // es

    val encryptedPayload = msg.copyOfRange(80, msg.size)
    val payload = symmetric.decryptAndHash(encryptedPayload)
    phase = 3
    return payload
  }

  fun writeMessage3(payload: ByteArray = ByteArray(0)): ByteArray {
    check(phase == 3) { "writeMessage3 called in phase $phase" }
    val responderE = requireNotNull(re) { "Missing responder ephemeral key" }
    val kp = X25519.generateKeyPair(random)
    sPriv = kp.privateKey

    val encryptedStatic = symmetric.encryptAndHash(kp.publicKey)
    symmetric.mixKey(dh(kp.privateKey, responderE)) // se
    val encryptedPayload = symmetric.encryptAndHash(payload)
    phase = 4
    return encryptedStatic + encryptedPayload
  }

  fun split(): Pair<NoiseCipherState, NoiseCipherState> {
    check(phase == 4) { "split called in phase $phase" }
    phase = 5
    return symmetric.split()
  }

  private fun dh(priv: ByteArray, peerPub: ByteArray): ByteArray {
    val shared = X25519.scalarMult(priv, peerPub)
    if (X25519.isAllZero(shared)) {
      throw IllegalStateException("X25519 shared secret is all-zero")
    }
    return shared
  }

  private fun defaultClientNoncePayload(): ByteArray {
    // Protobuf field 1 (wire type 2 = 0x0a), length 32 (0x20), 32 CSPRNG freshness nonce bytes
    val nonce = ByteArray(32)
    random.nextBytes(nonce)
    return byteArrayOf(0x0a, 0x20) + nonce
  }
}
