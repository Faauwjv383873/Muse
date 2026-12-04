package com.example.network.hatch

import java.security.SecureRandom

/**
 * Pure-Kotlin RFC 7748 Curve25519 (X25519) key agreement.
 * Uses 16-limb 26-bit/16-bit TweetNaCl-style field arithmetic over GF(2^255 - 19)
 * so it works identically on Android API 24+ and JVM unit tests with zero external dependencies.
 */
object X25519 {

  private const val KEY_LEN = 32
  private val BASE_POINT_U: ByteArray = ByteArray(KEY_LEN).apply { this[0] = 9 }
  private val COEFF_121665 = LongArray(16).apply {
    this[0] = 0xdb41L
    this[1] = 1L
  }

  data class KeyPair(
    val privateKey: ByteArray,
    val publicKey: ByteArray,
  )

  fun generateKeyPair(random: SecureRandom = SecureRandom()): KeyPair {
    val priv = ByteArray(KEY_LEN)
    random.nextBytes(priv)
    clampPrivateKey(priv)
    val pub = publicFromPrivate(priv)
    return KeyPair(privateKey = priv, publicKey = pub)
  }

  fun publicFromPrivate(privateKey: ByteArray): ByteArray {
    require(privateKey.size == KEY_LEN) { "X25519 private key must be 32 bytes" }
    return scalarMult(privateKey, BASE_POINT_U)
  }

  fun scalarMult(privateKey: ByteArray, peerPublicKey: ByteArray): ByteArray {
    require(privateKey.size == KEY_LEN) { "X25519 private key must be 32 bytes" }
    require(peerPublicKey.size == KEY_LEN) { "X25519 public key must be 32 bytes" }

    val z = privateKey.copyOf()
    clampPrivateKey(z)

    // RFC 7748: mask the most significant bit of u-coordinate
    val uMasked = peerPublicKey.copyOf()
    uMasked[31] = (uMasked[31].toInt() and 0x7f).toByte()

    val x = unpack25519(uMasked)
    val a = LongArray(16).apply { this[0] = 1L }
    val b = x.copyOf()
    val c = LongArray(16)
    val d = LongArray(16).apply { this[0] = 1L }
    val e = LongArray(16)
    val f = LongArray(16)

    for (i in 254 downTo 0) {
      val bit = (z[i ushr 3].toInt() ushr (i and 7)) and 1
      sel25519(a, b, bit)
      sel25519(c, d, bit)
      add(e, a, c)
      sub(a, a, c)
      add(c, b, d)
      sub(b, b, d)
      mul(d, e, e)
      mul(f, a, a)
      mul(a, c, a)
      mul(c, b, e)
      add(e, a, c)
      sub(a, a, c)
      mul(b, a, a)
      sub(c, d, f)
      mul(a, c, COEFF_121665)
      add(a, a, d)
      mul(c, c, a)
      mul(a, d, f)
      mul(d, b, x)
      mul(b, e, e)
      sel25519(a, b, bit)
      sel25519(c, d, bit)
    }

    val invC = inv25519(c)
    val res = LongArray(16)
    mul(res, a, invC)
    return pack25519(res)
  }

  fun isAllZero(bytes: ByteArray): Boolean {
    var acc = 0
    for (b in bytes) {
      acc = acc or (b.toInt() and 0xff)
    }
    return acc == 0
  }

  private fun clampPrivateKey(k: ByteArray) {
    k[0] = (k[0].toInt() and 248).toByte()
    k[31] = ((k[31].toInt() and 127) or 64).toByte()
  }

  private fun unpack25519(n: ByteArray): LongArray {
    val o = LongArray(16)
    for (i in 0 until 16) {
      val lo = n[2 * i].toInt() and 0xff
      val hi = n[2 * i + 1].toInt() and 0xff
      o[i] = (lo + (hi shl 8)).toLong()
    }
    o[15] = o[15] and 0x7fffL
    return o
  }

  private fun pack25519(n: LongArray): ByteArray {
    val t = n.copyOf()
    val m = LongArray(16)
    car25519(t)
    car25519(t)
    car25519(t)
    for (j in 0 until 2) {
      m[0] = t[0] - 0xffedL
      for (i in 1 until 15) {
        m[i] = t[i] - 0xffffL - ((m[i - 1] ushr 16) and 1L)
        m[i - 1] = m[i - 1] and 0xffffL
      }
      m[15] = t[15] - 0x7fffL - ((m[14] ushr 16) and 1L)
      val b = ((m[15] ushr 16) and 1L).toInt()
      m[14] = m[14] and 0xffffL
      sel25519(t, m, 1 - b)
    }
    val out = ByteArray(32)
    for (i in 0 until 16) {
      out[2 * i] = (t[i] and 0xffL).toByte()
      out[2 * i + 1] = ((t[i] ushr 8) and 0xffL).toByte()
    }
    return out
  }

  private fun car25519(o: LongArray) {
    for (i in 0 until 16) {
      o[i] += 1L shl 16
      val c = o[i] shr 16
      val nextIdx = if (i < 15) i + 1 else 0
      val factor = if (i < 15) 1L else 38L
      o[nextIdx] += (c - 1L) * factor
      o[i] -= c shl 16
    }
  }

  private fun sel25519(p: LongArray, q: LongArray, b: Int) {
    val c = (b - 1).inv().toLong()
    for (i in 0 until 16) {
      val t = c and (p[i] xor q[i])
      p[i] = p[i] xor t
      q[i] = q[i] xor t
    }
  }

  private fun add(o: LongArray, a: LongArray, b: LongArray) {
    for (i in 0 until 16) o[i] = a[i] + b[i]
  }

  private fun sub(o: LongArray, a: LongArray, b: LongArray) {
    for (i in 0 until 16) o[i] = a[i] - b[i]
  }

  private fun mul(o: LongArray, a: LongArray, b: LongArray) {
    val t = LongArray(31)
    for (i in 0 until 16) {
      for (j in 0 until 16) {
        t[i + j] += a[i] * b[j]
      }
    }
    for (i in 0 until 15) {
      t[i] += 38L * t[i + 16]
    }
    for (i in 0 until 16) {
      o[i] = t[i]
    }
    car25519(o)
    car25519(o)
  }

  private fun sq(o: LongArray, a: LongArray) {
    mul(o, a, a)
  }

  private fun inv25519(i: LongArray): LongArray {
    val c = i.copyOf()
    val tmp = LongArray(16)
    for (a in 253 downTo 0) {
      sq(tmp, c)
      System.arraycopy(tmp, 0, c, 0, 16)
      if (a != 2 && a != 4) {
        mul(tmp, c, i)
        System.arraycopy(tmp, 0, c, 0, 16)
      }
    }
    return c
  }
}
