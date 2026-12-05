package com.example.network.tempmail

import java.security.MessageDigest
import kotlinx.serialization.Serializable
import okio.ByteString.Companion.encodeUtf8

@Serializable
enum class TempMailProviderType(val badgeLabel: String) {
  RANDOM("Random"),
  DOMAIN("Domain"),
  POPULAR("Popular"),
}

@Serializable
data class TempMailAttachment(
  val id: String = "",
  val filename: String = "",
  val size: Long = 0L,
  val contentType: String = "",
)

@Serializable
data class TempMailMessage(
  val id: String,
  val mailboxEmail: String,
  val fromName: String,
  val fromEmail: String,
  val subject: String,
  val bodyPreview: String,
  val bodyHtml: String = "",
  val bodyText: String = "",
  val receivedAtEpochSec: Long = 0L,
  val attachmentsCount: Int = 0,
  val attachments: List<TempMailAttachment> = emptyList(),
  val extractedOtp: String? = null,
  val isFullBodyLoaded: Boolean = false,
  val isRead: Boolean = false,
)

@Serializable
data class TempMailAccount(
  val email: String,
  val provider: TempMailProviderType,
  val jwtToken: String? = null,
  val etag: String? = null,
  val createdAtMs: Long = System.currentTimeMillis(),
  val expiresAtMs: Long? = null,
  val messages: List<TempMailMessage> = emptyList(),
)

@Serializable
data class TempMailDomain(
  val name: String,
  val type: String = "public",
  val forwardAvailable: Boolean = false,
  val forwardMaxSeconds: Long = 0L,
)

@Serializable
data class TempMailStoreSnapshot(
  val activeEmail: String? = null,
  val accounts: List<TempMailAccount> = emptyList(),
)

object TempMailCryptoAndOtp {

  fun md5Hex(input: String): String {
    val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
  }

  /**
   * Computes mail-server-2.1timetech.com `params` query parameter:
   * 1. JSON string `{"email":"<email>"}`
   * 2. Base64-encode
   * 3. Substitute: b <-> 5, 4 <-> *, z <-> B, s <-> q
   * 4. Reverse entire string
   */
  fun encodePopularParams(email: String): String {
    val normalized = email.trim()
    val payloadJson = """{"email":${quoteJsonString(normalized)}}"""
    val b64 = payloadJson.encodeUtf8().base64()
    val substituted =
      buildString(b64.length) {
        for (ch in b64) {
          append(
            when (ch) {
              'b' -> '5'
              '5' -> 'b'
              '4' -> '*'
              '*' -> '4'
              'z' -> 'B'
              'B' -> 'z'
              's' -> 'q'
              'q' -> 's'
              else -> ch
            }
          )
        }
      }
    return substituted.reversed()
  }

  fun popularEmailHash(email: String): String = md5Hex(email.lowercase().trim())

  fun gravatarUrl(senderEmail: String): String {
    val clean = senderEmail.lowercase().trim()
    val hash = md5Hex(clean.ifBlank { "unknown@example.com" })
    return "https://www.gravatar.com/avatar/$hash?d=mp&s=96"
  }

  /**
   * Generates a Gmail dot-trick variation of the supplied Gmail address (or username).
   */
  fun generateGmailDotVariant(
    baseInput: String,
    existingAddresses: Set<String> = emptySet(),
  ): String {
    val cleaned = baseInput.trim().lowercase()
    val localRaw = cleaned.substringBefore("@").replace(".", "").filter { it.isLetterOrDigit() }
    val baseLocal = if (localRaw.length >= 2) localRaw else "museuser${(100..999).random()}"
    val domain =
      if (cleaned.contains("@") && cleaned.substringAfter("@").isNotBlank()) {
        val d = cleaned.substringAfter("@")
        if (d == "googlemail.com") "gmail.com" else d
      } else {
        "gmail.com"
      }

    val existingLower = existingAddresses.map { it.lowercase() }.toHashSet()
    val gapCount = baseLocal.length - 1
    if (gapCount <= 0) return "$baseLocal@$domain"

    // Try randomized dot masks first
    repeat(64) { attempt ->
      val sb = StringBuilder()
      val maskSeed =
        if (attempt == 0) ((1 shl (gapCount.coerceAtMost(20))) / 3).coerceAtLeast(1)
        else (1 until (1 shl gapCount.coerceAtMost(18))).random()
      for (i in baseLocal.indices) {
        sb.append(baseLocal[i])
        if (i < gapCount && ((maskSeed ushr (i % 18)) and 1) == 1) {
          sb.append('.')
        }
      }
      val candidate = "$sb@$domain"
      if (candidate !in existingLower && sb.contains('.')) {
        return candidate
      }
    }

    // Deterministic fallback sweep
    for (i in 0 until gapCount) {
      val candidate = "${baseLocal.substring(0, i + 1)}.${baseLocal.substring(i + 1)}@$domain"
      if (candidate !in existingLower) return candidate
    }
    return "${baseLocal.first()}.${baseLocal.drop(1)}@$domain"
  }

  /**
   * Parses display name and email address from an RFC-style header like `"Muse" <no-reply@muse.ai>`.
   */
  fun parseSenderAddress(rawFrom: String): Pair<String, String> {
    val trimmed = rawFrom.trim()
    val angleMatch = Regex("""^(.*?)<([^<>]+@[^<>]+)>\s*$""").find(trimmed)
    if (angleMatch != null) {
      val rawName = angleMatch.groupValues[1].trim().trim('"', '\'')
      val addr = angleMatch.groupValues[2].trim()
      val display = rawName.ifBlank { addr.substringBefore('@') }
      return display to addr
    }
    val plainEmail = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""").find(trimmed)?.value
    return if (plainEmail != null) {
      plainEmail.substringBefore('@') to plainEmail
    } else {
      trimmed.ifBlank { "Unknown Sender" } to ""
    }
  }

  fun stripHtmlToPlainText(html: String): String {
    if (html.isBlank()) return ""
    return html
      .replace(Regex("""<style[^>]*>[\s\S]*?</style>""", RegexOption.IGNORE_CASE), " ")
      .replace(Regex("""<script[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE), " ")
      .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
      .replace(Regex("""</(?:p|div|li|tr|h[1-6])>""", RegexOption.IGNORE_CASE), "\n")
      .replace(Regex("""<[^>]+>"""), " ")
      .replace("&nbsp;", " ")
      .replace("&amp;", "&")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&quot;", "\"")
      .replace("&#39;", "'")
      .replace(Regex("""[ \t]+"""), " ")
      .replace(Regex("""\n\s*\n+"""), "\n")
      .trim()
  }

  /**
   * Extracts 4-to-8 character numeric/alphanumeric verification OTPs from subject & body.
   */
  fun extractOtpCode(subject: String, bodyPreview: String, bodyHtml: String, bodyText: String = ""): String? {
    val strippedHtml = stripHtmlToPlainText(bodyHtml)
    val combined = listOf(subject, bodyPreview, bodyText, strippedHtml)
      .filter { it.isNotBlank() }
      .joinToString("\n")
    if (combined.isBlank()) return null

    // 1. High-confidence match immediately near OTP/code/verification keywords
    val contextualNumeric =
      Regex(
        """(?i)(?:otp|code|verification|verify|pin|passcode|security\s+code|confirm(?:ation)?|token|কোড)\s*(?:is|:|=|-|\n|\s){0,12}([0-9]{4,8})\b"""
      ).find(combined)?.groupValues?.getOrNull(1)
    if (!contextualNumeric.isNullOrBlank()) return contextualNumeric

    val reverseContextual =
      Regex(
        """(?i)\b([0-9]{4,8})\s+(?:is\s+your|is\s+the|verification|otp|security\s+code|confirmation)"""
      ).find(combined)?.groupValues?.getOrNull(1)
    if (!reverseContextual.isNullOrBlank()) return reverseContextual

    // 2. Explicit alphanumeric code near verification keywords (must include at least 1 digit)
    val alphaMatch =
      Regex(
        """(?i)(?:otp|code|verification\s+code|pin|passcode)\s*(?:is|:|=)\s*([A-Z0-9]{5,8})\b"""
      ).find(combined)?.groupValues?.getOrNull(1)
    if (!alphaMatch.isNullOrBlank() && alphaMatch.any { it.isDigit() }) {
      return alphaMatch.uppercase()
    }

    // 3. Fallback: 6-digit (then 4-8 digit) standalone number in subject first, then body
    Regex("""\b(\d{6})\b""").find(subject)?.groupValues?.getOrNull(1)?.let { return it }
    Regex("""\b(\d{4,8})\b""").find(subject)?.groupValues?.getOrNull(1)?.let { candidate ->
      if (!isLikelyYear(candidate)) return candidate
    }
    Regex("""\b(\d{6})\b""").find(combined)?.groupValues?.getOrNull(1)?.let { return it }

    return null
  }

  private fun isLikelyYear(token: String): Boolean {
    if (token.length != 4) return false
    val num = token.toIntOrNull() ?: return false
    return num in 1990..2099
  }

  private fun quoteJsonString(value: String): String =
    buildString {
      append('"')
      for (c in value) {
        when (c) {
          '"' -> append("\\\"")
          '\\' -> append("\\\\")
          '\n' -> append("\\n")
          '\r' -> append("\\r")
          '\t' -> append("\\t")
          else -> append(c)
        }
      }
      append('"')
    }
}
